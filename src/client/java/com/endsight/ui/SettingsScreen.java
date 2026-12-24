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

    // Labels can repeat, and filtering changes row numbers. Keep one thumb per setting.
    private final Map<Setting.Toggle, Anim> switches = new java.util.IdentityHashMap<>();
    private final Anim moduleSwitch = new Anim();
    private boolean keyboard;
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
    /** Buttons and value chips: 18 tall, softly rounded, like the browser's own. */
    private static final int CONTROL_H = 18, CONTROL_R = 3;
    /** Everything in a dropdown but its value: the edges, the arrow and the gap before it. */
    private static final int CHOICE_PAD = 26;
    /**
     * A slider in the right-hand column with every other control, once a row has the width.
     * Under its label it took a taller row and made the column of switches stutter.
     */
    private static final int INLINE_SLIDER_ROW = 360, INLINE_TRACK = 108, INLINE_VALUE = 40;

    /** In the browser always: a slider is one line like every other setting, however narrow the page. */
    private boolean inline(int rowWidth) {
        return embedded || rowWidth >= INLINE_SLIDER_ROW;
    }

    /** What the page's buttons are, once the browser has taken them out of the rows. */
    private List<Setting.Action> strip = List.of();

    void strip(List<Setting.Action> actions) { strip = actions; }

    /** Which of those buttons the keyboard is on, or -1. */
    int stripFocus() { return rowFocused() && focusRow >= rows.size() ? focusRow - rows.size() : -1; }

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
        // The browser splits long pages into tabs. Folding sections inside a tab as well hid
        // four of Voidgloom's six fight settings behind headings, so there a section is only
        // a caption and everything is out.
        Set<Integer> previousSections = embedded ? null : sectionViews.get(module.id());
        if (previousSections != null) collapsed.addAll(previousSections);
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
        if (!query.equals(settingsQuery)) keyboard = true;
        settingsQuery = query;
        layout();
        return contentHeight;
    }

    void embeddedBounds(int x, int y, int width, int top, int bottom, String query) {
        embeddedX = x; embeddedY = y; embeddedW = width;
        if (!query.equals(settingsQuery)) keyboard = true;
        clipTop = top; clipBottom = bottom; settingsQuery = query;
        layout();
    }

    void embeddedPopupBounds(int left, int top, int right, int bottom) {
        overlayLeft = left; overlayTop = top; overlayRight = right; overlayBottom = bottom;
    }

    void renderEmbedded(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        cut = null;
        drawRows(g, font, mouseX, mouseY);
    }

    void renderEmbeddedOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (!picker.open() || !placePicker()) return;
        g.enableScissor(popupLeft(), popupTop(), popupRight(), popupBottom());
        try { picker.draw(g, font, mouseX, mouseY); }
        finally { g.disableScissor(); }
    }

    /** The description under the pointer, when this width could not show all of it. */
    String cut;
    int cutY;
    /** The key the browser already shows beside the feature's switch, so no row repeats it. */
    String headerKey;
    private int focusRow = -1;
    boolean leaveRows() {
        boolean had = focusRow >= 0;
        focusRow = -1;
        return had;
    }
    boolean rowFocused() { return focusRow >= 0 && focusRow < rows.size() + strip.size(); }
    private boolean stops(int index) {
        return index >= rows.size() || !(rows.get(index).setting instanceof Setting.Note)
                && !(embedded && rows.get(index).setting instanceof Setting.Section);
    }
    int revealRow() {
        if (!rowFocused() || focusRow >= rows.size()) return 0;
        Row r=rows.get(focusRow);
        return r.y < clipTop ? r.y-clipTop : Math.max(0,r.y+r.h-clipBottom);
    }
    boolean navigate(int key, boolean shift) {
        int count = rows.size() + strip.size();
        if (count == 0) return false;
        keyboard=true;
        if (key==258 || key==264 || key==265) {
            int dir=key==265 || key==258 && shift ? -1 : 1;
            focusRow=focusRow<0 ? dir>0?0:count-1 : Math.floorMod(focusRow+dir,count);
            for (int i=0; i<count && !stops(focusRow); i++) focusRow=Math.floorMod(focusRow+dir,count);
            return true;
        }
        if (!rowFocused()) return false;
        if (focusRow >= rows.size()) {
            if (key!=257 && key!=335) return false;
            press(strip.get(focusRow-rows.size()));
            return true;
        }
        Row row=rows.get(focusRow);
        Setting s=row.setting;
        if (key==262 || key==263) {
            int dir=key==262?1:-1;
            if (s instanceof Setting.Slider v) v.set().accept(v.clamp(v.get().getAsDouble()+dir*v.step()));
            else if (s instanceof Setting.Choice v) v.next(dir);
            else if (s instanceof Setting.Toggle v) v.set().accept(dir==1);
            return true;
        }
        if (key!=257 && key!=335) return false;
        switch (s) {
            case Setting.Toggle t -> t.set().accept(!t.get().getAsBoolean());
            case Setting.Section section -> {
                if (!collapsed.add(row.index)) collapsed.remove(row.index);
                sectionViews.put(module.id(),Set.copyOf(collapsed));
            }
            case Setting.Choice v -> pick(row, v);
            case Setting.Text t -> minecraft.setScreen(new TextSettingScreen(minecraft.screen,t));
            case Setting.Color v -> picker.open(v);
            case Setting.Command v -> focusCommand(v);
            case Setting.KeyAction v -> binding=v.id();
            case Setting.Action v -> press(v);
            default -> { }
        }
        return true;
    }

    private void pick(Row r, Setting.Choice c) {
        int w = valueWidth(r, c.get().get(), CHOICE_PAD);
        ControlSheet.pick(c, r.x + r.w - w, controlY(r), w, CONTROL_H);
    }

    /** Run a button. "New bind" adds a row, and that row is what you meant to type into next. */
    void press(Setting.Action action) {
        List<Setting> before = List.copyOf(module.settings());
        ControlSheet.run(module, action);
        for (Setting added : module.settings())
            if (added instanceof Setting.Command command && !before.contains(added)) focusCommand(command);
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
    private int sideWidth() { return Math.min(Theme.SIDEBAR_W, Math.max(100, panelW()/3)); }
    private boolean paletteFits() { return panelH() >= 300 && sideWidth() >= 160; }
    private int panelW() { return Theme.panelW(width); }
    private int panelH() { return Theme.panelH(height); }
    private int contentX() { return embedded ? embeddedX : panelX() + sideWidth(); }
    private int contentW() { return embedded ? embeddedW : panelW() - sideWidth(); }
    private int contentTop() { return embedded ? clipTop : panelY() + Theme.HEADER_H; }
    private int contentBottom() { return embedded ? clipBottom : panelY() + panelH() - Theme.PAD; }

    private void layout() {
        rows.clear();
        int x = contentX() + (embedded ? 12 : Theme.PAD);
        int w = Math.max(40, contentW() - (embedded ? 24 : Theme.PAD * 2));
        int start = embedded ? embeddedY : contentTop() + Theme.PAD - Math.round(shownScroll);
        int y = start;

        List<SettingsOutline.Entry> entries = outline();
        boolean browsing = embedded && settingsQuery.isBlank(), captions = !browsing || captions(entries);
        for (int i = 0; i < entries.size(); i++) {
            SettingsOutline.Entry entry = entries.get(i);
            Setting s = entry.setting();
            // A search still finds them here; otherwise the browser has them along the bottom.
            if (browsing && s instanceof Setting.Action) continue;
            // The feature's own key is on the chip beside its switch.
            if (browsing && s instanceof Setting.KeyAction k && k.id().equals(headerKey)) continue;
            if (browsing && s instanceof Setting.Section && (!captions || bare(entries, i))) continue;
            int h = s instanceof Setting.Section ? (embedded ? 20 : SECTION_ROW_H)
                    : s instanceof Setting.Note n ? noteH(n, w)
                    : s instanceof Setting.Binds b ? keys.height(b, w, settingsQuery)
                    : embedded ? 32 : ROW_H;
            if (FeatureCatalog.head(s) && y != start) y += HEAD_GAP;
            rows.add(new Row(s, entry.index(), entry.expanded(), entry.matching(), entry.children(), x, y, w, h));
            y += h + (embedded ? 2 : 4);
        }
        contentHeight = y - start + (embedded ? 4 : Theme.PAD);
    }

    /** A page that fits in one look needs no headings; they cost it a row each and say nothing new. */
    private static boolean captions(List<SettingsOutline.Entry> entries) {
        int sections = 0, settings = 0;
        for (SettingsOutline.Entry entry : entries) {
            if (entry.setting() instanceof Setting.Section) sections++;
            else if (!(entry.setting() instanceof Setting.Action)) settings++;
        }
        return sections > 1 && settings > 7;
    }

    /** A heading whose only settings are buttons has nothing left under it. */
    private boolean bare(List<SettingsOutline.Entry> entries, int section) {
        for (int i = section + 1; i < entries.size() && !(entries.get(i).setting() instanceof Setting.Section); i++)
            if (!(entries.get(i).setting() instanceof Setting.Action
                    || entries.get(i).setting() instanceof Setting.KeyAction k && k.id().equals(headerKey))) return false;
        return true;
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

    private void snapScroll(int target) {
        scroll = Math.clamp(target, 0, maxScroll());
        scrollAnim.set(scroll);
        shownScroll = scroll;
    }

    /** Where a slider's track runs. Shared by drawing and dragging so they cannot disagree. */
    private int trackX(Row r) {
        return inline(r.w) ? r.x + r.w - INLINE_VALUE - trackW(r) : r.x;
    }

    private int trackW(Row r) {
        return inline(r.w) ? Math.min(INLINE_TRACK, r.w / 3) : Math.max(1, r.w - 60);
    }

    private int trackY(Row r) {
        return inline(r.w) ? r.y + r.h / 2 - TRACK_H / 2 : r.y + r.h - 16;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        shownScroll = scrollAnim.glide(scroll, Theme.MENU_SCROLL_MS);
        layout();
        // Collapsing the last section can remove the displayed portion of the page.
        // Re-layout only when that happens, so input sees the same rows as rendering.
        if (scroll > maxScroll() || shownScroll > maxScroll()) {
            snapScroll(scroll);
            layout();
        }

        Font font = this.font;
        g.fill(0, 0, width, height, Theme.scrim());

        int px = panelX(), py = panelY();
        Draw.roundedOutline(g, px - 1, py - 1, panelW() + 2, panelH() + 2,
                Theme.RADIUS_LG + 1, Theme.line(), Theme.bg());

        // sidebar, matching the browser so the panel does not change shape
        Draw.roundedRect(g, px, py, sideWidth(), panelH(), Theme.RADIUS_LG,
                Theme.surface(), true, false, true, false);
        Draw.rect(g, px + sideWidth() - 1, py + Theme.RADIUS_LG, 1,
                panelH() - Theme.RADIUS_LG * 2, Theme.line());
        int by = py + Theme.HEADER_H / 2 - 4;
        Starlight.eye(g, px+20, by+4, mouseX, mouseY);
        Draw.text(g, font, Draw.fit(font,"§l"+brand,sideWidth()-44), px + 37, by, Theme.text());
        Draw.rect(g, px, py + Theme.HEADER_H - 1, sideWidth(), 1, Theme.line());

        drawBack(g, font, mouseX, mouseY);
        drawModuleState(g, font, mouseX, mouseY);
        if (paletteFits()) {
            themeRow.layout(px, py, panelH());
            themeRow.draw(g, font, px, mouseX, mouseY);
        }
        drawRows(g, font, mouseX, mouseY);

        // header last, so a scrolled row slides under it
        Draw.roundedRect(g, contentX(), py, contentW(), Theme.HEADER_H, Theme.RADIUS_LG,
                Theme.bg(), false, true, false, false);
        Draw.rect(g, contentX(), py + Theme.HEADER_H - 1, contentW(), 1, Theme.line());
        int tx = contentX() + Theme.PAD;
        int room = contentW() - 2 * Theme.PAD;
        Draw.text(g, font, Draw.fit(font,module.title(),room), tx, py + 16, Theme.text());
        String caption = module.category().equals(module.title()) ? module.description() : module.category();
        Draw.text(g,font,Draw.fit(font,caption,room),tx,py+31,Theme.muted());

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
        int cx = r.x + r.w - w, cy = controlY(r);
        boolean open = picker.setting() == c;
        control(g, cx, cy, w, open || contains(cx, cy, w, CONTROL_H, mouseX, mouseY));
        Draw.roundedRect(g, cx + 6, cy + 4, 10, 10, 2, Setting.Color.live(v));
        Draw.text(g, font, Draw.fit(font, text, Math.max(10, w - 28)), cx + 22, cy + 5, Theme.text());
    }

    private static int controlY(Row r) { return r.y + (r.h - CONTROL_H) / 2; }

    /**
     * The one chip every value and every button sits on. Buttons were accent pills while values
     * were grey ones, so Open, Move, Edit and Reset were the loudest things on every page and
     * a harmless one looked exactly like the one that clears your session.
     */
    private static void control(GuiGraphicsExtractor g, int x, int y, int w, boolean hot) {
        Draw.roundedRect(g, x, y, w, CONTROL_H, CONTROL_R, hot ? Theme.hover() : Theme.control());
    }

    private void drawBack(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int x = panelX() + 10, y = panelY() + Theme.HEADER_H + 22, w = sideWidth() - 20, h = 22;
        boolean hovered = contains(x, y, w, h, mouseX, mouseY);
        float a = hovered ? 1f : 0f;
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
            if (embedded) return;   // a page of buttons only; the browser is drawing them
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

            boolean focused = focusRow >= 0 && focusRow < rows.size() && r == rows.get(focusRow);
            if (focused && !embedded) Draw.rect(g,r.x-11,r.y+1,2,r.h-2,Theme.accent());
            if (embedded && r.setting instanceof Setting.Section caption) {
                Draw.text(g, font, Draw.fit(font, caption.label(), r.w), r.x, r.y + 8, quiet());
                continue;
            }
            if (r.setting instanceof Setting.Section sec) {
                int ty = r.y + (r.h - 9) / 2;
                int color = r.matching ? Theme.accent() : Theme.muted();
                MenuIcons.arrow(g, r.x, ty - 2, r.expanded ? MenuIcons.Arrow.DOWN : MenuIcons.Arrow.RIGHT, color);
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
                    Draw.text(g, font, line, r.x, ly, quiet());
                    ly += 11;
                }
                continue;
            }

            if (r.setting instanceof Setting.Binds b) {
                keys.draw(g, font, b, r.x, r.y, r.w, binding, settingsQuery, top, bottom, mouseX, mouseY);
                continue;
            }

            if (FeatureCatalog.head(r.setting) && r != rows.getFirst())
                Draw.rect(g, r.x - (embedded ? 0 : 8), r.y - HEAD_GAP / 2 - (embedded ? 1 : 3), r.w + (embedded ? 0 : 16), 1, Theme.surface());
            boolean hovered = mouseY >= top && mouseY < bottom
                    && contains(r.x - 8, r.y, r.w + 16, r.h, mouseX, mouseY);
            float h = hovered ? 1f : 0f;
            if (embedded) {
                if (hovered || focused) Draw.roundedRect(g,r.x-8,r.y,r.w+16,r.h,3,Theme.surface());
                if (focused) Draw.rect(g,r.x-8,r.y+4,2,r.h-8,Theme.accent());
            } else Draw.roundedRect(g, r.x-8, r.y, r.w+16, r.h, Theme.RADIUS,
                    Draw.lerp(Theme.bg(),Theme.surface(),h));

            if (r.setting instanceof Setting.Command c) {
                drawCommand(g, font, r, c, mouseX, mouseY);
                continue;
            }

            int textWidth = Math.max(20, r.w - controlWidth(r) - 10);
            Draw.text(g, font, Draw.fit(font, r.setting.label(), textWidth), r.x, r.y + (embedded ? 6 : 8),
                    r.matching ? Draw.lerp(Theme.accent(),Theme.text(),.40f) : Theme.text());
            if (!r.setting.description().isBlank()) {
                if (embedded && hovered && font.width(r.setting.description()) > textWidth) { cut = r.setting.description(); cutY = r.y; }
                Draw.text(g, font, Draw.fit(font, r.setting.description(), textWidth),
                        r.x, r.y + (embedded ? 18 : 20), quiet());
            }

            if (r.setting instanceof Setting.Toggle t) {
                Anim thumb = switches.computeIfAbsent(t, key -> new Anim());
                thumb.switchValue(t.get().getAsBoolean(), keyboard);
                Draw.toggle(g, r.x + r.w - 20, r.y + r.h / 2 - 5, thumb);
            } else if (r.setting instanceof Setting.Slider s) {
                drawSlider(g, font, r, s, mouseX, mouseY);
            } else if (r.setting instanceof Setting.Choice c) {
                String v = c.get().get();
                int w = valueWidth(r, v, CHOICE_PAD);
                int cx = r.x + r.w - w;
                // Lit with the row, because the whole row opens it.
                control(g, cx, controlY(r), w, hovered);
                Draw.text(g, font, Draw.fit(font, v, w - CHOICE_PAD + 1), cx + 7, controlY(r) + 5, Theme.text());
                MenuIcons.arrow(g, cx + w - 14, controlY(r) + 3, MenuIcons.Arrow.DOWN, quiet());
            } else if (r.setting instanceof Setting.Text t) {
                String value = t.get().get().isBlank() ? "Edit" : t.get().get();
                int w = valueWidth(r, value, 20), x = r.x + r.w - w;
                control(g, x, controlY(r), w, hovered);
                Draw.textCentered(g, font, Draw.fit(font, value, w - 12), x + w / 2, controlY(r) + 5, Theme.text());
            } else if (r.setting instanceof Setting.Color c) {
                drawSwatch(g, font, r, c, mouseX, mouseY);
            } else if (r.setting instanceof Setting.Action act) {
                String v = act.button();
                int w = valueWidth(r, v, 20);
                int cx = r.x + r.w - w;
                control(g, cx, controlY(r), w, contains(cx, controlY(r), w, CONTROL_H, mouseX, mouseY));
                Draw.textCentered(g, font, Draw.fit(font, v, w - 12), cx + w / 2, controlY(r) + 5, Theme.text());
            } else if (r.setting instanceof Setting.KeyAction act) {
                drawKeyAction(g, font, r, act, mouseX, mouseY);
            }
        }

        g.disableScissor();
        if (!embedded) Draw.roundedRect(g, contentX(), bottom, contentW(), panelY() + panelH() - bottom,
                    Theme.RADIUS_LG, Theme.bg(), false, false, false, true);
    }

    private static int quiet() { return Draw.lerp(Theme.muted(), Theme.text(), .22f); }

    private int valueWidth(Row row, String text, int padding) {
        return Math.min(font.width(text) + padding, Math.max(42, row.w / 2));
    }

    private int actionWidth(Row row, Setting.KeyAction action) {
        // No verb, no button: the key is the whole row. Its switch is higher up the same page.
        if (action.button().isEmpty()) return 0;
        return Math.min(font.width(action.button()) + 20, Math.max(38, row.w / 2 - CHIP_W - 8));
    }

    private int controlWidth(Row row) {
        return switch (row.setting) {
            case Setting.Toggle ignored -> 30;
            case Setting.Slider ignored -> inline(row.w) ? trackW(row) + INLINE_VALUE : 0;
            case Setting.Choice choice -> valueWidth(row, choice.get().get(), CHOICE_PAD);
            case Setting.Color color -> valueWidth(row, Setting.Color.hex(color.get().getAsInt()), 34);
            case Setting.Action action -> valueWidth(row, action.button(), 20);
            case Setting.Text text -> valueWidth(row, text.get().get().isBlank() ? "Edit" : text.get().get(), 20);
            case Setting.KeyAction action -> actionWidth(row, action) + CHIP_W + (action.button().isEmpty() ? 0 : 8);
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
        int x = panelX() + 16, y = panelY() + Theme.HEADER_H + 62, w = sideWidth() - 32;
        Draw.rect(g, panelX(), y - 14, sideWidth(), 1, Theme.hair());
        Draw.text(g, font, module.group() ? "GROUP" : "MODULE", x, y - 6, Theme.dim());

        if (module.group()) {
            Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS, Theme.bg());
            Draw.text(g, font, Draw.fit(font, "Options", w), x, y + 17, Theme.muted());
            return;
        }

        boolean on = module.isEnabled();
        if (!module.implemented()) {
            Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS, Theme.bg());
            Draw.text(g, font, "Not implemented", x, y + 17, Theme.dim());
            return;
        }
        boolean hovered = contains(x - 6, y + 10, w + 12, 22, mouseX, mouseY);
        float a = hovered ? 1f : 0f;
        moduleSwitch.switchValue(on, keyboard);

        Draw.roundedRect(g, x - 6, y + 10, w + 12, 22, Theme.RADIUS,
                Draw.lerp(Theme.bg(), Theme.raised(), a));
        Draw.text(g, font, on ? "Enabled" : "Disabled", x, y + 17,
                on ? Theme.pos() : Theme.muted());
        Draw.toggle(g, x + w - 20, y + 16, moduleSwitch);

        // The module's own key, under its switch. This is the one that matters for a
        // module you turn on and off mid-fight, and it is the only chip on a page whose
        // settings are all sliders.
        Draw.text(g, font, "KEY", x, y + 44, Theme.dim());
        drawChip(g, font, Keybinds.moduleId(module), x + w - CHIP_W, y + 40, mouseX, mouseY);
    }

    /**
     * Track, filled portion, knob.
     *
     * The knob is the text colour, like a switch's: the fill already carries the accent, and an
     * accent knob on the end of it was hard to find. It grows under the cursor and while dragging.
     */
    private void drawSlider(GuiGraphicsExtractor g, Font font, Row r, Setting.Slider s,
                            int mouseX, int mouseY) {
        int tx = trackX(r), tw = trackW(r), ty = trackY(r);
        double f = s.fraction();
        int fill = (int) Math.round(tw * f);

        boolean over = contains(tx - 4, ty - 4, tw + 8, TRACK_H + 8, mouseX, mouseY);
        float a = over || dragging == s ? 1f : 0f;

        Draw.roundedRect(g, tx, ty, tw, TRACK_H, TRACK_H / 2, Theme.raised());
        if (fill > 0) {
            Draw.roundedRect(g, tx, ty, Math.max(TRACK_H, fill), TRACK_H, TRACK_H / 2, Theme.accent());
        }

        int size = a > 0 ? 10 : 8;
        // Kept on the track, so an empty slider does not hang its knob over the description.
        int kx = Math.clamp(tx + fill - size / 2, tx, tx + tw - size);
        Draw.roundedRect(g, kx, ty + TRACK_H / 2 - size / 2, size, size, size / 2, Theme.text());

        Draw.textRight(g, font, s.display(), r.x + r.w, ty - 2, Draw.lerp(quiet(), Theme.text(), a));
    }

    /** The module's key chip. Modules only - a key per setting was clutter, and said so. */
    private static final int CHIP_W = Keybinds.CHIP_W;
    private static final int CHIP_H = Keybinds.CHIP_H;

    private void drawChip(GuiGraphicsExtractor g, Font font, String id, int x, int y,
                          int mouseX, int mouseY) {
        boolean listening = id.equals(binding);
        boolean hovered = contains(x, y, CHIP_W, CHIP_H, mouseX, mouseY);
        float a = hovered || listening ? 1f : 0f;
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
        // A field, so it sits below the page like the search box does. Buttons sit above it.
        Draw.roundedOutline(g, r.x, fy, fw, 20, CONTROL_R, focus ? Theme.accent() : over ? Theme.hover() : Theme.line(), Theme.input());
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
        float ax = overX ? 1f : 0f;
        Draw.textCentered(g, font, "x", xx + REMOVE_W / 2, fy + 6, Draw.lerp(Theme.dim(), Theme.neg(), ax));
    }

    // A keyed action row: label/description on the left, [ run ] [ key ] on the right.
    private void drawKeyAction(GuiGraphicsExtractor g, Font font, Row r, Setting.KeyAction a, int mouseX, int mouseY) {
        int bw = actionWidth(r, a);
        int by = controlY(r);
        int bx = r.x + r.w - CHIP_W - 8 - bw;
        if (bw > 0) {
            control(g, bx, by, bw, contains(bx, by, bw, CONTROL_H, mouseX, mouseY));
            Draw.textCentered(g, font, Draw.fit(font, a.button(), bw - 12), bx + bw / 2, by + 5, Theme.text());
        }

        drawChip(g, font, a.id(), r.x + r.w - CHIP_W, r.y + r.h / 2 - CHIP_H / 2, mouseX, mouseY);
    }

    // ── input ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        focusRow = -1;
        keyboard = false;
        // A chip waiting for a key takes a mouse button too - anything but left and
        // right, which are clicking and clearing. Side buttons are the usual ask.
        if (binding != null && event.button() >= 2) {
            ControlSheet.bind(binding, Keybinds.mouse(event.button()));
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

        if (!embedded && paletteFits() && event.button()==0 && themeRow.click(mx, my)) return true;

        int bx = panelX() + 10, by = panelY() + Theme.HEADER_H + 22;
        if (!embedded && contains(bx, by, sideWidth() - 20, 22, mx, my)) {
            back();
            return true;
        }

        int sx = panelX() + 16, sy = panelY() + Theme.HEADER_H + 72;
        if (!embedded && module.togglable()) {
            int cw = sideWidth() - 32;
            if (contains(sx + cw - CHIP_W, sy + 30, CHIP_W, CHIP_H, mx, my)) {
                return listen(Keybinds.moduleId(module), event);
            }
            if (event.button() == 0 && contains(sx - 6, sy, sideWidth() - 20, 22, mx, my)) {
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
                if (embedded) return true;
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
                    if (event.button() == 0) {
                        if (c.command().isBlank()) c.remove().run();
                        else ControlSheet.confirm("Delete shortcut", c.command(), "Delete", c.remove());
                    }
                }
                return true;
            }

            if (r.setting instanceof Setting.Toggle t) {
                if (event.button() != 0) return true;
                t.set().accept(!t.get().getAsBoolean());
                return true;
            }
            if (r.setting instanceof Setting.Slider s) {
                if (event.button() != 0 || !contains(trackX(r) - 4, trackY(r) - 4, trackW(r) + 8, TRACK_H + 8, mx, my)) return true;
                dragging = s;
                applyDrag(r, s, mx);
                return true;
            }
            if (r.setting instanceof Setting.Choice c) {
                if (event.button() == 1) c.next(-1);
                else if (event.button() == 0) pick(r, c);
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
                if (event.button() == 0 && contains(bx2, by2, bw, 20, mx, my)) a.run().run();
                return true;
            }
            if (r.setting instanceof Setting.Action a) {
                int bw = valueWidth(r, a.button(), 20);
                if (event.button() != 0 || !contains(r.x + r.w - bw, controlY(r), bw, CONTROL_H, mx, my)) return true;
                press(a);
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
        keyboard = true;
        if (picker.keyPressed(event.key())) return true;
        if (event.key() == 256 && picker.open()) { picker.close(); return true; }
        if (editing != null) {
            if (event.key() == 257 || event.key() == 256 || event.key() == 335) {   // enter, escape, numpad enter
                editing = null;
            } else commandInput.keyPressed(event);
            return true;
        }
        if (binding != null) {
            ControlSheet.bind(binding, event.key());
            binding = null;
            suppressCharacter = true;
            return true;
        }
        if (embedded) return false;
        if (event.key() == 266 || event.key() == 267) { // Page Up / Page Down
            int page = contentBottom() - contentTop();
            snapScroll(Math.round(shownScroll) + (event.key() == 266 ? -page : page));
            return true;
        }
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
