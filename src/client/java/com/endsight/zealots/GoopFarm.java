package com.endsight.zealots;

import com.endsight.hud.Area;
import com.endsight.hud.HudCard;
import com.endsight.hud.HudLayout;
import com.endsight.hud.TrackerHud;
import com.endsight.qol.NpcPrices;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Goop farming in the Rift: Watcher and Obsidian Defender kills, and the Goop they lead to.
 *
 * Only those two can spawn a Goop (about 1 in 620 a kill, before Magic Find), and the
 * Goop it spawns always drops one when you kill it. So the card is the two kill rates -
 * which is what tells you whether a spot is worth standing in - and the Goop itself.
 *
 * Its own card rather than more rows on the zealot one: that card is already the eye and
 * catalyst readout, and nobody farming Goop wants to scroll past it. Kills are credited by
 * the zealot tracker's own attribution, so a Watcher someone else killed is not yours here
 * either.
 */
public final class GoopFarm {
    /** Where this tracker prices items you have not priced yourself; see NpcPrices.MARKET_MODES. */
    private static String prices = "Median";
    private GoopFarm() { }

    private static final String ID = "tracker.goopFarm";
    private static boolean on = true;

    private static int watchers, defenders, goop;
    /** The Goop mob's rarer drops, shown as a row only once you have had one. */
    private static final String[] RARE = {"Gelatinous Glob", "Gooey Talisman", "Gelatinous Heart", "Goop Pet"};
    private static final int[] rare = new int[RARE.length];
    private static long sessionStart, lastActivity;

    /** Same rules as the zealot card: a gap this long is a break, not farming. */
    private static final long AFK_MS = 30_000, HIDE_IDLE_MS = 60_000;
    /** A Goop is level 400 and can take a while to kill after the kill that spawned it. */
    private static final long DROP_WINDOW_MS = 180_000;
    /**
     * The personal drop line. Matched whole, so a player pasting "LEGENDARY DROP! Goop" into
     * chat after their name is not counted; the pet arrives as "[Lvl 1] Goop" on its own line.
     */
    private static final Pattern DROP = Pattern.compile("^[A-Z]+ DROP! (.+)$");
    private static final String GOOP = "Goop";

    public static Module module() {
        return new Module(ID, "Goop Farming",
                "Watcher and Defender kills, Goop and profit per hour in the Rift.", "Trackers",
                () -> on, v -> on = v,
                List.of(new Setting.Choice("Prices", "Market price for items you have not priced yourself.",
                        com.endsight.qol.NpcPrices.MARKET_MODES, () -> prices, v -> prices = v),
                        new Setting.Action("Reset session", "Zero the counts and the clock.", "Reset", GoopFarm::reset)));
    }

    static boolean on() { return on; }

