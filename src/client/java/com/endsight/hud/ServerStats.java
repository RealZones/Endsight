package com.endsight.hud;

import com.endsight.ui.Draw;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.debugchart.LocalSampleLogger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * FPS, ping and the server's tick rate, in one pill.
 *
 * Ping is measured, not read: the tab list's latency is what the server chooses to
 * put there, and this one puts zero. So once a second a ping request goes out - the
 * same packet the F3 network chart sends - and the pong comes back through vanilla's
 * own monitor into its sample log, which is read here. A real round trip, from this
 * side.
 *
 * TPS is not something a client is told; see {@link #estimate} for how it is worked out
 * from the clock packet the server sends every twenty of its ticks, and why a lag spike
 * no longer reads as the server slowing down.
 */
public final class ServerStats {

    private ServerStats() {
    }

    private static boolean enabled = false;
    private static boolean fps = true;
    private static boolean ping = true;
    private static boolean tps = true;
    /** How solid the pill's grey is. Half, so the world shows through without the numbers losing it. */
    private static double backgroundOpacity = 50;

    public static Module module() {
        return new Module("hud.stats", "Ping / TPS",
                "FPS, ping and TPS in a pill.", "Visual",
                () -> enabled, v -> enabled = v,
                List.of(
                        new Setting.Toggle("FPS", "Frames per second.", () -> fps, v -> fps = v),
                        new Setting.Toggle("Ping", "Round trip to the server.", () -> ping, v -> ping = v),
                        new Setting.Toggle("TPS", "Server ticks per second.", () -> tps, v -> tps = v),
                        new Setting.Slider("Background opacity", "How solid the pill is.",
                                0, 100, 5, () -> backgroundOpacity, v -> backgroundOpacity = v, "%")));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(ServerStats::tick);
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "stats"),
                (g, delta) -> draw(g));
        HudLayout.register("hud.stats", "Ping / TPS", 0.5f, 0.79f,
                (g, font, x, y, sample) -> drawAt(g, font, x, y, sample));
    }

    // ── the server's clock ────────────────────────────────────────────────────

    /** (arrival ms, server game time) for each clock packet, the last ten seconds of them. */
    private static final ArrayDeque<long[]> clock = new ArrayDeque<>();
    private static double rate = 20;
    /** Until when the shown TPS may not fall, because ping just jumped. */
    private static long spikeUntil;

    private static void tick(Minecraft mc) {
        if (mc.level == null) {
            clock.clear();
            rate = 20;
            spikeUntil = 0;
            return;
        }
        long now = System.currentTimeMillis();
        // Pinged for TPS too, even with ping hidden: the spike guard below needs it.
        if (enabled && (ping || tps)) {
            requestPing(mc, now);
            watchPing(mc, now);
        }
    }

    /** Each clock packet, on the game thread as it is handled (ServerClockMixin). */
    public static void timePacket(long gameTime) {
        record(System.currentTimeMillis(), gameTime);
    }

    /** One clock packet arriving at {@code now}; returns the TPS to show. Split out so checks can drive it. */
    static double record(long now, long gameTime) {
        long[] last = clock.peekLast();
        // A proxy moving you to another server brings a different clock. Its time can be
        // behind, or far ahead of anything the gap could explain; mixed with the old one
        // it reads as nonsense (a clock running backwards came out as 0.0 TPS). A server
        // that froze only ever comes back with FEWER ticks than the gap, never more.
        if (last != null && (gameTime < last[1] || gameTime - last[1] > (now - last[0]) / 50 + 100)) {
            clock.clear();
            rate = 20;
        }
        clock.addLast(new long[]{now, gameTime});
        while (now - clock.peekFirst()[0] > 10_000) clock.pollFirst();
        double estimate = estimate(clock);
        if (Double.isNaN(estimate)) return rate;
        // The guard asked for: while ping is spiking, and for a few seconds after, the
        // shown TPS can rise but not fall. A lag spike was showing up as a TPS drop.
        if (estimate < rate && now < spikeUntil) return rate;
        return rate = estimate;
    }

    /**
     * The server's tick rate from when its clock packets arrived.
     *
     * Each packet carries the server's tick count. For a server at a steady 20, arrival
     * time minus ticks x 50 ms - the packet's "offset" - stays constant; a slow server's
     * offset climbs by however much time it lost. But a packet the network held up also
     * arrives with a bigger offset, and the old reading (ticks between the first and
     * last snap over the seconds between them) could not tell the two apart, so every
     * ping spike showed as the server slowing down.
     *
     * Network delay only ever ADDS to an offset; it never takes away. So the packet with
     * the smallest offset in a stretch of time is the one the network delayed least, and
     * comparing the smallest of the older half of the window with the smallest of the
     * newer half measures the server and not the network. A spike in either half is
     * simply never the smallest, as long as that half also had one packet on time.
     */
    static double estimate(Deque<long[]> points) {
        if (points.size() < 4) return Double.NaN;
        long first = points.peekFirst()[0], last = points.peekLast()[0];
        if (last - first < 3_000) return Double.NaN;
        long mid = first + (last - first) / 2;
        double early = Double.MAX_VALUE, late = Double.MAX_VALUE;
        long earlyAt = 0, lateAt = 0;
        for (long[] p : points) {
            double offset = p[0] - p[1] * 50.0;
            if (p[0] <= mid) {
                if (offset < early) { early = offset; earlyAt = p[0]; }
            } else if (offset < late) {
                late = offset;
                lateAt = p[0];
            }
        }
        double span = lateAt - earlyAt;
        if (span < 1_000) return Double.NaN;
        double r = 20 * (1 - (late - early) / span);
        // Packets are handled once per client tick, so any of them can look up to 50 ms
        // late with nothing wrong. A reading within that of 20 is 20, not 19.8.
        if (r > 20 - 20 * 60.0 / span) return 20;
        return Math.max(0, r);
    }

    private static long lastRequestMs;

    /** Once a second, ask. Vanilla logs the answer whether or not its chart is open. */
    private static void requestPing(Minecraft mc, long now) {
        if (mc.getConnection() == null || now - lastRequestMs < 1_000) return;
        lastRequestMs = now;
        mc.getConnection().send(new ServerboundPingRequestPacket(Util.getMillis()));
    }

    /** A round trip well above the best of the last half minute is a spike. */
    private static void watchPing(Minecraft mc, long now) {
        LocalSampleLogger log = mc.getDebugOverlay().getPingLogger();
        int n = log.size();
        if (n == 0) return;
        long latest = log.get(n - 1), best = Long.MAX_VALUE;
        for (int i = Math.max(0, n - 30); i < n; i++) best = Math.min(best, log.get(i));
        if (latest > best * 3 / 2 + 50) spikeUntil = now + 3_000;
    }

    /** The newest measured round trip; the tab list's number if none has come back yet. */
    private static int latency(Minecraft mc) {
        if (mc.getConnection() == null || mc.player == null) return -1;
        LocalSampleLogger log = mc.getDebugOverlay().getPingLogger();
        if (log.size() > 0) return (int) log.get(log.size() - 1);
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.options.hideGui) return;
        HudLayout.draw("hud.stats", g, mc.font, false);
    }

    /** Unit and number, one per stat that is switched on: {"fps", "162"}. */
    private static List<String[]> shownParts = List.of();
    private static int shownFlags = -1, shownFps, shownPing;
    private static double shownRate;
    private static java.util.Locale shownLocale;

    private static List<String[]> parts(Minecraft mc, boolean sample) {
        int flags = (fps ? 1 : 0) | (ping ? 2 : 0) | (tps ? 4 : 0) | (sample ? 8 : 0);
        int frames = fps ? sample ? 240 : mc.getFps() : 0;
        int ms = ping ? sample ? 48 : latency(mc) : 0;
        double ticksPerSecond = tps && !sample ? rate : 20;
        java.util.Locale locale = java.util.Locale.getDefault(java.util.Locale.Category.FORMAT);
        if (flags == shownFlags && frames == shownFps && ms == shownPing
                && Double.doubleToLongBits(ticksPerSecond) == Double.doubleToLongBits(shownRate)
                && locale.equals(shownLocale)) return shownParts;
        List<String[]> out = new ArrayList<>();
        if (fps) out.add(new String[]{"fps", String.valueOf(frames)});
        if (ping) out.add(new String[]{"ms", ms < 0 ? "—" : String.valueOf(ms)});
        if (tps) out.add(new String[]{"tps", sample ? "20.0" : String.format("%.1f", rate)});
        shownFlags = flags;
        shownFps = frames;
        shownPing = ms;
        shownRate = ticksPerSecond;
        shownLocale = locale;
        return shownParts = List.copyOf(out);
    }

    /** Amber for "worse than it should be"; the palettes only carry good and bad. */
    private static final int WARN = 0xFFE8B04A;

    /** 0 healthy, 1 worse than it should be, 2 bad. */
    public static int fpsLevel(int fps) { return fps >= 60 ? 0 : fps >= 30 ? 1 : 2; }
    public static int pingLevel(int ms) { return ms < 150 ? 0 : ms < 300 ? 1 : 2; }
    public static int tpsLevel(double tps) { return tps >= 19 ? 0 : tps >= 15 ? 1 : 2; }

    private static String label(String unit) {
        return switch (unit) {
            case "fps" -> "FPS";
            case "ms" -> "PING";
            default -> "TPS";
        };
    }

    private static int[] drawAt(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<String[]> parts = parts(Minecraft.getInstance(), sample);
        if (parts.isEmpty()) return new int[]{0, 0};
        int[] level = new int[parts.size()];
        if (!sample) {
            for (int i = 0; i < level.length; i++) {
                level[i] = switch (parts.get(i)[0]) {
                    case "fps" -> fpsLevel(shownFps);
                    case "ms" -> shownPing < 0 ? 0 : pingLevel(shownPing);
                    default -> tpsLevel(rate);
                };
            }
        }
        return drawPill(g, font, x, y, parts, level, (float) (backgroundOpacity / 100));
    }

    /**
     * The pill: a dot, a label and a number per stat, with hairlines between.
     *
     * Remodelled from the first one, which drew its text at 85% of the font. A pixel
     * font only stays even at whole-number scales, so those glyphs came out lumpy, some
     * columns two pixels wide and some one. Now full size, its grey see-through by the
     * opacity setting, labels in the HUD grey so they hold once the grey thins out, and
     * each dot says how that stat is doing: theme colour when fine, amber when slipping,
     * red when bad, with the number going red too.
     */
    public static int[] drawPill(GuiGraphicsExtractor g, Font font, int x, int y,
                                 List<String[]> parts, int[] level, float opacity) {
        int h = 16, pad = 8, gap = 14, n = parts.size();
        String[] values = new String[n];
        int[] room = new int[n];
        int w = pad * 2 - gap;
        for (int i = 0; i < n; i++) {
            String[] p = parts.get(i);
            values[i] = p[0].equals("ms") && !p[1].equals("—") ? p[1] + "ms" : p[1];
            // Room for the usual size of each number, so 98-to-102 FPS or 9-to-12 ms does
            // not move the dividers. Not the widest ever seen: one lag spike to 312 ms left
            // a permanent gap after "46ms", which looked like a layout bug.
            String usual = switch (p[0]) { case "fps" -> "000"; case "ms" -> "00ms"; default -> "00.0"; };
            room[i] = Math.max(font.width(usual), font.width(values[i]));
            w += 5 + 4 + font.width(label(p[0])) + 4 + room[i] + gap;
        }
        if (g == null) return new int[]{w, h};
        if (opacity > 0) Draw.roundedRect(g, x, y, w, h, h / 2, Draw.alpha(0xFF2D2D31, opacity));
        int cx = x + pad, ty = y + 4;
        for (int i = 0; i < n; i++) {
            String[] p = parts.get(i);
            if (i > 0) Draw.rect(g, cx - gap / 2, y + 4, 1, h - 8, Draw.alpha(Theme.text(), 0.22f));
            int dot = level[i] == 0 ? Theme.accent() : level[i] == 1 ? WARN : Theme.neg();
            Draw.roundedRect(g, cx, y + 5, 5, 5, 2, dot);
            cx += 9;
            String l = label(p[0]);
            Draw.text(g, font, l, cx, ty, TrackerHud.labelColour());
            cx += font.width(l) + 4;
            Draw.text(g, font, values[i], cx, ty, level[i] == 2 ? Theme.neg() : Theme.text());
            cx += room[i] + gap;
        }
        return new int[]{w, h};
    }
}
