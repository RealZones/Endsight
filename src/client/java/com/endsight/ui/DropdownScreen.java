package com.endsight.ui;

import com.endsight.hud.HudPlacementScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The other menu style: every category as a short column you can drag, the way the old
 * 1.8 clients laid theirs out. A click flips a module, a right-click opens its settings
 * under it, a middle-click binds it. Nothing here has its own idea of a setting - the
 * rows are the same {@link Setting}s the pages draw, so both menus always agree.
 *
 * There are no switches drawn. A module that is on is filled in the accent and one that is
 * off is not, which is the whole point of the style: forty modules read at a glance. Inside
 * an open module, a setting that is on is accent text with a bar beside it.
 *
 * Like the pages, nothing is a widget. {@link #layout()} places every row again for each
 * frame and each click, so dragging, scrolling, filtering and opening a module can never
 * leave a hit box behind where a row used to be.
 */
public final class DropdownScreen extends Screen {
    /**
     * The first cut used 104-wide columns, 12-high modules and 11-high settings with every
     * line centred, and an open module was a wall of blue: a slider's fill looked exactly
     * like a toggle that was on, and labels ran into "...". Settings now read like a list -
     * label on the left, value on the right - with a track under each slider, and get the
     * room for it.
     */
    private static final int W = 124, HEAD = 18, ROW = 14, SROW = 14, SLIDER = 22, GAP = 6, MARGIN = 10, STRIP = 3,
            PAD = 8, TOP = 30, SEARCH_W = 180;
    /**
     * Fixed colours, not the theme: this style is asked for by its look, so it keeps it
     * whatever palette the rest of the mod wears. Sampled from a screenshot of the original.
     */
    private static final int HEADER = 0xFF04309C, BODY = 0xFF191919, ON = 0xFF0546E2, ON_HOT = 0xFF1A5CF0,
            EDGE = 0xFF072E9C, HOT = 0xFF262626, TEXT = 0xFFD8D8D8, ON_TEXT = 0xFFB4DCFF, SUB = 0xFF121212,
            DIM = 0xFF8A8A8A, WHITE = 0xFFFFFFFF, TRACK = 0xFF3A3A3A;
    private static final String MENU = "Menu";

    /** Kept for the session, so the columns are where you left them next time you open it. */
    private static final Map<String, int[]> placed = new HashMap<>();
    private static final List<String> order = new ArrayList<>();
    private static final Set<String> collapsed = new HashSet<>();
    private static final Set<String> open = new HashSet<>();
    private static String query = "";
    /**
     * Per opening, not kept for the session. Kept, a scroll from a tall open module stayed
     * after the module closed, and dragged columns rode it off the top with their headers
     * out of reach (Fear, 2026-11-28: "my shits all out of screen ... cant drag em back").
     */
    private int scroll;

    private final ModuleRegistry registry;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, int[]> panelBox = new LinkedHashMap<>();
    private String dragging, pressed;
    private int grabX, grabY;
    private double pressX, pressY;
    private Hit sliding;
    private String binding;
    private int contentBottom;

    /** One clickable thing this frame. Later hits sit on top of earlier ones. */
    private record Hit(int x, int y, int w, int h, String panel, Runnable left, Runnable right, Runnable middle,
                       Setting.Slider slider, String tip) {
        boolean at(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record Panel(String title, List<Module> modules) { }

    public DropdownScreen(ModuleRegistry registry) {
        super(Component.literal("Endsight"));
        this.registry = registry;
    }

    @Override
    public void tick() {
        super.tick();
        // Changing the style on the Appearance page lands you in the other menu at once.
        if (!Theme.dropdown() && minecraft != null) minecraft.setScreen(new EndsightScreen("Endsight", registry));
    }

    // ── what is shown ─────────────────────────────────────────────────────────

    private List<Panel> panels() {
        List<Panel> out = new ArrayList<>();
        for (String category : registry.categories()) {
            List<Module> mods = new ArrayList<>();
            registry.grouped(category, query).values().forEach(mods::addAll);
            if (!mods.isEmpty()) out.add(new Panel(category, mods));
        }
        // The menu's own doors, as one more column, so the board needs no bar of its own.
        if (query.isBlank()) out.add(new Panel(MENU, List.of(
                Module.group("@menu.hud", "Edit HUD", "Move and resize your readouts.", MENU, List.of()),
                Module.group("@menu.chatdrag", "Drag HUD in chat", "Open chat and drag a readout where it is.", MENU, List.of()),
                Module.group("@menu.appearance", "Appearance", "Theme and menu style.", MENU, List.of()),
                Module.group("@menu.reset", "Reset layout", "Put every column back and close everything.", MENU, List.of()))));
        for (Panel p : out) if (!order.contains(p.title())) order.add(p.title());
        out.sort((a, b) -> Integer.compare(order.indexOf(a.title()), order.indexOf(b.title())));
        return out;
    }

    // ── layout, recomputed for every frame and every click ────────────────────

    /**
     * Columns you have not dragged flow left to right and wrap, and each one in the second
     * row sits under whatever is above it right now. The first version gave the second row
     * a fixed height, and opening a module ran its settings straight into the column below.
     * A dragged column stays exactly where it was dropped.
     */
    private void layout() {
        hits.clear();
        panelBox.clear();
        contentBottom = 0;
        List<Panel> panels = panels();
        List<Panel> natural = new ArrayList<>(panels);
        List<String> cats = registry.categories();
        natural.sort((a, b) -> Integer.compare(rank(cats, a.title()), rank(cats, b.title())));
        int cols = Math.max(1, (width - MARGIN * 2 + GAP) / (W + GAP));
        int[] colBottom = new int[cols];
        java.util.Arrays.fill(colBottom, TOP);
        // Which stack a column belongs to is decided from module counts alone, never from
        // what is open or folded right now, and a dragged column keeps its slot. Both used
        // to feed in: opening a module made its stack the tallest, so a wrapped column
        // jumped to another stack, and pinning one by clicking its header shifted every
        // column after it along by one. That was the "click one and another moves under it".
        int[] slotRows = new int[cols];
        Map<String, List<Hit>> own = new HashMap<>();
        int auto = 0;
        for (Panel p : natural) {
            String title = p.title();
            int col;
            if (auto < cols) {
                col = auto;
            } else {
                col = 0;
                for (int c = 1; c < cols; c++) if (slotRows[c] < slotRows[col]) col = c;
            }
            auto++;
            slotRows[col] += p.modules().size() + 2;
            int x, y;
            int[] at = placed.get(title);
            if (at != null) {
                // A column dropped on a bigger window or GUI scale stays reachable on this one.
                at[0] = Math.max(0, Math.min(width - W, at[0]));
                at[1] = Math.max(TOP, Math.min(Math.max(TOP, height - HEAD), at[1]));
                x = at[0];
                y = at[1] - scroll;
                col = -1;
            } else {
                x = MARGIN + col * (W + GAP);
                y = colBottom[col] - scroll;
            }
            List<Hit> mine = new ArrayList<>();
            List<Hit> before = new ArrayList<>(hits);
            hits.clear();
            hits.add(new Hit(x, y, W, HEAD, title, () -> press(title), () -> flip(collapsed, title), null, null,
                    "Drag to move. Right-click to fold."));
            int ry = y + HEAD;
            if (!collapsed.contains(title)) for (Module m : p.modules()) ry = moduleRows(title, m, x, ry);
            mine.addAll(hits);
            hits.clear();
            hits.addAll(before);
            own.put(title, mine);
            panelBox.put(title, new int[]{x, y, W, ry - y});
            if (col >= 0) colBottom[col] = ry + scroll + 2 + GAP * 2;
            contentBottom = Math.max(contentBottom, ry + scroll);
        }
        // Closing a module shrinks the board; a scroll past its new end hid everything.
        int max = Math.max(0, contentBottom - (height - 30));
        if (scroll > max) {
            scroll = max;
            layout();
            return;
        }
        // Hits go in drawing order, so the column on top answers the click.
        for (Panel p : panels) hits.addAll(own.get(p.title()));
    }

    private static int rank(List<String> cats, String title) {
        int i = cats.indexOf(title);
        return i < 0 ? Integer.MAX_VALUE : i;   // the Menu column goes last
    }

    private int moduleRows(String panel, Module m, int x, int y) {
        Runnable openIt = m.hasSettings() ? () -> flip(open, m.id()) : null;
        Runnable left = m.togglable() ? m::toggle : openIt;
        if (m.id().equals("@menu.hud")) left = HudPlacementScreen::open;
        // The pages menu has this as a switch beside Edit HUD; the dropdown had no way to it.
        if (m.id().equals("@menu.reset")) left = this::resetLayout;
        if (m.id().equals("@menu.chatdrag"))
            left = () -> com.endsight.hud.ChatHudDrag.enabled(!com.endsight.hud.ChatHudDrag.enabled());
        if (m.id().equals("@menu.appearance"))
            left = () -> minecraft.setScreen(new SettingsScreen(this, "Endsight", EndsightScreen.appearance()));
        Runnable middle = m.togglable() ? () -> binding = Keybinds.moduleId(m) : null;
        hits.add(new Hit(x, y, W, ROW, panel, left, openIt, middle, null, m.description()));
        y += ROW;
        if (!open.contains(m.id())) return y;
        boolean more = false;
        for (Setting s : m.settings()) {
            int h = rowHeight(s);
            if (s instanceof Setting.Section) {
                // Not clickable; it only takes its room.
            } else if (s instanceof Setting.Toggle t) {
                hits.add(new Hit(x, y, W, h, panel, () -> t.set().accept(!t.get().getAsBoolean()), null, null, null, t.description()));
            } else if (s instanceof Setting.Slider sl) {
                hits.add(new Hit(x, y, W, h, panel, null, null, null, sl, sl.description()));
            } else if (s instanceof Setting.Choice c) {
                hits.add(new Hit(x, y, W, h, panel, () -> c.next(1), () -> c.next(-1), null, null, c.description()));
            } else if (s instanceof Setting.Action a) {
                hits.add(new Hit(x, y, W, h, panel, a.run(), null, null, null, a.description()));
            } else if (s instanceof Setting.KeyAction k) {
                hits.add(new Hit(x, y, W, h, panel, k.run(), null, () -> binding = k.id(), null,
                        k.description() + " Middle-click to bind."));
            } else {
                // Colours, text, keybind lists and notes need room a column does not have.
                // They are not dropped: one row hands the module to its full page.
                more = true;
                continue;
            }
            y += h;
        }
        if (more) {
            hits.add(new Hit(x, y, W, SROW, panel, () -> minecraft.setScreen(new SettingsScreen(this, "Endsight", m)),
                    null, null, null, "Colours, text and the rest of this module's settings."));
            y += SROW;
        }
        return y + 4;
    }

    /** One place for row heights, so the hit boxes and the drawing can never drift apart. */
    private static int rowHeight(Setting s) {
        return s instanceof Setting.Slider ? SLIDER : SROW;
    }

    /**
     * A press on a header only arms a drag. It used to pin the column at once, so a plain
     * click took it out of the flow and the columns after it closed up around it.
     */
    private void press(String title) {
        pressed = title;
        pressX = lastX;
        pressY = lastY;
        front(title);
    }

    private void resetLayout() {
        placed.clear();
        collapsed.clear();
        open.clear();
        order.clear();
        scroll = 0;
    }

    private void grab(String title) {
        dragging = title;
        int[] box = panelBox.get(title);
        // The first drag takes the column out of the flow at the place it was showing.
        int[] at = placed.computeIfAbsent(title, t -> new int[]{box[0], box[1] + scroll});
        grabX = (int) lastX - at[0];
        grabY = (int) lastY - (at[1] - scroll);
        front(title);
    }

    private static void front(String title) {
        order.remove(title);
        order.add(title);
    }

    private static void flip(Set<String> set, String id) {
        if (!set.remove(id)) set.add(id);
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private double lastX, lastY;

    /**
     * No blur and no dimming: the columns sit straight on the game, as in the original.
     * They are opaque, so nothing behind needs dulling for them to read.
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        lastX = mouseX;
        lastY = mouseY;
        layout();
        Hit hover = top(mouseX, mouseY);
        for (Panel p : panels()) {
            g.nextStratum();   // columns rarely overlap; one stratum each keeps the cost linear
            drawPanel(g, p, hover);
        }
        g.nextStratum();
        // Typing anywhere searches. The box used to appear only once you typed, so nobody
        // knew search existed; now it is always there above the columns.
        int sx = (width - SEARCH_W) / 2;
        Draw.rect(g, sx, 7, SEARCH_W, 16, query.isEmpty() ? BODY : HEADER);
        Draw.rect(g, sx, 22, SEARCH_W, 1, query.isEmpty() ? EDGE : ON);
        if (query.isEmpty()) {
            Draw.text(g, font, "Type to search...", sx + 6, 11, DIM);
        } else {
            boolean blink = System.currentTimeMillis() / 500 % 2 == 0;
            Draw.text(g, font, Draw.fit(font, query, SEARCH_W - 28) + (blink ? "_" : ""), sx + 6, 11, WHITE);
            Draw.textRight(g, font, "Esc", sx + SEARCH_W - 6, 11, ON_TEXT);
        }
        if (binding != null) {
            String shown = "Press a key to bind. Esc clears it.";
            int w = font.width(shown) + 14;
            Draw.rect(g, (width - w) / 2, height - 22, w, 14, HEADER);
            Draw.textCentered(g, font, shown, width / 2, height - 19, WHITE);
        } else if (hover != null && !hover.tip().isEmpty()) {
            // A description only for the row under the cursor, small and out of the way.
            Draw.textCentered(g, font, Draw.fit(font, hover.tip(), width - 40), width / 2, height - 14, DIM);
        }
    }

    private void drawPanel(GuiGraphicsExtractor g, Panel p, Hit hover) {
        int[] box = panelBox.get(p.title());
        if (box == null) return;
        int x = box[0], y = box[1], h = box[3];
        boolean folded = collapsed.contains(p.title());
        Draw.rect(g, x, y, W, HEAD, HEADER);
        Draw.textCentered(g, font, p.title(), x + W / 2, y + 5, WHITE);
        if (folded) {
            Draw.rect(g, x, y + HEAD, W, STRIP, EDGE);
            return;
        }
        Draw.rect(g, x, y + HEAD, W, h - HEAD, BODY);
        int ry = y + HEAD;
        for (Module m : p.modules()) {
            boolean on = m.id().equals("@menu.chatdrag") ? com.endsight.hud.ChatHudDrag.enabled()
                    : m.togglable() && m.isEnabled();
            boolean hot = hover != null && hover.y() == ry && hover.x() == x && hover.slider() == null;
            if (on) Draw.rect(g, x, ry, W, ROW, hot ? ON_HOT : ON);
            else if (hot) Draw.rect(g, x, ry, W, ROW, HOT);
            int colour = !m.implemented() ? DIM : on ? ON_TEXT : TEXT;
            String name = binding != null && binding.equals(Keybinds.moduleId(m)) ? "..." : m.title();
            // Room is kept on both sides for the arrow, so the name stays truly centred.
            Draw.textCentered(g, font, Draw.fit(font, name, W - 30), x + W / 2, ry + 3, colour);
            if (m.hasSettings() && !m.id().startsWith("@menu.")) {
                // Right-click opening the settings was invisible; the arrow says there is more.
                MenuIcons.arrow(g, x + W - 14, ry + 1, open.contains(m.id()) ? MenuIcons.Arrow.DOWN : MenuIcons.Arrow.RIGHT,
                        on ? ON_TEXT : DIM);
            }
            ry += ROW;
            if (open.contains(m.id())) ry = drawSettings(g, m, x, ry, hover);
        }
        Draw.rect(g, x, y + h, W, STRIP, EDGE);
    }

    private int drawSettings(GuiGraphicsExtractor g, Module m, int x, int y, Hit hover) {
        int start = y;
        int left = x + PAD, right = x + W - PAD;
        // Laid out first and painted after: the block's height is only known once its rows are.
        List<Runnable> rows = new ArrayList<>();
        boolean more = false;
        for (Setting s : m.settings()) {
            final int ry = y;
            boolean hot = hover != null && hover.y() == ry && hover.x() == x;
            if (s instanceof Setting.Section sec) {
                rows.add(() -> {
                    String t = Draw.fit(font, sec.label(), W - PAD * 2);
                    Draw.text(g, font, t, left, ry + 4, DIM);
                    int after = left + font.width(t) + 4;
                    if (after < right) Draw.rect(g, after, ry + 8, right - after, 1, TRACK);
                });
            } else if (s instanceof Setting.Toggle t) {
                // A tick box rather than a filled row: filled rows are how modules show on,
                // and a block of them under a module read as more modules.
                rows.add(() -> {
                    boolean on = t.get().getAsBoolean();
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    Draw.text(g, font, Draw.fit(font, t.label(), W - PAD * 2 - 14), left, ry + 3, on ? WHITE : TEXT);
                    Draw.rect(g, right - 8, ry + 3, 8, 8, on ? ON_HOT : DIM);
                    if (!on) Draw.rect(g, right - 7, ry + 4, 6, 6, SUB);
                });
            } else if (s instanceof Setting.Slider sl) {
                rows.add(() -> {
                    boolean live = hot || sliding != null && sliding.slider() == sl;
                    if (live) Draw.rect(g, x + 3, ry, W - 6, SLIDER, HOT);
                    labelValue(g, sl.label(), sl.display(), left, right, ry + 3, TEXT, ON_TEXT);
                    // Its own track and knob, so it can never be mistaken for a toggle that is on.
                    int track = right - left, at = left + (int) Math.round(track * sl.fraction());
                    Draw.rect(g, left, ry + 15, track, 2, TRACK);
                    Draw.rect(g, left, ry + 15, at - left, 2, live ? ON_HOT : ON);
                    Draw.rect(g, Math.min(right - 3, Math.max(left, at - 1)), ry + 13, 3, 6, WHITE);
                });
            } else if (s instanceof Setting.Choice c) {
                rows.add(() -> {
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    labelValue(g, c.label(), c.get().get(), left, right, ry + 3, TEXT, ON_TEXT);
                });
            } else if (s instanceof Setting.Action a) {
                rows.add(() -> {
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    Draw.text(g, font, Draw.fit(font, a.label(), W - PAD * 2), left, ry + 3, hot ? WHITE : TEXT);
                });
            } else if (s instanceof Setting.KeyAction k) {
                rows.add(() -> {
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    String key = binding != null && binding.equals(k.id()) ? "..." : label(Keybinds.get(k.id()));
                    labelValue(g, k.label(), key, left, right, ry + 3, TEXT, DIM);
                });
            } else {
                more = true;
                continue;
            }
            y += rowHeight(s);
        }
        if (more) {
            final int ry = y;
            boolean hot = hover != null && hover.y() == ry && hover.x() == x;
            rows.add(() -> {
                if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                Draw.text(g, font, "All settings", left, ry + 3, hot ? WHITE : DIM);
                MenuIcons.arrow(g, right - 10, ry + 1, MenuIcons.Arrow.RIGHT, hot ? WHITE : DIM);
            });
            y += SROW;
        }
        Draw.rect(g, x, start, W, y - start + 4, SUB);
        // The open module's colour down the left edge ties its rows to it, so the module
        // below does not look like one more setting.
        Draw.rect(g, x, start, 2, y - start + 4, ON);
        rows.forEach(Runnable::run);
        return y + 4;
    }

    /** Label left, value right; the label gives way first, since the value is what changes. */
    private void labelValue(GuiGraphicsExtractor g, String label, String value, int left, int right, int y,
                            int labelColour, int valueColour) {
        String v = Draw.fit(font, value, (right - left) / 2);
        int room = right - left - font.width(v) - 6;
        Draw.text(g, font, Draw.fit(font, label, room), left, y, labelColour);
        Draw.textRight(g, font, v, right, y, valueColour);
    }

    private static String label(int key) {
        return key == Keybinds.NONE ? "None" : Keybinds.label(key);
    }

    // ── input ─────────────────────────────────────────────────────────────────

    private Hit top(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).at(mx, my)) return hits.get(i);
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        lastX = event.x();
        lastY = event.y();
        layout();
        if (binding != null) {
            // A mouse button is a key like any other, so binding one is allowed.
            Keybinds.set(binding, Keybinds.mouse(event.button()));
            binding = null;
            return true;
        }
        Hit hit = top(event.x(), event.y());
        if (hit == null) return super.mouseClicked(event, doubleClick);
        front(hit.panel());
        if (hit.slider() != null && event.button() == 0) {
            sliding = hit;
            slide(event.x());
            return true;
        }
        Runnable action = switch (event.button()) {
            case 0 -> hit.left();
            case 1 -> hit.right();
            case 2 -> hit.middle();
            default -> null;
        };
        if (action != null) action.run();
        return true;
    }

    private void slide(double mx) {
        Setting.Slider s = sliding.slider();
        double f = Math.max(0, Math.min(1, (mx - sliding.x() - PAD) / (double) (W - PAD * 2)));
        s.set().accept(s.clamp(s.min() + f * (s.max() - s.min())));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (sliding != null) {
            slide(event.x());
            return true;
        }
        if (dragging == null && pressed != null && Math.hypot(event.x() - pressX, event.y() - pressY) >= 3) {
            lastX = pressX;
            lastY = pressY;
            grab(pressed);
            pressed = null;
        }
        if (dragging != null) {
            int[] at = placed.get(dragging);
            // Kept on screen by its header, so a column can never be dropped out of reach.
            at[0] = Math.max(0, Math.min(width - W, (int) event.x() - grabX));
            at[1] = Math.max(TOP - scroll, Math.min(height - HEAD - scroll, (int) event.y() - grabY)) + scroll;
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = null;
        pressed = null;
        sliding = null;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // The whole board scrolls, not a column: with tall open modules something can run
        // past the bottom, and scrolling the board keeps every column's top where it was.
        int max = Math.max(0, contentBottom - (height - 30));
        scroll = Math.max(0, Math.min(max, scroll - (int) (scrollY * 20)));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (binding != null) return true;
        if (event.isAllowedChatCharacter() && query.length() < 60) {
            query += event.codepointAsString();
            registry.invalidateSearch();
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (binding != null) {
            if (event.key() == 256) Keybinds.clear(binding); else Keybinds.set(binding, event.key());
            binding = null;
            return true;
        }
        if (event.key() == 259 && !query.isEmpty()) {
            query = query.substring(0, query.length() - 1);
            registry.invalidateSearch();
            return true;
        }
        if (event.key() == 256 && !query.isEmpty()) {
            query = "";
            registry.invalidateSearch();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
