package com.endsight.starfall;

import com.endsight.dragons.DropPricesScreen;
import com.endsight.qol.NpcPrices;
import com.endsight.storage.Recipes;
import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static com.endsight.starfall.StarfallTracker.ledger;

/** The journal keeps guide values in their own column: a wake message is not evidence of a kill. */
final class StarfallScreen extends Screen {
    private static final String[] TABS = {"Encounters", "Loot", "Guarantees"};
    private static final int ROW = 28, TAB = 76;
    private final Screen parent;
    private boolean total;
    private int tab, offset, grab = -1;
    private long refresh;
    private int missing;
    private long worth;
    private final List<Row> rows = new ArrayList<>();
    private record Row(String name, String icon, String detail, String middle, String right, double share, boolean locked) { }

    StarfallScreen(Screen parent) {
        super(Component.literal("Orion's Starfall"));
        this.parent = parent;
    }

    private int w() { return Math.min(width - 16, 542); }
    private int h() { return Math.min(height - 16, 362); }
    private int x() { return (width - w()) / 2; }
    private int y() { return (height - h()) / 2; }
    private int pad() { return w() < 410 ? 10 : 16; }
    private int left() { return x() + pad(); }
    private int right() { return x() + w() - pad(); }
    private int span() { return right() - left(); }
    private boolean shortView() { return h() < 290; }
    private int header() { return shortView() ? 52 : 68; }
    private int tabsY() { return y() + header() + (shortView() ? 38 : 60); }
    private int top() { return tabsY() + 45; }
    private int visible() { return Math.max(1, (y() + h() - 24 - top()) / ROW); }
    private int maxScroll() { return Math.max(0, rows.size() - visible()); }
    private int middle() { return right() - span() / 4; }
    private int periodX() { return right() - 136; }
    private StarfallLedger.Counts counts() { return total ? ledger.history.total : ledger.session; }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static String percent(double fraction) { return String.format(Locale.ROOT, "%.1f%%", fraction * 100); }
    private static String number(int n) { return String.format(Locale.ROOT, "%,d", n); }

    @Override protected void init() { refresh = 0; }

