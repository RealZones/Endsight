package com.endsight.qol;

import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Drop Alerts' Always and Never lists as a searchable list of every drop Endsight knows,
 * each with its two switches. Typing names into a comma list meant knowing the exact
 * chat name, and "Enderman Pet" matched nothing because the drop is "[Lvl 1] Enderman".
 * Picking from the tier list cannot be spelled wrong. A name that is not listed can still
 * be added: search for it and the first row offers it.
 *
 * Like the menus, nothing here is a widget but the search box: rows and their switches are
 * laid out again every frame and every click, because they scroll and filter.
 */
final class DropPickerScreen extends Screen {
    private static final int ROW = 18, CHIP = 46;
    private final Screen parent;
    private EditBox search;
    private int scroll;
    private final List<Row> rows = new ArrayList<>();
    private int listTop, listBottom, px, pw;

    /** One row this frame: a drop, where it sits, and where its two switches are. */
    private record Row(String name, int tier, boolean typed, int y, int alwaysX, int neverX) { }

    DropPickerScreen(Screen parent) {
        super(Component.literal("Pick drops"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        String draft = search == null ? "" : search.getValue();
        layoutPanel();
        search = new EditBox(font, px + 12, listTop - 26, pw - 24, 18, Component.literal("Search drops"));
        search.setHint(Component.literal("Search drops, or type a name to add"));
        search.setValue(draft);
        search.setResponder(v -> scroll = 0);
        addRenderableWidget(search);
        setInitialFocus(search);
    }

    private void layoutPanel() {
        pw = Math.min(440, width - 24);
        px = (width - pw) / 2;
        int ph = Math.min(380, height - 24), py = (height - ph) / 2;
        listTop = py + 72;
        listBottom = py + ph - 30;
    }

    /** What the search shows: matching drops, and the typed name itself when it is not one. */
    private List<Drops.Known> matches() {
        String q = search == null ? "" : search.getValue().trim().toLowerCase(Locale.ROOT);
        List<Drops.Known> out = new ArrayList<>();
        // Already on a list but not in the tier list (typed earlier): still shown, so it can be undone.
        List<Drops.Known> all = new ArrayList<>(Drops.known());
        for (String list : new String[]{LootAlerts.always(), LootAlerts.never()})
            for (String e : list.split(",")) {
                String name = e.trim();
                if (name.isEmpty()) continue;
                boolean seen = all.stream().anyMatch(k -> DropAlertRules.key(k.name()).equals(DropAlertRules.key(name)));
                if (!seen) all.add(0, new Drops.Known(name, -1));
            }
        for (Drops.Known k : all) if (q.isEmpty() || k.name().toLowerCase(Locale.ROOT).contains(q)) out.add(k);
        return out;
    }

    private void layoutRows() {
        rows.clear();
        layoutPanel();
        int y = listTop - scroll;
        int alwaysX = px + pw - 12 - CHIP * 2 - 4, neverX = px + pw - 12 - CHIP;
        String q = search == null ? "" : search.getValue().trim();
        List<Drops.Known> found = matches();
        boolean exact = found.stream().anyMatch(k -> DropAlertRules.key(k.name()).equals(DropAlertRules.key(q)));
        for (Drops.Known k : found) {
            rows.add(new Row(k.name(), k.tier(), false, y, alwaysX, neverX));
            y += ROW;
        }
        // Last, so the real drops that match come first; it is for names the list lacks.
        if (!q.isEmpty() && !exact) rows.add(new Row(q, -1, true, y, alwaysX, neverX));
    }

    private int maxScroll() {
        int content = rows.size() * ROW;
        return Math.max(0, content - (listBottom - listTop));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        layoutRows();
        scroll = Math.min(scroll, maxScroll());
        int ph = Math.min(380, height - 24), py = (height - ph) / 2;
        Draw.roundedRect(g, px, py, pw, ph, Theme.RADIUS_LG, Theme.bg());
        Draw.text(g, font, "Pick drops", px + 12, py + 12, Theme.text());
        Draw.text(g, font, "Always: alerts whatever its price.  Never: stays silent.", px + 12, py + 26, Theme.muted());
        super.extractRenderState(g, mx, my, delta);

        g.enableScissor(px, listTop, px + pw, listBottom);
        for (Row r : rows) {
            if (r.y() + ROW < listTop || r.y() > listBottom) continue;
            g.nextStratum();   // rows never overlap; one stratum each keeps a long list cheap
            boolean hot = mx >= px && mx < px + pw && my >= Math.max(listTop, r.y()) && my < Math.min(listBottom, r.y() + ROW);
            if (hot) Draw.rect(g, px + 6, r.y(), pw - 12, ROW, Theme.hover());
            int colour = r.typed() ? Theme.accent() : r.tier() < 0 ? Theme.text() : 0xFF000000 | Drops.colour(r.tier());
            String label = r.typed() ? "Add \"" + r.name() + "\"" : r.name();
            Draw.text(g, font, Draw.fit(font, label, r.alwaysX() - px - 24), px + 14, r.y() + 5, colour);
            chip(g, r.alwaysX(), r.y() + 2, "Always", DropAlertRules.has(LootAlerts.always(), r.name()), Theme.pos(), mx, my);
            chip(g, r.neverX(), r.y() + 2, "Never", DropAlertRules.has(LootAlerts.never(), r.name()), Theme.neg(), mx, my);
        }
        g.disableScissor();
        if (rows.isEmpty()) Draw.textCentered(g, font, "Nothing matches.", width / 2, listTop + 10, Theme.muted());
        if (maxScroll() > 0) Draw.scrollbar(g, px + pw - 5, listTop, listBottom - listTop, maxScroll(), scroll, 0);

        int always = count(LootAlerts.always()), never = count(LootAlerts.never());
        Draw.text(g, font, always + " always  ·  " + never + " never", px + 12, listBottom + 11, Theme.muted());
        Draw.textRight(g, font, "Esc when done", px + pw - 12, listBottom + 11, Theme.muted());
    }

    private void chip(GuiGraphicsExtractor g, int x, int y, String label, boolean on, int colour, int mx, int my) {
        boolean hot = mx >= x && mx < x + CHIP && my >= y && my < y + ROW - 4 && my >= listTop && my < listBottom;
        int fill = on ? colour : hot ? Theme.raised() : Theme.surface();
        Draw.roundedRect(g, x, y, CHIP, ROW - 4, 4, fill);
        Draw.textCentered(g, font, label, x + CHIP / 2, y + 3, on ? 0xFFFFFFFF : hot ? Theme.text() : Theme.muted());
    }

    private static int count(String list) {
        int n = 0;
        for (String e : list.split(",")) if (!e.isBlank()) n++;
        return n;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (super.mouseClicked(event, doubleClick)) return true;
        if (event.button() != 0) return false;
        layoutRows();
        double mx = event.x(), my = event.y();
        if (my < listTop || my >= listBottom) return false;
        for (Row r : rows) {
            if (my < r.y() + 2 || my >= r.y() + ROW - 2) continue;
            // An item is on one list at most: marking it Never takes it off Always.
            if (mx >= r.alwaysX() && mx < r.alwaysX() + CHIP) {
                boolean on = !DropAlertRules.has(LootAlerts.always(), r.name());
                LootAlerts.always(DropAlertRules.with(LootAlerts.always(), r.name(), on));
                if (on) LootAlerts.never(DropAlertRules.with(LootAlerts.never(), r.name(), false));
                return true;
            }
            if (mx >= r.neverX() && mx < r.neverX() + CHIP) {
                boolean on = !DropAlertRules.has(LootAlerts.never(), r.name());
                LootAlerts.never(DropAlertRules.with(LootAlerts.never(), r.name(), on));
                if (on) LootAlerts.always(DropAlertRules.with(LootAlerts.always(), r.name(), false));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        layoutRows();
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (dy * ROW * 2)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == 256) { onClose(); return true; }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        com.endsight.Config.save(com.endsight.EndsightClient.registry());
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
