package com.endsight.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * One module's settings, laid out from its {@link Setting} list.
 *
 * Deliberately the same panel, sidebar width, header height and palette as the
 * module browser, so opening settings feels like moving within one thing rather than
 * arriving somewhere else. The sidebar is kept - empty of nav but carrying the brand
 * and a back target - because a panel that changes shape between screens is the
 * cheapest way to make a UI feel unfinished.
 */
public class SettingsScreen extends Screen {

    private final Screen parent;
    private final String brand;
    private final Module module;
    private final boolean embedded;
    private int embeddedX, embeddedY, embeddedW, clipTop, clipBottom;
    private int overlayLeft, overlayTop, overlayRight, overlayBottom;
    private String settingsQuery = "";
    private final Set<Integer> collapsed = new HashSet<>();

    /** Where the page is going. Wheel, clamping and restore all write this. */
    private int scroll;
    /**
     * Where the page is drawn: chases {@link #scroll} each frame. A wheel tick used to
     * move the page 26 units in one frame, which reads as a cut, not a scroll. Layout
     * and hit testing both read this, so a click lands on what is on screen.
     */
    private float shownScroll;
    private final Anim scrollAnim = new Anim();
    private int contentHeight;
    private Setting.Slider dragging;
    /** The id waiting for a key, or null. One at a time - two would race for the press. */
    private String binding;
    private boolean suppressCharacter;
    /** The command row being typed into, or null. */
    private Setting.Command editing;
    private TextFieldHelper commandInput;
    /** The colour picker; open when a Color row's swatch was clicked. */
    private final ColorPicker picker = new ColorPicker();
    private final KeybindsView keys = new KeybindsView();

    private final Map<String, Anim> anims = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private List<SettingsOutline.Entry> outline;
    private List<Setting> outlineSettings;
    private int outlineSize;
    private Set<Integer> outlineCollapsed = Set.of();
    private String outlineQuery = "";
    private long outlineAt;
    private Setting.Command outlineFocus;

    private record Row(Setting setting, int index, boolean expanded, boolean matching, int children,
                       int x, int y, int w, int h) {
    }
    private record WrappedNote(Font font, String text, int width, List<String> lines, long at) { }
    private final Map<Setting.Note, WrappedNote> wrappedNotes = new IdentityHashMap<>();

    private static final int ROW_H = 46;
    /** Lower than a setting row, so a heading reads as a break in the list rather than another item in it. */
    private static final int SECTION_ROW_H = 24;
    /** Room above a grouped page's next feature, with a rule in it. */
    private static final int HEAD_GAP = 10;
    /** A note wraps to this many lines at most; a tier with forty items is still a glance. */
    private static final int NOTE_LINES = 6;

    private int noteH(Setting.Note n, int w) {
        return 24 + noteLines(n, w).size() * 11;
    }

    private List<String> noteLines(Setting.Note note, int width) {
        WrappedNote cached = wrappedNotes.get(note);
        long now = System.currentTimeMillis();
        // description() is live and some build it from scratch (Powder Tracker formats and
        // filters upgrades), so it is only re-asked a few times a second, not per measure.
        if (cached != null && cached.font() == font && cached.width() == width && now - cached.at() < 250) {
            return cached.lines();
        }
        String text = note.description();
        if (cached != null && cached.font() == font && cached.width() == width && cached.text().equals(text)) {
            wrappedNotes.put(note, cached = new WrappedNote(font, text, width, cached.lines(), now));
        } else {
            cached = new WrappedNote(font, text, width, Draw.wrap(font, text, Math.max(20, width - 16), NOTE_LINES), now);
            wrappedNotes.put(note, cached);
        }
        return cached.lines();
    }
    private static final int TRACK_H = 4;
    private static final int KNOB = 10;
    /**
     * A slider in the right-hand column with every other control, once a row has the width.
     * Under its label it took a taller row and made the column of switches stutter.
     */
    private static final int INLINE_SLIDER_ROW = 360, INLINE_TRACK = 130, INLINE_VALUE = 46;

    private static boolean inline(int rowWidth) {
        return rowWidth >= INLINE_SLIDER_ROW;
    }

    /**
     * Where each module's page was scrolled to, and which page was open when the GUI
     * was closed - so opening it again lands where you left it, not on a fresh browser.
     * Cleared by Back and Escape, which are you leaving the page on purpose.
     */
    private static final Map<String, Integer> scrolls = new HashMap<>();
    private static final Map<String, Set<Integer>> sectionViews = new HashMap<>();
    private static String openModule;

    public SettingsScreen(Screen parent, String brand, Module module) {
        this(parent, brand, module, false);
    }

    private SettingsScreen(Screen parent, String brand, Module module, boolean embedded) {
        super(Component.literal(module.title()));
        this.parent = parent;
        this.brand = brand;
        this.module = module;
        this.embedded = embedded;
        Set<Integer> previousSections = sectionViews.get(module.id());
        if (previousSections != null) collapsed.addAll(previousSections);
        else if (embedded) collapsed.addAll(SettingsOutline.initiallyCollapsed(module.settings()));
        if (!embedded) {
            this.scroll = scrolls.getOrDefault(module.id(), 0);
            this.shownScroll = scroll;
            openModule = module.id();
        }
    }

