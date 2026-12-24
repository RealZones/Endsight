package com.endsight.dungeon;

import com.endsight.dragons.DragonTimer;
import com.endsight.hud.HudCard;
import com.endsight.hud.HudLayout;
import com.endsight.hud.HudPlacementScreen;
import com.endsight.profile.ProfileClient;
import com.endsight.profile.ProfileData;
import com.google.gson.JsonArray;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import com.endsight.zealots.Zealots;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import java.util.List;

public final class DungeonSession {
    private static final String ID = "dungeon.session";
    private static final DungeonSessionLogic SESSION = new DungeonSessionLogic();
    private static boolean enabled = true;
    private static String state = "F1";
    private static List<HudCard.Row> rows = List.of();
    private static long refreshed;
    // Chat says what a run paid but never the level, so the level is the profile's XP, read once
    // per session, plus what chat has paid since that read. Reading it again every run would
    // lag: the site saves profiles every 30 s and caches them for another 32.
    private static double baseXp = Double.NaN, xpAtRead;
    private static double[] curve;
    private static long readAfter;
    private static boolean reading;
    private DungeonSession() { }

    public static Module module() {
        return new Module(ID, "Dungeon Session", "Runs, XP and time to your next level.", "Dungeons",
                () -> enabled, value -> enabled = value, List.of(
                new Setting.Action("Reset session", "Clear every floor's session totals.", "Reset", () -> { SESSION.resetTotals(); refreshed = 0; baseXp = Double.NaN; readAfter = 0; }),
                new Setting.Action("Position", "Move the session readout.", "Move", HudPlacementScreen::open)));
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) message(message.getString()); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) message(message.getString()); });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> SESSION.leave());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.level == null || mc.player == null) { SESSION.leave(); return; }
            if (!enabled || SESSION.floor() == null || !DungeonContext.active()) return;
            long now = System.currentTimeMillis();
            if (Double.isNaN(baseXp) && !reading && now >= readAfter) read(mc.player.getGameProfile().name(), now);
            if (now < refreshed) return;
            refreshed = now + 100;
            var total = SESSION.totals();
            state = SESSION.floor() == null ? "—" : SESSION.floor();
            rows = List.of(new HudCard.Row("Session runs", Integer.toString(total.runs())),
                    new HudCard.Row("Time", DungeonSessionLogic.time(SESSION.elapsed(now))),
                    new HudCard.Row("Average", total.runs() == 0 ? "—" : DungeonSessionLogic.time(total.average())),
                    new HudCard.Row("Session XP", "+" + String.format("%,d", Math.round(SESSION.xp()))));
            if (!Double.isNaN(baseXp) && curve != null) {
                var level = DungeonSessionLogic.progress(baseXp + SESSION.xp() - xpAtRead, curve);
                long eta = level.maxed() ? 0 : SESSION.secondsFor(level.remaining());
                rows = new java.util.ArrayList<>(rows);
                rows.add(new HudCard.Row("Catacombs", level.level() + (level.maxed() ? "" : String.format(" · %.1f%%", level.percent()))));
                rows.add(new HudCard.Row("Level up", level.maxed() ? "Max" : eta < 0 ? "—" : DungeonSessionLogic.time(eta)));
                rows = List.copyOf(rows);
            }
        });
        HudLayout.register(ID, "Dungeon Session", .02f, .45f, (g, font, x, y, sample) -> {
            if (!com.endsight.hud.HudFocus.details()) {
                String clock = sample ? "21:00" : rows.size() > 1 ? rows.get(1).value() : "0:00";
                String floor = "Dungeon  " + (sample ? "F2" : state);
                int w = Math.max(136, font.width(floor) + font.width(clock) + 22);
                if (g != null) {
                    com.endsight.hud.HudFocus.frame(g, x, y, w, 21);
                    com.endsight.ui.Draw.text(g, font, floor, x + 6, y + 6, Theme.accent());
                    com.endsight.ui.Draw.textRight(g, font, clock, x + w - 6, y + 6, Theme.text());
                }
                return new int[]{w, 21};
            }
            return HudCard.draw(g, font, x, y,
                "Dungeons", sample ? "F2" : state, Theme.accent(), sample ? List.of(
                        new HudCard.Row("Session runs", "12"), new HudCard.Row("Time", "21:00"), new HudCard.Row("Average", "1:38"),
                        new HudCard.Row("Session XP", "+14,316"), new HudCard.Row("Catacombs", "18 · 42.6%"),
                        new HudCard.Row("Level up", "36:40")) : rows, -1);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "dungeon_session"), (g, delta) -> {
            var mc = net.minecraft.client.Minecraft.getInstance();
            if (enabled && SESSION.floor() != null && !mc.options.hideGui && DungeonContext.active()) HudLayout.draw(ID, g, mc.font, false);
        });
    }

    private static void read(String player, long now) {
        reading = true;
        double before = SESSION.xp();
        ProfileClient.profile(player, "", true).thenCombine(ProfileClient.catalog(), (data, catalog) -> {
            JsonArray thresholds = ProfileData.array(ProfileData.object(catalog, "progression"), "catacombs");
            if (thresholds.isEmpty()) throw new IllegalStateException("no Catacombs curve");
            double[] values = new double[thresholds.size()];
            for (int i = 0; i < values.length; i++) values[i] = thresholds.get(i).getAsDouble();
            double xp = ProfileData.number(ProfileData.object(data.profile, "skills"), "catacombs", 0);
            net.minecraft.client.Minecraft.getInstance().execute(() -> { curve = values; xpAtRead = before; baseXp = xp; refreshed = 0; });
            return null;
        }).whenComplete((ignored, error) -> net.minecraft.client.Minecraft.getInstance().execute(() -> {
            reading = false;
            if (error != null) readAfter = now + 60_000;   // offline or site down: try again in a minute
        }));
    }

    private static void message(String raw) {
        if (!com.endsight.Servers.active()) return;
        String line = Zealots.strip(raw).trim();
        if (!DragonTimer.isPlayerChat(line)) { SESSION.accept(line, System.currentTimeMillis()); refreshed = 0; }
    }
}