    private void build(long now) {
        if (now < refresh) return;
        refresh = now + 500;
        rows.clear();
        var counts = counts();
        missing = 0;
        worth = 0;
        counts.loot.forEach((item, count) -> {
            NpcPrices.track(item);
            var price = NpcPrices.priceInfo(item, StarfallTracker.prices);
            long value = NpcPrices.value(item, count, StarfallTracker.prices);
            if (price == null) missing++;
            worth += Math.min(Long.MAX_VALUE - worth, value);
            if (tab != 1) return;
            int gains = counts.pickups.getOrDefault(item, 0);
            String source = gains == 0 ? "Star reward" : gains == count ? "Pickup" : number(gains) + " from pickups";
            String unit = price == null ? "" : "  ·  " + NpcPrices.coins(price.coins()) + " each";
            rows.add(new Row(item, item, source + unit, number(count),
                    price == null ? "Unpriced" : NpcPrices.coins(value), value, false));
        });
        if (tab == 1) rows.sort(Comparator.comparingDouble(Row::share).reversed().thenComparing(Row::name));
        if (tab == 0) {
            counts.encounters.forEach((name, count) -> {
                var info = ledger.history.find(name);
                double share = (double) count / Math.max(1, counts.creatures);
                String icon = info == null ? StarfallGuide.initialMaterial(name) : info.material();
                String detail = percent(share) + " of encounters";
                rows.add(new Row(name, icon, detail, number(count), info == null ? "-" : number(info.kills()), share, false));
            });
            for (var g : ledger.history.guide) if (!counts.encounters.containsKey(g.name())) {
                String detail = g.locked() ? "Requires " + g.requirement() : "No encounters";
                rows.add(new Row(g.name(), g.material(), detail, "0", number(g.kills()), 0, g.locked()));
            }
            rows.sort(Comparator.comparingDouble(Row::share).reversed().thenComparing(Row::locked).thenComparing(Row::name));
        }
        if (tab == 2) {
            for (var creature : ledger.history.guide) for (var drop : creature.rewards()) {
                if (drop.remaining() < 0) continue;
                int seen = ledger.history.sinceGuide.getOrDefault(creature.name(), 0);
                String detail = creature.name() + (creature.locked() ? "  ·  " + creature.requirement()
                        : seen > 0 ? "  ·  " + number(seen) + " seen since sync" : "");
                rows.add(new Row(drop.item(), drop.item(), detail, drop.chance(), number(drop.remaining()),
                        drop.remaining(), creature.locked()));
            }
            rows.sort(Comparator.comparing(Row::locked).thenComparingDouble(Row::share).thenComparing(Row::name));
        }
        offset = Math.min(offset, maxScroll());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        long now = System.currentTimeMillis();
        build(now);
        g.fill(0, 0, width, height, Draw.alpha(Theme.scrim(), .52f));
        new com.endsight.ui.Chrome(g,font).slab(x(),y(),w(),h(),Draw.lerp(Theme.bg(), Theme.surface(), .38f),Theme.line());
        drawSky(g, mx, my, now);
        drawStats(g);
        int ty = tabsY();
        Draw.rect(g, left(), ty + 23, span(), 1, Theme.line());
        for (int i = 0; i < TABS.length; i++) {
            int start = left() + i * TAB;
            if (inside(mx, my, start, ty, TAB, 24)) Draw.roundedRect(g, start, ty, TAB, 22, 5, Theme.surface());
            Draw.textCentered(g, font, TABS[i], start + TAB / 2, ty + 7, tab == i ? Theme.text() : muted());
            if (tab == i) Draw.rect(g, start + 5, ty + 22, TAB - 10, 2, Theme.accent());
        }
        if (tab == 1) {
            boolean hot = inside(mx, my, right() - 48, ty, 48, 23);
            Draw.textRight(g, font, hot ? "§nPrices" : "Prices", right() - 4, ty + 7, Theme.accent());
        } else if (span() > 370) {
            String caption = tab == 2 ? "Click a drop to pin" : number(counts().stars - counts().creatures) + " loot stars";
            Draw.textRight(g, font, caption, right() - 4, ty + 7, muted());
        }

        if (rows.isEmpty()) {
            int cy = (top() + y() + h() - 24) / 2;
            String msg = switch (tab) {
                case 0 -> "Open a star to meet your first creature.";
                case 1 -> "Loot appears here as you hunt.";
                default -> "Open /starfall to load Orion's guide.";
            };
            if (!shortView()) StarfallHud.star(g, width / 2, cy - 14, 7, Theme.accent());
            Draw.textCentered(g, font, msg, width / 2, cy + 2, Theme.text());
        } else {
            int hy = top() - 14;
            Draw.text(g, font, tab == 0 ? "Creature" : tab == 1 ? "Reward" : "Rare drop", left() + 6, hy, muted());
            Draw.textRight(g, font, tab == 0 ? "Seen" : tab == 1 ? "Count" : "Chance", middle(), hy, muted());
            Draw.textRight(g, font, tab == 0 ? "Guide kills" : tab == 1 ? "Est. value" : "Kills left", right() - 8, hy, muted());
            for (int i = offset; i < Math.min(rows.size(), offset + visible()); i++) {
                int ry = top() + (i - offset) * ROW;
                drawRow(g, rows.get(i), ry, inside(mx, my, left(), ry, span(), ROW));
            }
            if (maxScroll() > 0) Draw.scrollbar(g, right() + 3, top(), visible() * ROW, maxScroll() * ROW,
                    offset * ROW, grab >= 0 || mx >= right() ? 1 : .6f);
        }

        int fy = y() + h() - 16;
        Draw.rect(g, left(), fy - 8, span(), 1, Theme.hair());
        String footer = switch (tab) {
            case 0 -> ledger.history.synced == 0 ? "Open /starfall for kill counts and guarantees." : "Kills from /starfall  ·  " + age(now);
            case 1 -> (missing > 0 ? missing + " unpriced  ·  " : "") + "Estimated pickups  ·  Click a drop for recipes";
            default -> "Last sync " + age(now) + "  ·  Refresh with /starfall";
        };
        if (!StarfallTracker.historySafe) footer = "History unreadable. New totals are session only.";
        String time = StarfallHud.time(counts().activeMs / 1000) + " active";
        boolean wide = span() > 395;
        Draw.text(g, font, Draw.fit(font, footer, span() - (wide ? font.width(time) + 12 : 0)), left(), fy,
                StarfallTracker.historySafe ? muted() : Theme.neg());
        if (wide) Draw.textRight(g, font, time, right(), fy, muted());
    }