    static SettingsScreen embedded(Screen parent, String brand, Module module) {
        return new SettingsScreen(parent, brand, module, true);
    }

    @Override
    protected void init() {
        // Resize and resource-driven reinitialization must remeasure using the current font.
        wrappedNotes.clear();
    }

    @Override
    public void tick() { suppressCharacter = false; }

    int embeddedHeight(int width, String query) {
        embeddedW = width;
        settingsQuery = query;
        layout();
        return contentHeight;
    }

    void embeddedBounds(int x, int y, int width, int top, int bottom, String query) {
        embeddedX = x; embeddedY = y; embeddedW = width;
        clipTop = top; clipBottom = bottom; settingsQuery = query;
        layout();
    }

    void embeddedPopupBounds(int left, int top, int right, int bottom) {
        overlayLeft = left; overlayTop = top; overlayRight = right; overlayBottom = bottom;
    }

    void renderEmbedded(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        drawRows(g, font, mouseX, mouseY);
    }

    void renderEmbeddedOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!picker.open() || !placePicker()) return;
        g.enableScissor(popupLeft(), popupTop(), popupRight(), popupBottom());
        try { picker.draw(g, font, mouseX, mouseY); }
        finally { g.disableScissor(); }
    }

    boolean capturesKeyboard() { return binding != null || editing != null || picker.typing() || suppressCharacter; }
    boolean bindingKey() { return binding != null; }

    int focusedCommandBottom() {
        for (Row row : rows) if (row.setting() == editing) return row.y() + row.h() + 4;
        return -1;
    }

    private void focusCommand(Setting.Command command) {
        editing = command;
        binding = null;
        // Vanilla editing supplies selection, Unicode-safe deletion and clipboard
        // shortcuts without replacing the hand-laid-out row with a separate widget.
        commandInput = new TextFieldHelper(command::command, command::command,
                () -> StringUtil.filterText(TextFieldHelper.getClipboardContents(minecraft)),
                TextFieldHelper.createClipboardSetter(minecraft), value -> true);
        commandInput.setCursorToEnd();
    }

    void cancelInteractions() {
        dragging = null; binding = null; editing = null; suppressCharacter = false; picker.close();
    }

    /** The id of the settings page that was open when the GUI last closed, or null. */
    public static String openModule() {
        return openModule;
    }

    @Override
    public void removed() {
        if (!embedded) scrolls.put(module.id(), scroll);
        super.removed();
    }

    /** Back to the browser, on purpose: the next open starts there. */
    private void back() {
        openModule = null;
        minecraft.setScreen(parent);
    }

    private final ThemeRow themeRow = new ThemeRow();

    private int panelX() { return Theme.panelX(width); }
    private int panelY() { return Theme.panelY(height); }
    private int panelW() { return Theme.panelW(width); }
    private int panelH() { return Theme.panelH(height); }
    private int contentX() { return embedded ? embeddedX : panelX() + Theme.SIDEBAR_W; }
    private int contentW() { return embedded ? embeddedW : panelW() - Theme.SIDEBAR_W; }
    private int contentTop() { return embedded ? clipTop : panelY() + Theme.HEADER_H; }
    private int contentBottom() { return embedded ? clipBottom : panelY() + panelH() - Theme.PAD; }

    private void layout() {
        rows.clear();
        int x = contentX() + (embedded ? 12 : Theme.PAD);
        int w = Math.max(40, contentW() - (embedded ? 24 : Theme.PAD * 2));
        int start = embedded ? embeddedY : contentTop() + Theme.PAD - Math.round(shownScroll);
        int y = start;

        for (SettingsOutline.Entry entry : outline()) {
            Setting s = entry.setting();
            int h = s instanceof Setting.Section ? (embedded ? 20 : SECTION_ROW_H)
                    : s instanceof Setting.Note n ? noteH(n, w)
                    : s instanceof Setting.Binds b ? keys.height(b, w, settingsQuery)
                    : embedded && (!(s instanceof Setting.Slider) || inline(w)) ? 34 : ROW_H;
            if (FeatureCatalog.head(s) && y != start) y += HEAD_GAP;
            rows.add(new Row(s, entry.index(), entry.expanded(), entry.matching(), entry.children(), x, y, w, h));
            y += h + 4;
        }
        contentHeight = y - start + (embedded ? 4 : Theme.PAD);
    }

    /**
     * Which rows are showing. layout() runs several times a frame and this only changes on a
     * click, a keystroke or a search, so it is kept while nothing it depends on has moved.
     * A search always recomputes: live text decides what matches.
     */
    private List<SettingsOutline.Entry> outline() {
        List<Setting> settings = module.settings();
        long now = System.currentTimeMillis();
        // The collapsed set is compared by value, not by hashCode. A Set<Integer>'s hash is
        // the sum of its members, so collapsing section 0 changed nothing and the first
        // section ignored clicks; {1,4} and {2,3} collided the same way.
        boolean stale = outline == null || settings != outlineSettings || settings.size() != outlineSize
                || !collapsed.equals(outlineCollapsed) || editing != outlineFocus
                || !settingsQuery.equals(outlineQuery)
                // A search matches live text, so it is refreshed, but a few times a second
                // rather than on each of the several layout() passes per frame.
                || (!settingsQuery.isEmpty() && now - outlineAt > 150);
        if (stale) {
            outline = SettingsOutline.visible(settings, settingsQuery, collapsed, editing);
            outlineSettings = settings;
            outlineSize = settings.size();
            outlineCollapsed = Set.copyOf(collapsed);
            outlineFocus = editing;
            outlineQuery = settingsQuery;
            outlineAt = now;
        }
        return outline;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (contentBottom() - contentTop()));
    }

    private Anim anim(String key) {
        return anims.computeIfAbsent(key, k -> new Anim());
    }

    /**
     * A control's animation, keyed by the setting object itself and a slot (0 the row,
     * 1 the control, 2 a second part such as a command's remove button). These were
     * "row:" + label and "val:" + label: two strings built per row per frame, and two
     * settings sharing a label shared one hover.
     */
    private final Map<Object, Anim[]> slots = new java.util.IdentityHashMap<>();

    private Anim anim(Object key, int slot) {
        Anim[] a = slots.computeIfAbsent(key, k -> new Anim[3]);
        if (a[slot] == null) a[slot] = new Anim();
        return a[slot];
    }

    /** Where a slider's track runs. Shared by drawing and dragging so they cannot disagree. */
    private static int trackX(Row r) {
        return inline(r.w) ? r.x + r.w - INLINE_VALUE - INLINE_TRACK : r.x;
    }

    private static int trackW(Row r) {
        return inline(r.w) ? INLINE_TRACK : Math.max(1, r.w - 60);
    }

    private static int trackY(Row r) {
        return inline(r.w) ? r.y + r.h / 2 - TRACK_H / 2 : r.y + r.h - 16;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        // One layout a frame: a target clamped here is glided to from the next frame,
        // which is too soon to see and saves laying the page out twice.
        shownScroll = scrollAnim.glide(scroll, Theme.GLIDE_MS);
        layout();
        int clamped = Math.max(0, Math.min(scroll, maxScroll()));
        if (clamped != scroll) scroll = clamped;

        Font font = this.font;
        g.fill(0, 0, width, height, Theme.scrim());

        int px = panelX(), py = panelY();
        Draw.roundedOutline(g, px - 1, py - 1, panelW() + 2, panelH() + 2,
                Theme.RADIUS_LG + 1, Theme.line(), Theme.bg());

        // sidebar, matching the browser so the panel does not change shape
        Draw.roundedRect(g, px, py, Theme.SIDEBAR_W, panelH(), Theme.RADIUS_LG,
                Theme.surface(), true, false, true, false);
        Draw.rect(g, px + Theme.SIDEBAR_W - 1, py + Theme.RADIUS_LG, 1,
                panelH() - Theme.RADIUS_LG * 2, Theme.line());
        int by = py + Theme.HEADER_H / 2 - 4;
        Draw.roundedRect(g, px + 16, by + 1, 5, 5, 2, Theme.accent());
        Draw.text(g, font, brand, px + 27, by, Theme.text());
        Draw.rect(g, px, py + Theme.HEADER_H - 1, Theme.SIDEBAR_W, 1, Theme.line());

        drawBack(g, font, mouseX, mouseY);
        drawModuleState(g, font, mouseX, mouseY);
        themeRow.layout(px, py, panelH());
        themeRow.draw(g, font, px, mouseX, mouseY);
        drawRows(g, font, mouseX, mouseY);

        // header last, so a scrolled row slides under it
        Draw.roundedRect(g, contentX(), py, contentW(), Theme.HEADER_H, Theme.RADIUS_LG,
                Theme.bg(), false, true, false, false);
        Draw.rect(g, contentX(), py + Theme.HEADER_H - 1, contentW(), 1, Theme.line());
        Draw.text(g, font, module.title(), contentX() + Theme.PAD, py + 20, Theme.text());
        int titleW = font.width(module.title());
        Draw.text(g, font, module.category(), contentX() + Theme.PAD + titleW + 10, py + 20, Theme.dim());

        if (picker.open() && placePicker()) picker.draw(g, font, mouseX, mouseY);
    }

    /**
     * Puts the picker under its row, or closes it if the row has scrolled away - a
     * picker floating over the header with nothing to belong to is worse than none.
     */
    private boolean placePicker() {
        for (Row r : rows) {
            if (r.setting != picker.setting()) continue;
            if (r.y + r.h < contentTop() || r.y > contentBottom()) break;
            // The module body can be narrower than the picker at a large GUI scale.
            // Its popup may use the panel's full width, while its drawing and input
            // remain below the pinned header. Clamp vertically before laying it out
            // so flipping above a low row cannot put its controls under the header.
            int bottom = popupBottom(), top = popupTop();
            int y = r.y + r.h + 2;
            if (y + ColorPicker.H > bottom) y = r.y - ColorPicker.H - 2;
            y = Math.max(top, Math.min(y, Math.max(top, bottom - ColorPicker.H)));
            picker.layout(r.x, y - r.h - 2, r.w, r.h, popupLeft(), popupRight(),
                    Math.max(bottom, y + ColorPicker.H));
            return true;
        }
        picker.close();
        return false;
    }

    private int popupLeft() { return embedded ? overlayLeft : contentX() + 4; }
    private int popupRight() { return embedded ? overlayRight : contentX() + contentW() - 4; }
    private int popupTop() { return embedded ? overlayTop : contentTop(); }
    private int popupBottom() { return embedded ? overlayBottom : contentBottom(); }

    private boolean inPopupViewport(int x, int y) {
        return contains(popupLeft(), popupTop(), popupRight() - popupLeft(), popupBottom() - popupTop(), x, y);
    }

    /**
     * A Choice-shaped chip with the colour itself in it and its hex beside, so the
     * value can be read without opening anything. Chroma shows as the moving colour.
     */
    private void drawSwatch(GuiGraphicsExtractor g, Font font, Row r, Setting.Color c, int mouseX, int mouseY) {
        int v = c.get().getAsInt();
        String text = v == Setting.Color.CHROMA ? "Chroma" : Setting.Color.hex(v);
        int w = valueWidth(r, text, 34);
        int cx = r.x + r.w - w, cy = r.y + r.h / 2 - 10;
        boolean open = picker.setting() == c;
        float a = anim(c, 1).to(open || contains(cx, cy, w, 20, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
        Draw.roundedRect(g, cx, cy, w, 20, Theme.RADIUS - 2, Draw.lerp(Theme.raised(), Theme.hover(), a));
        Draw.roundedRect(g, cx + 7, cy + 5, 10, 10, 3, Setting.Color.live(v));
        Draw.text(g, font, Draw.fit(font, text, Math.max(10, w - 28)), cx + 23, cy + 6,
                Draw.lerp(Theme.muted(), Theme.text(), a));
    }

    private void drawBack(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int x = panelX() + 10, y = panelY() + Theme.HEADER_H + 22, w = Theme.SIDEBAR_W - 20, h = 22;
        boolean hovered = contains(x, y, w, h, mouseX, mouseY);
        float a = anim("back").to(hovered ? 1f : 0f, Theme.EASE_FAST);
        if (a > 0.01f) {
            Draw.roundedRect(g, x, y, w, h, Theme.RADIUS, Draw.alpha(Theme.accent(), 0.16f * a));
        }
        int color = Draw.lerp(Theme.muted(), Theme.text(), a);
        MenuIcons.arrow(g, x + 9, y + 5, MenuIcons.Arrow.LEFT, color);
        Draw.text(g, font, "Back", x + 26, y + 7, color);
    }

    private void drawRows(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int top = contentTop(), bottom = contentBottom();
        if (!embedded) Draw.roundedRect(g, contentX(), top, contentW(), bottom - top, Theme.RADIUS_LG,
                    Theme.bg(), false, false, false, true);

        if (rows.isEmpty()) {
            Draw.textCentered(g, font, "This module has nothing to configure.",
                    contentX() + contentW() / 2, top + 60, Theme.dim());
            return;
        }

        // Clip the content, not whole rows: adding sections must not make controls
        // disappear before their visible part has scrolled out of the viewport.
        g.enableScissor(contentX(), top, contentX() + contentW(), bottom);
        for (Row r : rows) {
            if (r.y + r.h <= top || r.y >= bottom) continue;
            // A stratum per row, as in the module list: rows do not overlap.
            if (g != null) g.nextStratum();

            if (r.setting instanceof Setting.Section sec) {
                int ty = r.y + (r.h - 9) / 2;
                int color = r.matching ? Theme.accent() : Theme.muted();
                // Cross-fades like the module arrow in the browser, which this sits inside;
                // it was the one arrow in the panel that swapped in a frame.
                float open = anim(sec, 1).to(r.expanded ? 1f : 0f, Theme.EASE_FAST);
                MenuIcons.arrow(g, r.x, ty - 2, MenuIcons.Arrow.RIGHT, color, 1 - open);
                MenuIcons.arrow(g, r.x, ty - 2, MenuIcons.Arrow.DOWN, color, open);
                // No child count: an open section shows it, and on a closed one a "1" only asked for a click.
                Draw.text(g, font, Draw.fit(font, sec.label(), r.w - 16), r.x + 16, ty, color);
                Draw.rect(g, r.x, r.y + r.h - 1, r.w, 1, Theme.hair());
                continue;
            }
            if (r.setting instanceof Setting.Note n) {
                // A heading and its paragraph. No hover, nothing to click.
                Draw.text(g, font, n.label(), r.x, r.y + 8, Theme.text());
                int ly = r.y + 20;
                for (String line : noteLines(n, r.w)) {
                    Draw.text(g, font, line, r.x, ly, Theme.dim());
                    ly += 11;
                }
                continue;
            }

            if (r.setting instanceof Setting.Binds b) {
                keys.draw(g, font, b, r.x, r.y, r.w, binding, settingsQuery, top, bottom, mouseX, mouseY);
                continue;
            }

            if (FeatureCatalog.head(r.setting) && r != rows.getFirst())
                Draw.rect(g, r.x - 8, r.y - HEAD_GAP / 2 - 3, r.w + 16, 1, Theme.line());
            boolean hovered = contains(r.x, r.y, r.w, r.h, mouseX, mouseY);
            float h = anim(r.setting, 0).to(hovered ? 1f : 0f, Theme.EASE_FAST);
            // Embedded, this sits 3 to 8 units inside a module body rounded at 5, so its own
            // corners must be tighter than that or the inner shape is rounder than the one
            // holding it and looks pinched. Standalone it sits on the open page and keeps 10.
            Draw.roundedRect(g, r.x - 8, r.y, r.w + 16, r.h, embedded ? 3 : Theme.RADIUS,
                    Draw.lerp(embedded ? Theme.surface() : Theme.bg(), embedded ? Theme.raised() : Theme.surface(), h));

            if (r.setting instanceof Setting.Command c) {
                drawCommand(g, font, r, c, mouseX, mouseY);
                continue;
            }

            int textWidth = Math.max(20, r.w - controlWidth(r) - 10);
            Draw.text(g, font, Draw.fit(font, r.setting.label(), textWidth), r.x, r.y + (embedded ? 5 : 8),
                    r.matching ? Theme.accent() : Theme.text());
            if (!r.setting.description().isBlank()) {
                Draw.text(g, font, Draw.fit(font, r.setting.description(), textWidth),
                        r.x, r.y + (embedded ? 17 : 20), embedded ? Theme.muted() : Theme.dim());
            }

            if (r.setting instanceof Setting.Toggle t) {
                float on = anim(t, 1).to(t.get().getAsBoolean() ? 1f : 0f, Theme.EASE_FAST);
                drawToggle(g, r.x + r.w - 22, r.y + r.h / 2 - 5, on);
            } else if (r.setting instanceof Setting.Slider s) {
                drawSlider(g, font, r, s, mouseX, mouseY);
            } else if (r.setting instanceof Setting.Choice c) {
                String v = c.get().get();
                int w = valueWidth(r, v, 20);
                int cx = r.x + r.w - w;
                float a = anim(c, 1)
                        .to(contains(cx, r.y + r.h / 2 - 10, w, 20, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
                Draw.roundedRect(g, cx, r.y + r.h / 2 - 10, w, 20, Theme.RADIUS - 2,
                        Draw.lerp(Theme.raised(), Theme.hover(), a));
                Draw.textCentered(g, font, Draw.fit(font, v, w - 12), cx + w / 2, r.y + r.h / 2 - 4,
                        Draw.lerp(Theme.muted(), Theme.text(), a));
            } else if (r.setting instanceof Setting.Text t) {
                String value = t.get().get().isBlank() ? "Edit" : t.get().get();
                int w = valueWidth(r, value, 20), x = r.x + r.w - w;
                Draw.roundedRect(g, x, r.y + r.h / 2 - 10, w, 20, Theme.RADIUS - 2, Theme.raised());
                Draw.textCentered(g, font, Draw.fit(font, value, w - 12), x + w / 2,
                        r.y + r.h / 2 - 4, Theme.text());
            } else if (r.setting instanceof Setting.Color c) {
                drawSwatch(g, font, r, c, mouseX, mouseY);
            } else if (r.setting instanceof Setting.Action act) {
                // Same shape as a Choice so the right-hand column stays one column, but
                // accent-lettered at rest: a Choice shows a value you can change, this
                // shows a verb you can press, and only the colour says which.
                String v = act.button();
                int w = valueWidth(r, v, 20);
                int cx = r.x + r.w - w;
                float a = anim(act, 1)
                        .to(contains(cx, r.y + r.h / 2 - 10, w, 20, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
                Draw.roundedRect(g, cx, r.y + r.h / 2 - 10, w, 20, Theme.RADIUS - 2,
                        Draw.lerp(Draw.alpha(Theme.accent(), 0.18f), Theme.accent(), a));
                Draw.textCentered(g, font, Draw.fit(font, v, w - 12), cx + w / 2, r.y + r.h / 2 - 4,
                        Draw.lerp(Theme.accent(), Theme.bg(), a));
            } else if (r.setting instanceof Setting.KeyAction act) {
                drawKeyAction(g, font, r, act, mouseX, mouseY);
            }
        }

        g.disableScissor();
        if (!embedded) Draw.roundedRect(g, contentX(), bottom, contentW(), panelY() + panelH() - bottom,
                    Theme.RADIUS_LG, Theme.bg(), false, false, false, true);
    }

    private int valueWidth(Row row, String text, int padding) {
        return Math.min(font.width(text) + padding, Math.max(42, row.w / 2));
    }

    private int actionWidth(Row row, Setting.KeyAction action) {
        return Math.min(font.width(action.button()) + 20, Math.max(38, row.w / 2 - CHIP_W - 8));
    }

    private int controlWidth(Row row) {
        return switch (row.setting) {
            case Setting.Toggle ignored -> 30;
            case Setting.Slider ignored -> inline(row.w) ? INLINE_TRACK + INLINE_VALUE : 0;
            case Setting.Choice choice -> valueWidth(row, choice.get().get(), 20);
            case Setting.Color color -> valueWidth(row, Setting.Color.hex(color.get().getAsInt()), 34);
            case Setting.Action action -> valueWidth(row, action.button(), 20);
            case Setting.Text text -> valueWidth(row, text.get().get().isBlank() ? "Edit" : text.get().get(), 20);
            case Setting.KeyAction action -> actionWidth(row, action) + CHIP_W + 8;
            default -> 0;
        };
    }

    /**
     * The module's own on/off switch, in the sidebar.
     *
     * A settings page for something that is switched off elsewhere is a page you have
     * to leave to act on. It also gives an otherwise empty sidebar something worth
     * having, which is the honest reason it went here first.
     */
    private void drawModuleState(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int x = panelX() + 16, y = panelY() + Theme.HEADER_H + 62, w = Theme.SIDEBAR_W - 32;
        Draw.rect(g, panelX(), y - 14, Theme.SIDEBAR_W, 1, Theme.hair());
        Draw.text(g, font, module.group() ? "GROUP" : "MODULE", x, y - 6, Theme.dim());

        if (module.group()) {
            Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS, Theme.bg());
            Draw.text(g, font, "Set each option below", x, y + 17, Theme.muted());
            return;
        }

        boolean on = module.isEnabled();
        if (!module.implemented()) {
            Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS, Theme.bg());
            Draw.text(g, font, "Not implemented", x, y + 17, Theme.dim());
            return;
        }
        boolean hovered = contains(x, y + 10, w, 22, mouseX, mouseY);
        float a = anim("state").to(hovered ? 1f : 0f, Theme.EASE_FAST);
        float t = anim("state:on").to(on ? 1f : 0f, Theme.EASE_FAST);

        Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS,
                Draw.lerp(Theme.bg(), Theme.raised(), a));
        Draw.text(g, font, on ? "Enabled" : "Disabled", x, y + 17,
                on ? Theme.pos() : Theme.muted());
        drawToggle(g, x + w - 20, y + 16, t);

        // The module's own key, under its switch. This is the one that matters for a
        // module you turn on and off mid-fight, and it is the only chip on a page whose
        // settings are all sliders.
        Draw.text(g, font, "KEY", x, y + 44, Theme.dim());
        drawChip(g, font, Keybinds.moduleId(module), x + w - CHIP_W, y + 40, mouseX, mouseY);
    }

    /**
     * Track, filled portion, knob.
     *
     * The knob grows under the cursor and while dragging rather than changing colour,
     * because the fill already carries the accent and a second accent-coloured thing
     * moving next to it reads as two controls instead of one.
     */
    private void drawSlider(GuiGraphicsExtractor g, Font font, Row r, Setting.Slider s,
                            int mouseX, int mouseY) {
        int tx = trackX(r), tw = trackW(r), ty = trackY(r);
        double f = s.fraction();
        int fill = (int) Math.round(tw * f);

        boolean over = contains(tx - 4, ty - 8, tw + 8, 16, mouseX, mouseY);
        float a = anim(s, 1).to(over || dragging == s ? 1f : 0f, Theme.EASE_FAST);

        Draw.roundedRect(g, tx, ty, tw, TRACK_H, TRACK_H / 2, Theme.line());
        if (fill > 0) {
            Draw.roundedRect(g, tx, ty, Math.max(TRACK_H, fill), TRACK_H, TRACK_H / 2, Theme.accent());
        }

        int size = KNOB + Math.round(3 * a);
        int kx = tx + fill - size / 2;
        int ky = ty + TRACK_H / 2 - size / 2;
        Draw.roundedRect(g, kx, ky, size, size, size / 2, Theme.bg());
        Draw.roundedRect(g, kx + 1, ky + 1, size - 2, size - 2, (size - 2) / 2, Theme.accent());

        Draw.textRight(g, font, s.display(), r.x + r.w, ty - 3,
                Draw.lerp(Theme.muted(), Theme.text(), a));
    }

    /** The module's key chip. Modules only - a key per setting was clutter, and said so. */
    private static final int CHIP_W = Keybinds.CHIP_W;
    private static final int CHIP_H = Keybinds.CHIP_H;

    private void drawChip(GuiGraphicsExtractor g, Font font, String id, int x, int y,
                          int mouseX, int mouseY) {
        boolean listening = id.equals(binding);
        boolean hovered = contains(x, y, CHIP_W, CHIP_H, mouseX, mouseY);
        // By equality, not identity: an id is not promised to be the same String object
        // each frame, and an identity map would grow by one entry a frame if it is not.
        float a = anim(id).to(hovered || listening ? 1f : 0f, Theme.EASE_FAST);
        Keybinds.chip(g, font, id, x, y, a, listening);
    }

    private final Draw.Caret caret = new Draw.Caret();

    // A command row: [ /command field ..................... ] [ key ] [ x ]
    private static final int REMOVE_W = 18;

    private static int cmdFieldW(Row r) {
        return r.w - CHIP_W - REMOVE_W - 16;
    }

    private void drawCommand(GuiGraphicsExtractor g, Font font, Row r, Setting.Command c, int mouseX, int mouseY) {
        int fy = r.y + r.h / 2 - 10, fw = cmdFieldW(r);
        boolean focus = editing == c;
        boolean over = contains(r.x, fy, fw, 20, mouseX, mouseY);
        float a = anim(c, 1).to(focus || over ? 1f : 0f, Theme.EASE_FAST);
        Draw.roundedRect(g, r.x, fy, fw, 20, Theme.RADIUS - 2, Draw.lerp(Theme.raised(), Theme.hover(), a));
        if (focus) Draw.roundedOutline(g, r.x, fy, fw, 20, Theme.RADIUS - 2, Theme.accent(), Theme.raised());
        String text = c.command();
        boolean empty = text.isEmpty();
        int cursor = focus ? commandInput.getCursorPos() : text.length();
        int start = 0;
        while (start < cursor && font.width(text.substring(start, cursor)) > fw - 15)
            start = text.offsetByCodePoints(start, 1);
        String shown = font.plainSubstrByWidth(empty && !focus ? "type a command, /warp end"
                : text.substring(start), fw - 14);
        if (focus && commandInput.isSelecting()) {
            int from = Math.clamp(Math.min(cursor, commandInput.getSelectionPos()) - start, 0, shown.length());
            int to = Math.clamp(Math.max(cursor, commandInput.getSelectionPos()) - start, 0, shown.length());
            int left = r.x + 7 + font.width(shown.substring(0, from));
            int right = r.x + 7 + font.width(shown.substring(0, to));
            g.fill(left, fy + 4, right, fy + 15, Draw.alpha(Theme.accent(), .35f));
        }
        Draw.text(g, font, shown, r.x + 7, fy + 6, empty && !focus ? Theme.dim() : Theme.text());
        if (focus && caret.on(text, cursor)) {
            int caret = r.x + 7 + font.width(text.substring(start, cursor));
            g.fill(caret, fy + 4, caret + 1, fy + 15, Theme.text());
        }

        drawChip(g, font, c.id(), r.x + fw + 8, r.y + r.h / 2 - CHIP_H / 2, mouseX, mouseY);

        int xx = r.x + r.w - REMOVE_W;
        boolean overX = contains(xx, fy, REMOVE_W, 20, mouseX, mouseY);
        float ax = anim(c, 2).to(overX ? 1f : 0f, Theme.EASE_FAST);
        Draw.textCentered(g, font, "x", xx + REMOVE_W / 2, fy + 6, Draw.lerp(Theme.dim(), Theme.neg(), ax));
    }

    // A keyed action row: label/description on the left, [ run ] [ key ] on the right.
    private void drawKeyAction(GuiGraphicsExtractor g, Font font, Row r, Setting.KeyAction a, int mouseX, int mouseY) {
        int bw = actionWidth(r, a);
        int by = r.y + r.h / 2 - 10;
        int bx = r.x + r.w - CHIP_W - 8 - bw;
        float on = anim(a, 1)
                .to(contains(bx, by, bw, 20, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
        Draw.roundedRect(g, bx, by, bw, 20, Theme.RADIUS - 2,
                Draw.lerp(Draw.alpha(Theme.accent(), 0.18f), Theme.accent(), on));
        Draw.textCentered(g, font, Draw.fit(font, a.button(), bw - 12), bx + bw / 2, by + 6,
                Draw.lerp(Theme.accent(), Theme.bg(), on));

        drawChip(g, font, a.id(), r.x + r.w - CHIP_W, r.y + r.h / 2 - CHIP_H / 2, mouseX, mouseY);
    }

    // The accent, like the switches on the rows above: a switch is a choice, and green
    // here said "healthy" while the same control on a row said nothing of the sort.
    private void drawToggle(GuiGraphicsExtractor g, int x, int y, float t) {
        Draw.toggle(g, x, y, t);
    }

    // ── input ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // A chip waiting for a key takes a mouse button too - anything but left and
        // right, which are clicking and clearing. Side buttons are the usual ask.
        if (binding != null && event.button() >= 2) {
            Keybinds.set(binding, Keybinds.mouse(event.button()));
            binding = null;
            return true;
        }
        int mx = (int) event.x(), my = (int) event.y();
        layout();
        editing = null;                           // a click anywhere ends typing; the row re-focuses itself if hit

        // The picker is on top, so it sees the click first; one outside it closes it,
        // and the swatch that opened it is remembered so the same click does not reopen.
        Setting.Color wasPicking = picker.setting();
        if (picker.open() && placePicker()
                && (!embedded || inPopupViewport(mx, my))
                && picker.click(mx, my)) return true;
        picker.close();

        if (!embedded && themeRow.click(mx, my)) return true;

        int bx = panelX() + 10, by = panelY() + Theme.HEADER_H + 22;
        if (!embedded && contains(bx, by, Theme.SIDEBAR_W - 20, 22, mx, my)) {
            back();
            return true;
        }

        int sx = panelX() + 16, sy = panelY() + Theme.HEADER_H + 72;
        if (!embedded && module.togglable()) {
            int cw = Theme.SIDEBAR_W - 32;
            if (contains(sx + cw - CHIP_W, sy + 30, CHIP_W, CHIP_H, mx, my)) {
                return listen(Keybinds.moduleId(module), event);
            }
            if (contains(sx - 6, sy, Theme.SIDEBAR_W - 20, 22, mx, my)) {
                module.toggle();
                return true;
            }
        }

        if (!contains(contentX(), contentTop(), contentW(), contentBottom() - contentTop(), mx, my)) {
            return embedded ? false : super.mouseClicked(event, doubleClick);
        }
        for (Row r : rows) {
            if (r.y + r.h <= contentTop() || r.y >= contentBottom()) continue;
            if (!contains(r.x - 8, r.y, r.w + 16, r.h, mx, my)) continue;
            if (r.setting instanceof Setting.Note) return true;
            if (r.setting instanceof Setting.Binds b) {
                String key = keys.click(b, r.x, r.y, r.w, settingsQuery, mx, my);
                return key == null || listen(key, event);
            }
            if (r.setting instanceof Setting.Section) {
                if (!collapsed.add(r.index)) collapsed.remove(r.index);
                sectionViews.put(module.id(), Set.copyOf(collapsed));
                cancelInteractions();
                return true;
            }
            if (r.setting instanceof Setting.Command c) {
                int fy = r.y + r.h / 2 - 10, fw = cmdFieldW(r);
                if (contains(r.x, fy, fw, 20, mx, my)) {
                    focusCommand(c);
                } else if (contains(r.x + fw + 8, r.y + r.h / 2 - CHIP_H / 2, CHIP_W, CHIP_H, mx, my)) {
                    editing = null;
                    return listen(c.id(), event);
                } else if (contains(r.x + r.w - REMOVE_W, fy, REMOVE_W, 20, mx, my)) {
                    if (editing == c) editing = null;
                    c.remove().run();
                }
                return true;
            }

            if (r.setting instanceof Setting.Toggle t) {
                t.set().accept(!t.get().getAsBoolean());
                return true;
            }
            if (r.setting instanceof Setting.Slider s) {
                // On the track only when it sits beside the label: a click on the words
                // must not throw the value to the far left.
                if (inline(r.w) && mx < trackX(r) - 6) return true;
                dragging = s;
                applyDrag(r, s, mx);
                return true;
            }
            if (r.setting instanceof Setting.Choice c) {
                c.next(event.button() == 1 ? -1 : 1);
                return true;
            }
            if (r.setting instanceof Setting.Text t) {
                minecraft.setScreen(new TextSettingScreen(minecraft.screen, t));
                return true;
            }
            if (r.setting instanceof Setting.Color c) {
                if (wasPicking != c) picker.open(c);
                return true;
            }
            if (r.setting instanceof Setting.KeyAction a) {
                int bw = actionWidth(r, a);
                int by2 = r.y + r.h / 2 - 10;
                int bx2 = r.x + r.w - CHIP_W - 8 - bw;
                if (contains(r.x + r.w - CHIP_W, r.y + r.h / 2 - CHIP_H / 2, CHIP_W, CHIP_H, mx, my)) {
                    return listen(a.id(), event);
                }
                if (contains(bx2, by2, bw, 20, mx, my)) a.run().run();
                return true;
            }
            if (r.setting instanceof Setting.Action a) {
                List<Setting> before = List.copyOf(module.settings());
                a.run().run();
                for (Setting setting : module.settings())
                    if (setting instanceof Setting.Command command && !before.contains(setting)) focusCommand(command);
                return true;
            }
        }
        return embedded ? false : super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (picker.drag((int) event.x(), (int) event.y())) return true;
        if (dragging != null) {
            layout();
            for (Row r : rows) {
                if (r.setting == dragging) {
                    applyDrag(r, dragging, (int) event.x());
                    return true;
                }
            }
        }
        return embedded ? false : super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean wasDragging = dragging != null || picker.open();
        dragging = null;
        picker.release();
        return embedded ? wasDragging : super.mouseReleased(event);
    }

    private void applyDrag(Row r, Setting.Slider s, int mx) {
        int tx = trackX(r), tw = trackW(r);
        double f = tw <= 0 ? 0 : (mx - tx) / (double) tw;
        f = Math.max(0, Math.min(1, f));
        s.set().accept(s.clamp(s.min() + f * (s.max() - s.min())));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (embedded) return false;
        scroll = Math.max(0, Math.min(scroll + (int) (-scrollY * 26), maxScroll()));
        return true;
    }

    /**
     * Start waiting for a key for {@code id} - or, on a right-click, unbind it.
     *
     * Unbinding is on the right button rather than a second chip because there is no
     * room for one, and because a chip you have to click twice to clear (once to arm,
     * once with a key that means "none") is a worse guess than the one every launcher
     * already uses.
     */
    private boolean listen(String id, MouseButtonEvent event) {
        if (event.button() == 1) {
            Keybinds.clear(id);
            binding = null;
        } else {
            binding = id.equals(binding) ? null : id;
        }
        return true;
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        if (suppressCharacter) { suppressCharacter = false; return true; }
        if (binding != null) return true;
        if (picker.typing()) {
            for (char ch : event.codepointAsString().toCharArray()) picker.charTyped(ch);
            return true;
        }
        if (editing != null) {
            commandInput.charTyped(event);
            return true;
        }
        return embedded ? false : super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (picker.keyPressed(event.key())) return true;
        if (event.key() == 256 && picker.open()) { picker.close(); return true; }
        if (editing != null) {
            if (event.key() == 257 || event.key() == 256 || event.key() == 335) {   // enter, escape, numpad enter
                editing = null;
            } else commandInput.keyPressed(event);
            return true;
        }
        if (binding != null) {
            // Escape clears the binding, so a chip armed by accident has a way out and a
            // key set by accident has a way off; anything else, including a modifier on
            // its own, binds.
            if (event.key() == 256) Keybinds.clear(binding);
            else Keybinds.set(binding, event.key());
            binding = null;
            suppressCharacter = true;
            return true;
        }
        if (embedded) return false;
        if (event.key() == 256) {                 // escape goes back, not out
            back();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean contains(int x, int y, int w, int h, int px, int py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