    private static void reset() {
        watchers = defenders = goop = 0;
        java.util.Arrays.fill(rare, 0);
        sessionStart = lastActivity = 0;
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay && on && com.endsight.Servers.active()) onLine(Zealots.strip(message.getString()).trim());
        });
        // Chat Spam and the drop filters hide lines; a hidden drop still happened.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay && on && com.endsight.Servers.active()) onLine(Zealots.strip(message.getString()).trim());
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "goop_farm"), (g, delta) -> draw(g));
        HudLayout.register(ID, "Goop Farming", 0.15f, 0.26f, (g, font, x, y, sample) -> drawAt(g, font, x, y, sample));
    }

    /** A Watcher or Defender the zealot tracker credited to you. */
    static void kill(int type) {
        if (!on) return;
        if (type == Zealots.DEFENDER) defenders++;
        else watchers++;
        touch();
    }

    static void onLine(String line) {
        // A drop only counts while you are farming. The Disturbed can also drop Goop, and
        // that is the Goop boss card's loot, not this farm's.
        if (lastActivity == 0 || System.currentTimeMillis() - lastActivity > DROP_WINDOW_MS) return;
        Matcher m = DROP.matcher(line);
        if (!m.matches()) return;
        String item = m.group(1).trim();
        if (item.equals(GOOP)) {
            goop++;
            touch();
            return;
        }
        if (item.startsWith("[Lvl") && item.endsWith("] " + GOOP)) item = "Goop Pet";
        for (int i = 0; i < RARE.length; i++) {
            if (!RARE[i].equals(item)) continue;
            rare[i]++;
            touch();
            return;
        }
    }

    private static boolean farming() {
        return lastActivity != 0 && System.currentTimeMillis() - lastActivity <= HIDE_IDLE_MS;
    }

    private static void touch() {
        long now = System.currentTimeMillis();
        if (sessionStart == 0) sessionStart = now;
        else if (lastActivity != 0 && now - lastActivity > AFK_MS) sessionStart += now - lastActivity;
        lastActivity = now;
    }

    private static long elapsedMs() {
        if (sessionStart == 0) return 0;
        long now = System.currentTimeMillis();
        long gap = lastActivity == 0 ? 0 : now - lastActivity;
        return (gap > AFK_MS ? lastActivity : now) - sessionStart;
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (!on || mc.player == null || mc.level == null || mc.options.hideGui || !Area.end()) return;
        if (!farming()) return;
        HudLayout.draw(ID, g, mc.font, false);
    }

    private static int[] drawAt(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        long elapsed = sample ? 724_000 : elapsedMs();
        // The clock sits in the title, where the zealot card has a spare word, so the card
        // stays at the rows that change what you do.
        String clock = sessionStart == 0 && !sample ? "Session" : secs(elapsed);
        return TrackerHud.draw(g, font, x, y, "Goop Farming", clock, Theme.muted(), rows(sample, elapsed), -1);
    }

    private static List<HudCard.Row> rows(boolean sample, long elapsed) {
        int w = sample ? 512 : watchers, d = sample ? 455 : defenders, gp = sample ? 3 : goop;
        List<HudCard.Row> rows = new ArrayList<>();
        rows.add(new HudCard.Row("§dGoop", number(gp) + " §8· §7" + perHour(gp, elapsed)));
        rows.add(new HudCard.Row("Watchers", number(w) + " §8· §7" + perHour(w, elapsed)));
        rows.add(new HudCard.Row("Defenders", number(d) + " §8· §7" + perHour(d, elapsed)));
        for (int i = 0; i < RARE.length; i++)
            if (rare[i] > 0) rows.add(new HudCard.Row("§5" + RARE[i], number(rare[i])));
        long profit = NpcPrices.value(GOOP, gp, prices);
        boolean missing = gp > 0 && NpcPrices.priceInfo(GOOP, prices) == null;
        for (int i = 0; i < RARE.length; i++) {
            if (rare[i] <= 0) continue;
            NpcPrices.track(RARE[i]);
            if (NpcPrices.priceInfo(RARE[i], prices) == null) missing = true;
            profit += NpcPrices.value(RARE[i], rare[i], prices);
        }
        String perHour = elapsed < 60_000 ? "" : " §8· §7" + NpcPrices.coins(Math.round(profit * (3_600_000.0 / elapsed))) + "/h";
        rows.add(new HudCard.Row("Profit", NpcPrices.coins(profit) + (missing ? " §7+ ?" : "") + perHour, Theme.pos()));
        return rows;
    }

    private static String perHour(int count, long elapsed) {
        if (elapsed < 60_000) return "-";
        double rate = count / (elapsed / 3_600_000.0);
        return (rate < 10 ? String.format(Locale.ROOT, "%.1f", rate) : String.valueOf(Math.round(rate))) + "/h";
    }

    private static String number(int n) { return String.format(Locale.ROOT, "%,d", n); }

    private static String secs(long ms) {
        long s = Math.max(0, ms / 1000);
        return s < 60 ? s + "s" : (s / 60) + "m" + String.format("%02d", s % 60) + "s";
    }
}
