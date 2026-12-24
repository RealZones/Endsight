package com.endsight.starfall;

import com.endsight.hud.TrackerHud;
import com.endsight.hud.HudFocus;
import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import com.endsight.ui.Starlight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;

import static com.endsight.starfall.StarfallTracker.ledger;

final class StarfallHud {
    private StarfallHud() { }

    static String time(long seconds) {
        long mins = seconds / 60;
        return (mins >= 60 ? mins / 60 + ":" + (mins % 60 < 10 ? "0" : "") : "") + mins % 60
                + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    static String rate(int stars, long ms) {
        return ms < 30_000 ? "..." : String.valueOf(Math.round(stars * 3_600_000.0 / ms));
    }

    static String stage(int done, int size) {
        if (size == 0) return "Ready";
        return done == size ? "Complete" : "Star " + (done + 1) + "/" + size;
    }

    static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        long now = System.currentTimeMillis();
        var c = ledger.session;
        int done = sample ? 2 : ledger.stage, size = sample ? 4 : ledger.recent(now) ? ledger.length : 0;
        long remaining = sample ? 81 : StarfallTracker.boostSeconds(now);
        var pin = ledger.history.target();
        if (HudFocus.focused()) {
            // The card's own Details switch decides, in Focus as in Classic. It used to need Focus's
            // details open as well, so with the switch on the runs and pace still never showed.
            boolean more = StarfallTracker.details || HudFocus.revealing();
            int w = pin == null ? 150 : Math.max(150, Math.min(226, font.width(ledger.history.pinned) + 82));
            int h = 27 + (more ? 13 : 0) + (remaining > 0 ? 13 : 0) + (pin == null ? 0 : 13);
            if (g == null) return new int[]{w, h};
            HudFocus.frame(g, x, y, w, h);
            int l = x + 7, r = x + w - 7;
            int accent = Draw.lerp(Theme.accent(), Theme.text(), .28f);
            boolean finished = size > 0 && done == size;
            boolean chat = !sample && Minecraft.getInstance().screen instanceof ChatScreen;
            star(g, l + 3, y + 10, 4, accent);
            Draw.text(g, font, chat ? "§nJournal" : "Starfall", l + 11, y + 6, Theme.text());
            Draw.textRight(g, font, size == 0 ? "Ready" : finished ? "Complete" : done + " / " + size + " found",
                    r, y + 6, finished ? Theme.pos() : accent);
            int slots = Math.clamp(size, 1, 12);
            long age = sample ? 1000 : now - StarfallTracker.collectedAt;
            for (int i = 0; i < slots; i++) {
                int start = l + (w - 10) * i / slots, end = l + (w - 10) * (i + 1) / slots - 4;
                int colour = i < done ? accent : i == done && size > 0 ? 0xFFFFCA5C : Draw.alpha(Theme.text(), .2f);
                if (i == done && size > 0) {
                    int next = (start + end) / 2;
                    int glow = Starlight.motion ? (int) (1.5 + 1.5 * Math.cos(now % 1900 * .00330694)) : 1;
                    Draw.roundedRect(g, start-1, y+18, end-start+2, 4, 2, Draw.alpha(colour,.14f));
                    star(g,next,y+20,2+glow,colour);
                }
                Draw.roundedRect(g, start, y + 19, end - start, 2, 1, colour);
                if (i == done-1 && age < 420) Starlight.burst(g,(start+end)/2,y+20,age,Starlight.GOLD);
            }
            int row = y + 25;
            if (remaining > 0) {
                int gold = 0xFFFFD384;
                Draw.text(g, font, "Dragonfall +" + (sample ? 100 : ledger.magicFind) + " MF", l, row, gold);
                Draw.textRight(g, font, time(remaining), r, row, gold);
                row += 13;
            }
            if (more) {
                int runs = sample ? 18 : c.runs;
                Draw.text(g, font, runs + (runs == 1 ? " run" : " runs"), l, row, TrackerHud.labelColour());
                String pace = sample ? "967" : rate(c.stars, c.activeMs);
                Draw.textRight(g, font, pace.equals("...") ? c.stars + " stars" : pace + " stars/h", r, row, Theme.text());
                row += 13;
            }
            if (pin != null) {
                int seen = ledger.history.sinceGuide.getOrDefault(pin.name(), 0);
                for (var reward : pin.rewards()) if (reward.item().equals(ledger.history.pinned)) {
                    String kills = reward.remaining() + (seen == 0 ? " left" : " at sync");
                    Draw.text(g, font, Draw.fit(font, reward.item(), r-l-font.width(kills)-6), l, row, Theme.text());
                    Draw.textRight(g, font, kills, r, row, accent);
                    break;
                }
            }
            return new int[]{w,h};
        }
        boolean full = StarfallTracker.details;
        int w = full ? 148 : remaining > 0 ? 240 : 166;
        if (pin != null) w = Math.max(w, Math.min(236, font.width(ledger.history.pinned) + 88));
        int h = (full ? 39 + (remaining > 0 ? 11 : 0) : 13) + (pin == null ? 0 : 11);
        if (g == null) return new int[]{w, h};

        int label = TrackerHud.labelColour(), right = x + w - 2;
        int left = x + 2;
        boolean chat = !sample && Minecraft.getInstance().screen instanceof ChatScreen;
        int accent = Draw.lerp(Theme.accent(), Theme.text(), .25f);
        int boost = Draw.lerp(Theme.obs(), Theme.text(), .22f);
        String pace = sample ? "967" : c.activeMs < 30_000 ? "" : rate(c.stars, c.activeMs);
        int mf = sample ? 100 : ledger.magicFind;
        Draw.text(g, font, chat ? "§nJournal" : "Starfall", left, y + 2, accent);
        if (full) {
            Draw.textRight(g, font, stage(done, size), right, y + 2, size > 0 && done == size ? Theme.pos() : Theme.text());
            if (size > 0 && size <= 8) trail(g, left + 5, right - 6, y + 19, size, done, accent);
            else Draw.text(g, font, size == 0 ? "Waiting for stars" : done + " opened", left, y + 15, label);
            int runs = sample ? 18 : c.runs;
            Draw.text(g, font, runs + (runs == 1 ? " run" : " runs"), left, y + 28, label);
            Draw.textRight(g, font, pace.isEmpty() ? c.stars + " stars" : pace + " stars/h", right, y + 28, Theme.text());
            if (remaining > 0) {
                Draw.text(g, font, "Dragonfall +" + mf + " MF", left, y + 39, boost);
                Draw.textRight(g, font, time(remaining), right, y + 39, boost);
            }
        } else {
            boolean dots = size > 0 && size <= 4;
            if (dots) trail(g, left + 51, left + 87, y + 6, size, done, accent);
            String phase = size == 0 ? "Ready" : done == size ? "Done" : (done + 1) + "/" + size;
            Draw.text(g, font, phase, left + (dots ? 96 : 54), y + 2, size > 0 && done == size ? Theme.pos() : Theme.text());
            int end = right - (remaining > 0 ? 74 : 0);
            Draw.textRight(g, font, pace.isEmpty() ? c.stars + (c.stars == 1 ? " star" : " stars") : pace + "/h", end, y + 2, label);
            if (remaining > 0) Draw.textRight(g, font, "+" + mf + " MF " + time(remaining), right, y + 2, boost);
        }
        if (pin != null) {
            int seen = ledger.history.sinceGuide.getOrDefault(pin.name(), 0);
            for (var reward : pin.rewards()) if (reward.item().equals(ledger.history.pinned)) {
                String kills = reward.remaining() + (seen == 0 ? " left" : " at sync");
                int room = w - font.width(kills) - 10;
                String suffix = "  +" + seen + " seen";
                String name = seen > 0 && font.width(reward.item() + suffix) <= room ? reward.item() + suffix : reward.item();
                Draw.text(g, font, Draw.fit(font, name, room), left, y + h - 11, label);
                Draw.textRight(g, font, kills, right, y + h - 11, accent);
                break;
            }
        }
        return new int[]{w, h};
    }