    private static String age(long now) {
        if (ledger.history.synced == 0) return "pending";
        long mins = Math.max(0, now - ledger.history.synced) / 60_000;
        return mins < 1 ? "just now" : mins < 60 ? mins + "m ago" : mins < 1440 ? mins / 60 + "h ago" : mins / 1440 + "d ago";
    }

    private static int muted() { return Draw.lerp(Theme.muted(), Theme.text(), .33f); }

    private void drawRow(GuiGraphicsExtractor g, Row row, int ry, boolean hot) {
        boolean pinned = tab == 2 && row.name.equals(ledger.history.pinned);
        int start = left() + 6;
        if (pinned || (hot && tab != 0)) Draw.roundedRect(g, left(), ry, span(), ROW - 1, 5,
                pinned ? Draw.lerp(Theme.surface(), Theme.accent(), .2f) : Theme.surface());
        else if (ry > top()) Draw.rect(g, left(), ry - 1, span(), 1, Theme.hair());
        var icon = row.icon.isEmpty() ? null : Recipes.icon(row.icon);
        if (pinned) StarfallHud.star(g, start + 8, ry + 13, 6, Theme.accent());
        else if (icon != null && !icon.isEmpty()) g.fakeItem(icon, start, ry + 5);
        else StarfallHud.star(g, start + 8, ry + 13, 4, row.locked ? Theme.muted() : Theme.obs());

        int titleX = start + 24, room = middle() - titleX - font.width(row.middle) - 12;
        boolean bar = tab == 0 && span() > 390;
        if (bar) {
            int bx = middle() - 118;
            room = bx - titleX - 12;
            Draw.roundedRect(g, bx, ry + 11, 76, 4, 2, Theme.raised());
            if (row.share > 0) Draw.roundedRect(g, bx, ry + 11, Math.max(2, (int) Math.round(76 * row.share)), 4, 2, Theme.accent());
        }
        String name = (pinned ? "Pinned · " : "") + row.name;
        Draw.text(g, font, Draw.fit(font, name, room), titleX, ry + 3, pinned ? Theme.accent() : row.locked ? muted() : Theme.text());
        Draw.text(g, font, Draw.fit(font, row.detail, room), titleX, ry + 15, muted());
        Draw.textRight(g, font, row.middle, middle(), ry + 9, tab == 2 ? muted() : Theme.text());
        Draw.textRight(g, font, row.right, right() - 8, ry + 9,
                row.locked || row.right.equals("Unpriced") || row.right.equals("-") ? muted() : tab == 2 ? Theme.accent() : Theme.obs());
    }

    private void drawStats(GuiGraphicsExtractor g) {
        var c = counts();
        int sy = y() + header();
        int sh = tabsY() - sy;
        int sw = span() / 4;
        String estimate = c.loot.isEmpty() || missing == c.loot.size() ? "-" : NpcPrices.coins(worth) + (missing > 0 ? " + ?" : "");
        String pace = c.activeMs < 30_000 ? "Timing..." : StarfallHud.rate(c.stars, c.activeMs) + " / hour";
        String hourly = c.activeMs < 30_000 || missing > 0 || c.loot.isEmpty() ? "Est. coins" :
                NpcPrices.coins(Math.round(worth * 3_600_000.0 / c.activeMs)) + " / hour";
        String best = c.bestMs <= 0 ? "Full chains" : String.format(Locale.ROOT, "Best %.1fs", c.bestMs / 1000.0);
        for (int i = 0; i < 4; i++) {
            int sx = left() + i * sw;
            if (i > 0) Draw.rect(g, sx - 5, sy + 10, 1, sh - 18, Theme.hair());
            String label = switch (i) { case 0 -> "Runs"; case 1 -> "Stars"; case 2 -> "Creatures"; default -> "Est. loot"; };
            String value = switch (i) { case 0 -> number(c.runs); case 1 -> number(c.stars); case 2 -> number(c.creatures); default -> estimate; };
            String detail = switch (i) { case 0 -> best; case 1 -> pace; case 2 -> c.stars > 0 ? percent((double)c.creatures / c.stars) + " of stars" : "No stars yet"; default -> hourly; };
            int px = sx + 3;
            Draw.text(g, font, label, px, sy + (shortView() ? 6 : 10), muted());
            float scale = shortView() || sw < 85 || font.width(value) * 1.5 > sw - 14 ? 1f : 1.5f;
            scaled(g, Draw.fit(font, value, sw - 12), px, sy + (shortView() ? 20 : 23), scale,
                    i == 3 && !estimate.equals("-") ? Theme.obs() : Theme.text());
            if (!shortView()) Draw.text(g, font, Draw.fit(font, detail, sw - 12), px, sy + 41, muted());
        }
    }

    private void scaled(GuiGraphicsExtractor g, String text, int x, int y, float scale, int colour) {
        g.pose().pushMatrix();
        g.pose().translate((float) x, (float) y);
        g.pose().scale(scale, scale);
        Draw.text(g, font, text, 0, 0, colour);
        g.pose().popMatrix();
    }

    private void drawSky(GuiGraphicsExtractor g, int mx, int my, long now) {
        int sy = y() + 10;
        int sky = Draw.lerp(Theme.bg(), Theme.accent(), .17f);
        Draw.roundedRect(g, x()+1, y()+1, w()-2, header()-1, 2, sky, true, true, false, false);
        // A small patch of night sky stays between the text and controls on wider screens.
        if (span() >= 390) {
            int start = left() + 164, space = periodX() - start - 10;
            for (int i = 0; i < 28; i++)
                Draw.rect(g, start + i * 47 % space, y() + 4 + i * 23 % (header() - 8), 1, 1,
                        Draw.lerp(sky, Theme.text(), .18f + (i % 5) * .09f));
            int[] xx = {4, 27, 45, 54, 63, 78, 96};
            int[] yy = {30, 16, 55, 48, 41, 78, 65};
            for (int i = 0; i < xx.length; i++) {
                int cx = start + xx[i] * space / 100, cy = y() + yy[i] * header() / 100;
                if (i > 0) {
                    int px = start + xx[i - 1] * space / 100, py = y() + yy[i - 1] * header() / 100;
                    int steps = Math.max(Math.abs(cx - px), Math.abs(cy - py));
                    for (int j = 1; j < steps; j += 3) Draw.rect(g, px + (cx - px) * j / steps,
                            py + (cy - py) * j / steps, 1, 1, Draw.lerp(sky, Theme.accent(), .6f));
                }
                StarfallHud.star(g, cx, cy, i == 1 || i == 5 ? 4 : 2, i == 1 || i == 5 ? Theme.text() : Theme.accent());
            }
        }

        int cx = left() + 10;
        StarfallHud.star(g, cx, sy + 9, 8, Theme.accent());
        StarfallHud.star(g, cx, sy + 9, 3, Theme.text());
        StarfallHud.star(g, cx + 8, sy + 1, 2, Theme.obs());
        scaled(g, "Orion's Starfall", cx + 17, sy + 3, span() < 365 ? 1f : 1.5f, Theme.text());
        boolean active = ledger.recent(now) && ledger.length != 0;
        String title = active ? StarfallHud.stage(ledger.stage, ledger.length) : "Hunt journal";
        String last = active && !ledger.latest.isEmpty() ? "  ·  " + ledger.latest : "";
        int by = y() + header() - (shortView() ? 16 : 21);
        Draw.text(g, font, Draw.fit(font, title + last, Math.min(160, periodX() - left() - 2)), left() + 2, by, muted());
        long boost = StarfallTracker.boostSeconds(now);
        if (boost > 0)
            Draw.textRight(g, font, "Dragonfall  +" + ledger.magicFind + " MF  " + StarfallHud.time(boost), right(), by, Theme.obs());
        Draw.roundedRect(g, periodX(), sy, 108, 21, 6, Draw.alpha(Theme.bg(), .6f));
        for (int i = 0; i < 2; i++) {
            int sx = periodX() + i * 53 + 2;
            boolean selected = total == (i == 1);
            if (selected || inside(mx, my, sx, sy, 51, 21))
                Draw.roundedRect(g, sx, sy + 2, 51, 17, 4, selected ? Theme.raised() : Theme.surface());
            Draw.textCentered(g, font, i == 0 ? "Session" : "All time", sx + 25, sy + 7, selected ? Theme.text() : muted());
        }
        if (inside(mx, my, right() - 21, sy, 21, 21)) Draw.roundedRect(g, right() - 21, sy, 21, 21, 5, Theme.hover());
        for (int j = -3; j <= 3; j++) {
            Draw.rect(g, right() - 11 + j, sy + 10 + j, 1, 1, Theme.text());
            Draw.rect(g, right() - 11 + j, sy + 10 - j, 1, 1, Theme.text());
        }
    }