    private static void trail(GuiGraphicsExtractor g, int start, int end, int y, int size, int done, int accent) {
        boolean small = end - start < 60;
        int gap = small ? 4 : 6;
        int prev = start;
        for (int i = 0; i < size; i++) {
            int cx = start + (end - start) * i / Math.max(1, size - 1);
            if (i > 0) {
                Draw.rect(g, prev + gap, y, cx - prev - 2 * gap + 1, 2, Draw.alpha(Theme.bg(), .7f));
                Draw.rect(g, prev + gap, y, cx - prev - 2 * gap + 1, 1, i <= done ? accent : TrackerHud.labelColour());
            }
            int r = (i == done ? 5 : i < done ? 4 : 2) - (small ? 1 : 0);
            star(g, cx, y + 1, r, Draw.alpha(Theme.bg(), .8f));
            star(g, cx, y, r, i == done ? Theme.text() : i < done ? accent : TrackerHud.labelColour());
            prev = cx;
        }
    }

    static void star(GuiGraphicsExtractor g, int x, int y, int r, int colour) {
        Draw.rect(g, x - r, y, r * 2 + 1, 1, colour);
        Draw.rect(g, x, y - r, 1, r * 2 + 1, colour);
        if (r >= 3) Draw.rect(g, x - 1, y - 1, 3, 3, colour);
        if (r >= 5) {
            Draw.rect(g, x - 2, y - 1, 5, 3, colour);
            Draw.rect(g, x - 1, y - 2, 3, 5, colour);
        }
        if (r >= 7) {
            Draw.rect(g, x - 3, y - 1, 7, 3, colour);
            Draw.rect(g, x - 1, y - 3, 3, 7, colour);
            Draw.rect(g, x - 2, y - 2, 5, 5, colour);
        }
    }
}