    private void change(int next, boolean allTime) {
        tab = next;
        total = allTime;
        offset = 0;
        refresh = 0;
        grab = -1;
    }

    @Override public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
        if (click.button() != 0) return false;
        double mx = click.x(), my = click.y();
        if (inside(mx, my, right() - 21, y() + 10, 21, 21)) onClose();
        else if (inside(mx, my, periodX(), y() + 10, 108, 21)) change(tab, mx >= periodX() + 54);
        else if (inside(mx, my, left(), tabsY(), TAB * 3, 24)) change((int)(mx - left()) / TAB, total);
        else if (tab == 1 && inside(mx, my, right() - 48, tabsY(), 48, 23)) DropPricesScreen.openStarfall();
        else if (maxScroll() > 0 && inside(mx, my, right(), top(), 9, visible() * ROW)) {
            int thumb = Draw.scrollbar(null, 0, top(), visible() * ROW, maxScroll() * ROW, offset * ROW, 0);
            int size = Draw.scrollThumb(visible() * ROW, maxScroll() * ROW);
            grab = my >= thumb && my < thumb + size ? (int)my - thumb : size / 2;
            scrollTo((int) my);
        } else if (tab == 1 && inside(mx, my, left(), top(), span(), visible() * ROW)) {
            build(System.currentTimeMillis());
            int row = offset + (int)(my - top()) / ROW;
            if (row < rows.size())
                minecraft.setScreen(new com.endsight.storage.RecipeUsesScreen(this, rows.get(row).name, null));
        } else if (tab == 2 && inside(mx, my, left(), top(), span(), visible() * ROW)) {
            build(System.currentTimeMillis());
            int row = offset + (int)(my - top()) / ROW;
            if (row < rows.size()) StarfallTracker.pin(rows.get(row).name);
        } else return super.mouseClicked(click, twice);
        return true;
    }

    private void scrollTo(int my) {
        offset = Math.round(Draw.scrollFromThumb(top(), visible() * ROW, maxScroll() * ROW, my, grab) / (float)ROW);
    }

    @Override public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (grab < 0) return false;
        scrollTo((int)click.y());
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent click) { grab = -1; return super.mouseReleased(click); }

    @Override public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        offset = Math.clamp(offset - (int)Math.signum(dy), 0, maxScroll());
        return true;
    }

    @Override public boolean keyPressed(KeyEvent key) {
        switch (key.key()) {
            case 262, 263 -> change(Math.floorMod(tab + (key.key() == 262 ? 1 : -1), TABS.length), total);
            case 264, 265 -> offset = Math.clamp(offset + (key.key() == 264 ? 1 : -1), 0, maxScroll());
            default -> { return super.keyPressed(key); }
        }
        return true;
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
