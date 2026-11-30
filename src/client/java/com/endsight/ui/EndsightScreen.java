package com.endsight.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** A compact module list. One open module shares the settings page's real controls. */
public class EndsightScreen extends Screen {
    private final ModuleRegistry registry;
    private final String brand;
    private static String category, expandedId;
    private static String query = "";
    private static int scroll;
    private static final String APPEARANCE = "@appearance", KEYBINDS = "@keybinds";
    private record ViewState(String category, String query, int scroll, String expanded) { }
    private static final Map<ModuleRegistry, ViewState> views = new WeakHashMap<>();
    private static ModuleRegistry activeRegistry;

    private String binding;
    private boolean suppressCharacter;
    private boolean searchFocused = true;
    private int contentHeight, navScroll, refreshTicks, bindTicks, resultCount;
    private SettingsScreen editor;
    private Module editingModule;
    /**
     * The body that was open before, still drawn while it folds away. Without it a
     * module closed in one frame and every row under it jumped up by the body's height.
     */
    private SettingsScreen closingEditor;
    private Module closingModule;
    /** Where the list is drawn; chases the static {@link #scroll}, which is where it is going. */
    private float shownScroll;
    private final Anim scrollAnim = new Anim();
    /** The selected category's accent bar, which slides to the new item instead of reappearing there. */
    private final Anim navBar = new Anim();
    private boolean navBarShown;
    private Map<String, List<Module>> groups;
    private final Map<String, String> matchSummaries = new HashMap<>();
    private final Map<String, Anim> anims = new HashMap<>();
    private final Module appearance = appearance();

    /** Shared with the dropdown menu, which has no sidebar and opens this as its own page. */
    public static Module appearance() {
        return Module.group("ui.appearance", "Appearance", "Theme and interface preferences.", "Appearance", List.of(
                new Setting.Choice("Menu style", "Pages: one module at a time. Dropdown: every category as a column.",
                        Theme.MENU_STYLES, Theme::menuStyle, Theme::menuStyle),
                new Setting.Choice("Theme", "Shared by both menus and your readouts.", Theme.palettes().stream().map(Palette::name).toList(),
                        () -> Theme.palette().name(), name -> Theme.palettes().stream().filter(p -> p.name().equals(name)).findFirst().ifPresent(Theme::set)),
                new Setting.Slider("Menu opacity", "How much of the game shows through.", 60, 100, 2,
                        () -> Theme.panelOpacity() * 100, value -> Theme.panelOpacity((float) value / 100f), "%")));
    }
    private final Map<String, List<Module>> appearanceGroups = Map.of("Appearance", List.of(appearance));
    private final Module keybinds = Module.group("ui.keybinds", "Keybinds", "Click a key to set it, right-click to clear it.", "Keybinds",
            List.of(new Setting.Binds("Keybinds", this::binds)));
    private final Map<String, List<Module>> keybindsGroups = Map.of("Keybinds", List.of(keybinds));
    /** The list behind that page. Kept, and dropped every second, so a new command shows up without a walk per frame. */
    private List<Setting.Bind> bindList;
    private int beforeSearchScroll;
    private String beforeSearchExpanded;
    private final List<Placed> rows = new ArrayList<>();
    private final List<Heading> headings = new ArrayList<>();
    private final List<Nav> nav = new ArrayList<>();
    /** {@code body} is the editor drawn under this row: the open one, or the one folding away. */
    private record Placed(Module module, ModuleRowLayout geometry, int bodyY, int bodyH, SettingsScreen body) { }
    private record Heading(String title, int count, int y) { }
    private record Nav(String title, String category, int y) { }
    private static final int HEADER = 66, INSET = 12, NAV_PITCH = 25, NAV_TIGHT = 23, NAV_TOP = 33, NAV_GAP = 10, NAV_TIGHT_GAP = 4;

    public EndsightScreen(String brand, ModuleRegistry registry) {
        super(Component.literal(brand));
        this.brand = brand;
        this.registry = registry;
        if (activeRegistry != registry) {
            if (activeRegistry != null) views.put(activeRegistry, new ViewState(category, query, scroll, expandedId));
            ViewState view = views.get(registry);
            category = view == null ? registry.browserView() : view.category();
            query = view == null ? "" : view.query();
            scroll = view == null ? 0 : view.scroll();
            expandedId = view == null ? null : view.expanded();
            if (view == null && ModuleRegistry.FAVORITES.equals(category))
                expandedId = registry.favorites().values().stream().flatMap(List::stream).map(Module::id).findFirst().orElse(null);
            activeRegistry = registry;
        }
        shownScroll = scroll;
    }

    @Override
    protected void init() {
        if (editor != null) editor.init(width, height);
        if (closingEditor != null) closingEditor.init(width, height);
    }

    @Override
    public void tick() {
        super.tick();
        // Choosing Dropdown on the Appearance page swaps the menu straight away.
        if (Theme.dropdown() && minecraft != null) {
            minecraft.setScreen(new DropdownScreen(registry));
            return;
        }
        suppressCharacter = false;
        if (editor != null) editor.tick();
        // Most settings are immutable descriptors. Only live notes/command text need
        // a bounded refresh while searching; a frame must not refilter fifty modules.
        if (++refreshTicks >= 10) {
            refreshTicks = 0;
            if (!query.isBlank() && (editor == null || !editor.capturesKeyboard())) registry.invalidateSearch();
        }
        if (++bindTicks >= 20) {
            bindTicks = 0;
            bindList = null;
        }
    }

    @Override
    public void removed() {
        views.put(registry, new ViewState(category, query, scroll, expandedId));
        registry.browserView(category);
        if (editor != null) editor.cancelInteractions();
        super.removed();
    }

    private int panelX() { return Theme.panelX(width); }
    private int panelY() { return Theme.panelY(height); }
    private int panelW() { return Theme.panelW(width); }
    private int panelH() { return Theme.panelH(height); }
    private int sidebarW() { return Math.min(156, Math.max(100, panelW() / 4)); }
    private int contentX() { return panelX() + sidebarW(); }
    private int contentW() { return panelW() - sidebarW(); }
    private int contentTop() { return panelY() + HEADER; }
    private int contentBottom() { return panelY() + panelH() - 10; }
    // Up beside the search box rather than level with the list: eight categories cut Chat
    // in half at the usual window size, and that strip of sidebar was holding nothing.
    private int navTop() { return panelY() + NAV_TOP; }
    private int navBottom() { return Math.max(navTop() + 20, moveButtonY() - 8); }
    /** The top of the footer: Keybinds, Edit HUD and Appearance, which are tools and not categories. */
    private int moveButtonY() { return panelY() + panelH() - 84; }
    private int navRows() { return registry.categories().size() + 2; }
    /** Closer rows before any scrolling: a category behind an arrow is one nobody finds. */
    private boolean navTight() { return navRows() * NAV_PITCH + NAV_GAP > navBottom() - navTop(); }
    private int navPitch() { return navTight() ? NAV_TIGHT : NAV_PITCH; }
    private int navGap() { return navTight() ? NAV_TIGHT_GAP : NAV_GAP; }
    private int searchX() { return contentX() + INSET; }
    private int searchY() { return panelY() + 31; }
    private int searchW() { return Math.max(40, contentW() - INSET * 2); }
    private int maxScroll() { return Math.max(0, contentHeight - (contentBottom() - contentTop())); }
    private int maxNavScroll() { return Math.max(0, navRows() * navPitch() + navGap() - (navBottom() - navTop())); }

    private Anim anim(String key) { return anims.computeIfAbsent(key, ignored -> new Anim()); }

    /**
     * A row's animations, held per module object. They were looked up as "row:" + id,
     * "toggle:" + id and so on: five new strings and five hash lookups per row per frame,
     * which was most of what the list allocated while it sat still.
     */
    private static final class Motion {
        final Anim row = new Anim(), toggle = new Anim(), arrow = new Anim(), star = new Anim();
        /** Null until shown: a body first seen at rest starts open, one opened by a click starts at 0. */
        Anim body;
    }

    private final Map<Module, Motion> motion = new java.util.IdentityHashMap<>();

    private Motion motion(Module module) { return motion.computeIfAbsent(module, ignored -> new Motion()); }

    private Anim bodyAnim(Module module) {
        Motion m = motion(module);
        if (m.body == null) m.body = new Anim();
        return m.body;
    }

    /** The body's height in the resting layout, kept from that pass so the drawn pass does not lay the settings out again. */
    private int editorFull;

    /**
     * Moves the list without animating. For a new list (category, search, Keybinds):
     * scrolling a different list into place reads as the old one sliding away.
     */
    private void jumpTo(int value) {
        scroll = value;
        shownScroll = value;
        scrollAnim.set(value);
    }

    private void dropClosing() {
        if (closingModule != null) motion(closingModule).body = null;
        closingEditor = null;
        closingModule = null;
    }

    /** Same colour, its own opacity scaled by {@code a}: fades a fill without making a see-through one solid. */
    private static int fade(int color, float a) {
        return Draw.alpha(color, ((color >>> 24) / 255f) * a);
    }

    private void results() {
        // The header search is global; keeping a hidden category filter made real features appear missing.
        // Keybinds keeps its own page while searching: the box filters the keys on it.
        Map<String, List<Module>> next = KEYBINDS.equals(category) ? keybindsGroups
                : !query.isBlank() ? registry.grouped(null, query)
                : APPEARANCE.equals(category) ? appearanceGroups
                : ModuleRegistry.FAVORITES.equals(category) ? registry.favorites() : registry.grouped(category, "");
        if (groups == next) return;
        groups = next;
        resultCount = 0;
        matchSummaries.clear();
        for (List<Module> group : groups.values()) for (Module module : group) {
            resultCount++;
            List<String> labels = SettingsSearch.matchingLabels(module, query);
            if (!labels.isEmpty()) {
                String text = String.join(", ", labels.subList(0, Math.min(2, labels.size())));
                matchSummaries.put(module.id(), "Matches: " + text + (labels.size() > 2 ? " +" + (labels.size() - 2) : ""));
            }
        }
    }

    /** Every key the browser can reach, in sidebar order, once each. */
    private List<Setting.Bind> binds() {
        if (bindList != null) return bindList;
        List<Setting.Bind> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        out.add(new Setting.Bind(Keybinds.OPEN_MENU, "Open menu", "", "Menu"));
        for (Map.Entry<String, List<Module>> group : registry.grouped(null, "").entrySet()) for (Module module : group.getValue()) {
            if (module.settings() == null) continue;
            for (Setting setting : module.settings()) {
                if (setting instanceof Setting.KeyAction action && Keybinds.worthAKey(action.id()) && seen.add(action.id())) {
                    String name = action.label().endsWith(" key") ? action.label().substring(0, action.label().length() - 4) : action.label();
                    out.add(new Setting.Bind(action.id(), name, name.equals(module.title()) ? "" : module.title(), group.getKey()));
                } else if (setting instanceof Setting.Command command && seen.add(command.id())) {
                    out.add(new Setting.Bind(command.id(), command.command().isBlank() ? "Empty command" : command.command(), module.title(), group.getKey()));
                }
            }
        }
        // A switch set before the list was cut still works, so it has to stay where it can be cleared.
        for (Module module : registry.all()) {
            String id = Keybinds.moduleId(module);
            if (Keybinds.get(id) != Keybinds.NONE && seen.add(id)) out.add(new Setting.Bind(id, module.title(), "", module.category()));
        }
        bindList = List.copyOf(out);
        return bindList;
    }

    private Module visibleModule(String id) {
        if (id == null) return null;
        for (List<Module> group : groups.values()) for (Module module : group)
            if (id.equals(module.id())) return module;
        return null;
    }

    private void ensureEditor(Module module) {
        if (editingModule == module && editor != null) return;
        SettingsScreen previous = editor;
        Module previousModule = editingModule;
        editingModule = module;
        if (module != null && module == closingModule && closingEditor != null) {
            // Reopened while still folding: the same panel turns round, rather than a new
            // one starting from nothing under the half-closed old one.
            editor = closingEditor;
        } else {
            editor = module == null || !module.hasSettings() ? null : SettingsScreen.embedded(this, brand, module);
            if (editor != null) editor.init(width, height);
        }
        if (closingModule == module) { closingEditor = null; closingModule = null; }
        if (previous != null && previous != editor) {
            previous.cancelInteractions();
            dropClosing();
            closingEditor = previous;
            closingModule = previousModule;
        }
    }

    private void layout() {
        results();
        if (category != null && !ModuleRegistry.FAVORITES.equals(category) && !APPEARANCE.equals(category) && !KEYBINDS.equals(category) && !registry.categories().contains(category)) {
            category = null;
            results();
        }
        ensureEditor(visibleModule(expandedId));
        navScroll = Math.max(0, Math.min(navScroll, maxNavScroll()));
        nav.clear();
        int ny = navTop() - navScroll;
        int pitch = navPitch();
        nav.add(new Nav("Favorites", ModuleRegistry.FAVORITES, ny));
        ny += pitch;
        nav.add(new Nav("All features", null, ny));
        ny += navGap();
        for (String name : registry.categories()) {
            ny += pitch;
            nav.add(new Nav(name, name, ny));
        }
        placeRows(false);
        int clamped = Math.max(0, Math.min(scroll, maxScroll()));
        if (clamped != scroll) scroll = clamped;
        // Stepped here, between the passes, not once per render: expand() moves the scroll
        // target a moment after the body's, and both glides must start together for the
        // clicked row to stay still. Stepping more often costs nothing - a glide is a
        // function of the time since its target changed.
        shownScroll = scrollAnim.glide(scroll, Theme.GLIDE_MS);
        placeRows(true);
    }

    /**
     * Lays the list out twice. {@code animated == false} is where everything comes to
     * rest: it alone sets {@link #contentHeight}, and expand() measures its anchor in it.
     * {@code animated == true} is what is drawn and clicked: the scroll and every body
     * height as they are this frame.
     *
     * Positions accumulate as floats and round per row. The scroll and the body heights
     * glide on the same curve and clock, so when a body above the clicked row folds while the
     * scroll compensates, the two cancel and the row stays put - but only if they are
     * added before rounding. Rounded separately they disagreed by a unit every few
     * frames and the row shivered.
     */
    private void placeRows(boolean animated) {
        rows.clear(); headings.clear();
        int x = contentX() + INSET, w = Math.max(80, contentW() - INSET * 2);
        float offset = animated ? shownScroll : scroll;
        float y = contentTop() + 8 - offset;
        boolean closingSeen = false;
        for (Map.Entry<String, List<Module>> group : groups.entrySet()) {
            if (!KEYBINDS.equals(category) && (category == null || ModuleRegistry.FAVORITES.equals(category) || !query.isBlank())) {
                headings.add(new Heading(group.getKey(), group.getValue().size(), Math.round(y)));
                y += 24;
            }
            for (Module module : group.getValue()) {
                int ry = Math.round(y);
                ModuleRowLayout geometry = ModuleRowLayout.of(x, ry, w, module.togglable(), module.hasSettings(),
                        Keybinds.get(Keybinds.moduleId(module)) != Keybinds.NONE);
                int bodyY = ry + geometry.row().h();
                SettingsScreen body = module == editingModule ? editor : module == closingModule ? closingEditor : null;
                // The body plus the six extra units of gap an open row has under it, as one
                // quantity, so the gap opens with the body instead of jumping 4 -> 10.
                float open = 0;
                if (module == editingModule && editor != null) {
                    if (!animated) editorFull = editor.embeddedHeight(w - 8, query);
                    open = editorFull + 6;
                }
                if (animated && body != null) open = bodyAnim(module).glide(open, Theme.GLIDE_MS);
                if (module == closingModule) {
                    closingSeen = true;
                    if (animated && open < .5f) body = null;
                }
                int bodyH = body == null ? 0 : Math.max(0, Math.round(open - 6));
                rows.add(new Placed(module, geometry, bodyY, bodyH, bodyH > 0 ? body : null));
                if (animated && bodyH > 0) {
                    // Clipped to the body's current height: opening is a reveal from the top,
                    // the settings already in their final place, not a squash.
                    body.embeddedBounds(x + 4, bodyY + 3, w - 8, contentTop(), Math.min(contentBottom(), bodyY + bodyH + 3), query);
                    body.embeddedPopupBounds(panelX() + 4, contentTop(), panelX() + panelW() - 4, contentBottom());
                }
                y += geometry.row().h() + Math.max(0, open) + 4;
            }
            y += 5;
        }
        if (!animated) contentHeight = Math.round(y + offset - contentTop() + 8);
        // Folded shut, or its row is not in this list any more (category or search changed).
        if (animated && closingModule != null) {
            boolean done = !closingSeen;
            for (Placed placed : rows) if (placed.module() == closingModule && placed.body() == null) done = true;
            if (done) dropClosing();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        lastMouseX = mouseX; lastMouseY = mouseY;
        layout();
        // Light on purpose: the game behind is already blurred and dimmed by the vanilla
        // backdrop, and at .78 on top of that noon read as midnight around the panel.
        g.fill(0, 0, width, height, Draw.alpha(Theme.scrim(), .30f));
        // A ring and a fill rather than Draw.roundedOutline, which lays its fill over a solid
        // border colour: see-through, that showed the border across the whole panel.
        Draw.roundedRect(g, panelX(), panelY(), panelW(), panelH(), Theme.RADIUS_LG, Theme.panel());
        Draw.roundedRing(g, panelX() - 1, panelY() - 1, panelW() + 2, panelH() + 2, Theme.RADIUS_LG + 1, Theme.line());
        drawSidebar(g, mouseX, mouseY);
        drawContent(g, mouseX, mouseY);
        drawHeader(g);
        if (editor != null) editor.renderEmbeddedOverlay(g, mouseX, mouseY);
    }

    private void drawSidebar(GuiGraphicsExtractor g, int mx, int my) {
        int x = panelX(), y = panelY(), w = sidebarW();
        // A shade above the ground, not a slab of its own: as a full surface it was the
        // brightest thing on screen and pulled the eye away from the content.
        Draw.roundedRect(g, x, y, w, panelH(), Theme.RADIUS_LG, Draw.alpha(Theme.hair(), .55f), true, false, true, false);
        Draw.rect(g, x + w - 1, y + 8, 1, panelH() - 16, Theme.line());
        Draw.roundedRect(g, x + 15, y + 18, 5, 5, 2, Theme.accent());
        Draw.text(g, font, Draw.fit(font, brand, w - 42), x + 27, y + 16, Theme.text());
        g.enableScissor(x + 1, navTop(), x + w - 1, navBottom());
        try {
            Nav current = null;
            if (query.isBlank()) for (Nav item : nav) if (java.util.Objects.equals(category, item.category())) current = item;
            for (Nav item : nav) {
                if (item.y() + 24 <= navTop() || item.y() >= navBottom()) continue;
                if (g != null) g.nextStratum();
                boolean selected = query.isBlank() && java.util.Objects.equals(category, item.category());
                boolean hot = contains(x + 8, item.y(), w - 16, 23, mx, my) && my >= navTop() && my < navBottom();
                // Titles are the same String objects every frame, so the key costs a lookup, not a build.
                float a = anim(item.title()).to(selected ? 1 : hot ? .55f : 0, Theme.EASE_FAST);
                if (a > .01f) Draw.roundedRect(g, x + 8, item.y(), w - 16, 23, 5, Draw.alpha(Theme.accent(), .14f * a));
                MenuIcons.draw(g, item.category() == null ? "" : item.category(), x + 19, item.y() + 6,
                        selected ? Theme.accent() : Theme.muted());
                Draw.text(g, font, Draw.fit(font, item.title(), w - 58), x + 38, item.y() + 7,
                        selected ? Theme.accent() : Draw.lerp(Theme.muted(), Theme.text(), a));
            }
            if (current != null) {
                // One bar that travels to the new category, so a click shows where you went
                // from as well as where you are. Placed fresh, not slid, when it reappears.
                // A fixed-time glide, not Anim.to: decay covers the same fraction per frame, so
                // a jump from Favorites to the last category spent its last third creeping. It
                // runs in list space, with navScroll added back after, so scrolling the sidebar
                // carries the bar with its row instead of leaving it to catch up.
                int listY = current.y() + navScroll;
                if (!navBarShown) navBar.set(listY);
                Draw.rect(g, x + 8, Math.round(navBar.glide(listY, 180)) - navScroll + 6, 2, 11, Theme.accent());
            }
            navBarShown = current != null;
        } finally { g.disableScissor(); }
        if (maxNavScroll() > 0) {
            if (navScroll > 0) MenuIcons.arrow(g, x + w - 19, navTop(), MenuIcons.Arrow.UP, Theme.muted());
            if (navScroll < maxNavScroll())
                MenuIcons.arrow(g, x + w - 19, navBottom() - 12, MenuIcons.Arrow.DOWN, Theme.muted());
        }
        footer(g, "Keybinds", moveButtonY(), mx, my, KEYBINDS.equals(category));
        footer(g, "Edit HUD", moveButtonY() + 25, mx, my, false);
        footer(g, "Appearance", moveButtonY() + 50, mx, my, APPEARANCE.equals(category));
        drawChatDragSwitch(g, mx, my);
    }

    private int chatDragX() { return panelX() + sidebarW() - 30; }

    /** Taller and wider than the switch it covers, because that is only 16 by 8. */
    private boolean overChatDrag(int mx, int my) {
        return contains(chatDragX() - 4, moveButtonY() + 25, 26, 23, mx, my);
    }

    /**
     * Whether chat is a second way to move the HUD. On the Edit HUD row because it is the same
     * job, and small because it is set once: a row of its own would push a category off the list.
     */
    private void drawChatDragSwitch(GuiGraphicsExtractor g, int mx, int my) {
        boolean on = com.endsight.hud.ChatHudDrag.enabled();
        int x = chatDragX(), y = moveButtonY() + 32;
        // Slides like the module switches; it was the one switch in the panel that jumped.
        float t = anim("chatdrag").to(on ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, 16, 8, 4, Draw.lerp(Theme.line(), Theme.accent(), t));
        Draw.roundedRect(g, x + 1 + Math.round(8 * t), y + 1, 6, 6, 3, Draw.lerp(Theme.dim(), Theme.text(), t));
        if (overChatDrag(mx, my)) g.setTooltipForNextFrame(font,
                net.minecraft.network.chat.Component.literal("Drag HUD from chat: " + (on ? "on" : "off")), mx, my);
    }

    private void footer(GuiGraphicsExtractor g, String title, int y, int mx, int my, boolean selected) {
        int x = panelX(), w = sidebarW();
        boolean hot = contains(x + 8, y, w - 16, 23, mx, my);
        // Fades like the category list above it, which it sits under and is read with.
        float a = anim("foot:" + title).to(hot || selected ? 1 : 0, Theme.EASE_FAST);
        if (a > .01f) Draw.roundedRect(g, x + 8, y, w - 16, 23, 5, fade(selected ? Theme.raised() : Theme.hover(), a));
        int color = selected ? Theme.accent() : Draw.lerp(Theme.muted(), Theme.text(), a);
        MenuIcons.draw(g, title, x + 19, y + 5, color);
        Draw.text(g, font, Draw.fit(font, title, w - 47), x + 38, y + 7, color);
    }

    private void drawHeader(GuiGraphicsExtractor g) {
        boolean keys = KEYBINDS.equals(category);
        String title = keys ? "Keybinds" : !query.isBlank() ? "Search results" : ModuleRegistry.FAVORITES.equals(category) ? "Favorites"
                : APPEARANCE.equals(category) ? "Appearance" : category == null ? "All features" : category;
        Draw.text(g, font, Draw.fit(font, title, Math.max(30, contentW() - 94 - badgeW())), contentX() + INSET, panelY() + 12, Theme.text());
        Draw.textRight(g, font, keys ? KeybindsView.boundCount(binds()) + " bound" : resultCount + (resultCount == 1 ? " entry" : " entries"),
                badgeX() - (badgeW() > 0 ? 10 : 0), panelY() + 12, Theme.dim());
        drawBadge(g);
        // Accent only with something typed. The box holds focus from the moment the menu
        // opens, so lighting it on focus was a loud purple ring around nothing, always.
        Draw.roundedOutline(g, searchX(), searchY(), searchW(), 23, 5,
                !query.isEmpty() ? Theme.accent() : Theme.line(), Theme.input());
        String shown = !query.isEmpty() ? query : keys ? "Search keys..." : "Search all features and settings...";
        MenuIcons.search(g, searchX() + 8, searchY() + 5, !query.isEmpty() ? Theme.accent() : Theme.muted());
        Draw.text(g, font, Draw.fit(font, shown, searchW() - 49), searchX() + 25, searchY() + 7,
                query.isEmpty() ? Theme.dim() : Theme.text());
        if (!query.isEmpty()) Draw.text(g, font, "x", searchX() + searchW() - 14, searchY() + 7, Theme.muted());
        Draw.rect(g, contentX(), contentTop() - 1, contentW(), 1, Theme.line());
    }

    // The badge: your name, top right, a shortcut to the nick editor. Drawn with your real
    // name, which the font swaps, so it shows the nick exactly as the game will.
    private int badgeW() { String n = com.endsight.custom.Nick.me(); return n.isEmpty() ? 0 : 21 + font.width(n) + 8; }
    private int badgeX() { return panelX() + panelW() - INSET + 4 - badgeW(); }
    private int badgeY() { return panelY() + 7; }

    private void drawBadge(GuiGraphicsExtractor g) {
        if (badgeW() == 0) return;
        int x = badgeX(), y = badgeY(), w = badgeW();
        float t = anim("badge").to(contains(x, y, w, 18, lastMouseX, lastMouseY) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, 18, 9, Draw.alpha(Theme.text(), .04f + .07f * t));
        if (t > .01f) Draw.roundedRing(g, x, y, w, 18, 9, Draw.alpha(Theme.accent(), .7f * t));
        if (minecraft != null && minecraft.player != null)
            net.minecraft.client.gui.components.PlayerFaceExtractor.extractRenderState(g, minecraft.player.getSkin(), x + 6, y + 4, 10);
        Draw.text(g, font, com.endsight.custom.Nick.me(), x + 21, y + 5, Draw.lerp(Theme.muted(), Theme.text(), t));
    }

    private void drawContent(GuiGraphicsExtractor g, int mx, int my) {
        g.enableScissor(contentX(), contentTop(), contentX() + contentW(), contentBottom());
        try {
            for (Heading heading : headings) {
                if (heading.y() + 24 <= contentTop() || heading.y() >= contentBottom()) continue;
                Draw.text(g, font, heading.title(), contentX() + INSET + 2, heading.y() + 8, Theme.muted());
                Draw.textRight(g, font, Integer.toString(heading.count()), panelX() + panelW() - INSET - 7,
                        heading.y() + 8, Theme.dim());
            }
            for (Placed placed : rows) {
                ModuleRowLayout.Rect row = placed.geometry().row();
                if (row.y() + row.h() + placed.bodyH() <= contentTop() || row.y() >= contentBottom()) continue;
                // One stratum per row: rows never overlap, and the GUI checks each element
                // against everything in its stratum, so one shared stratum costs the square
                // of the rows on screen.
                if (g != null) g.nextStratum();
                drawModule(g, placed, mx, my);
                SettingsScreen body = placed.body();
                if (body != null) {
                    Draw.roundedRect(g, row.x(), placed.bodyY(), row.w(), placed.bodyH() + 3, 5, Theme.surface());
                    Draw.rect(g, row.x(), placed.bodyY(), 2, placed.bodyH(), Draw.alpha(Theme.accent(), .45f));
                    // A folding body takes no hover: it is leaving, and lighting rows under a
                    // cursor that is on its way to something else is noise.
                    boolean live = body == editor;
                    body.renderEmbedded(g, live ? mx : -10_000, live ? my : -10_000);
                }
            }
            if (resultCount == 0) {
                Draw.textCentered(g, font, query.isBlank() && ModuleRegistry.FAVORITES.equals(category) ? "No favorites yet" : "No matching features or settings", contentX() + contentW() / 2, contentTop() + 42, Theme.muted());
                Draw.textCentered(g, font, query.isBlank() && ModuleRegistry.FAVORITES.equals(category) ? "Star a feature in All features to pin it here" : "Try another search", contentX() + contentW() / 2, contentTop() + 57, Theme.dim());
            }
        } finally { g.disableScissor(); }
        drawScrollbar(g);
    }

    private void drawModule(GuiGraphicsExtractor g, Placed placed, int mx, int my) {
        Module module = placed.module();
        ModuleRowLayout geometry = placed.geometry();
        ModuleRowLayout.Rect row = geometry.row(), label = geometry.label();
        boolean expanded = module == editingModule && editor != null;
        // The row keeps its open look while its body is still showing, so a folding body
        // never hangs under a row that already looks closed.
        boolean open = expanded || placed.body() != null;
        boolean hot = row.contains(mx, my) && my >= contentTop() && my < contentBottom();
        Motion m = motion(module);
        float a = m.row.to(hot ? 1 : 0, Theme.EASE_FAST);
        // Nothing at rest, so the panel's see-through ground runs unbroken under the list.
        if (open) Draw.roundedRect(g, row.x(), row.y(), row.w(), row.h(), 5, Theme.surface());
        else if (a > .01f) Draw.roundedRect(g, row.x(), row.y(), row.w(), row.h(), 5, Draw.alpha(Theme.surface(), a));
        Draw.text(g, font, Draw.fit(font, module.title(), label.w()), label.x(), label.y(),
                module.implemented() ? Theme.text() : Theme.dim());
        String description = matchSummaries.getOrDefault(module.id(), module.description());
        Draw.text(g, font, Draw.fit(font, description, label.w()), label.x(), label.y() + 13,
                matchSummaries.containsKey(module.id()) ? Theme.accent() : Theme.muted());
        if (!open) Draw.rect(g, row.x() + 8, row.y() + row.h() - 1, row.w() - 16, 1, Theme.hair());
        if (module.togglable()) {
            ModuleRowLayout.Rect key = geometry.key(), toggle = geometry.toggle();
            boolean keyHot = key.contains(mx, my) && my >= contentTop() && my < contentBottom();
            boolean listening = Keybinds.moduleId(module).equals(binding);
            if (key.w() > 0) Keybinds.chip(g, font, Keybinds.moduleId(module), key.x(), key.y(), keyHot || listening ? 1 : 0, listening);
            Draw.toggle(g, toggle.x() + 5, toggle.y() + 5, m.toggle.to(module.isEnabled() ? 1 : 0, Theme.EASE_FAST));
        }
        ModuleRowLayout.Rect pin = geometry.pin();
        boolean pinHot = pin.contains(mx, my) && my >= contentTop() && my < contentBottom();
        float star = m.star.to(registry.favorite(module.id()) ? 1 : 0, Theme.EASE_FAST);
        MenuIcons.star(g, pin.x() + 3, pin.y() + 4, Draw.lerp(pinHot ? Theme.text() : Theme.dim(), Theme.accent(), star));
        if (module.hasSettings()) {
            ModuleRowLayout.Rect expand = geometry.expand();
            if (expand.contains(mx, my)) Draw.roundedRect(g, expand.x(), expand.y(), expand.w(), expand.h(), 4, Theme.hover());
            // The two arrows cross-fade and grow from a quarter size rather than swap in one
            // frame: the arrow is what was clicked, so it is where the eye already is.
            float t = m.arrow.to(expanded ? 1 : 0, Theme.EASE_FAST);
            MenuIcons.arrow(g, expand.x() + 3, expand.y() + 4, MenuIcons.Arrow.RIGHT, Theme.muted(), 1 - t);
            MenuIcons.arrow(g, expand.x() + 3, expand.y() + 4, MenuIcons.Arrow.DOWN, Theme.accent(), t);
        }
    }

    private int barX() { return panelX() + panelW() - 5; }
    private int barTrack() { return Math.max(1, contentBottom() - contentTop() - 8); }
    /** The grab zone is wider than the 3-unit bar: aiming at three units is a chore. */
    private boolean overBar(double mx, double my) {
        return maxScroll() > 0 && mx >= barX() - 4 && mx < barX() + 5 && my >= contentTop() && my < contentBottom();
    }
    /** Units below the thumb's top where the drag took hold, or -1 while not dragging. */
    private int barGrab = -1;
    private final Anim barHot = new Anim();

    private void drawScrollbar(GuiGraphicsExtractor g) {
        int max = maxScroll();
        if (max <= 0) return;
        float hot = barHot.to(barGrab >= 0 || overBar(lastMouseX, lastMouseY) ? 1 : 0, Theme.EASE_FAST);
        Draw.scrollbar(g, barX(), contentTop() + 4, barTrack(), max, shownScroll, hot);
    }

    private int lastMouseX, lastMouseY;

    /**
     * Every measurement here is in the resting layout ({@code placeRows(false)}): the
     * anchor and the room-to-show check are about where things end up. The drawn list
     * then gets there by animating, and because the scroll and the bodies glide on one
     * curve from the same moment, the clicked row holds still while a body above it folds.
     */
    private void expand(Module module) {
        placeRows(false);
        int anchor = contentTop() + 8;
        for (Placed placed : rows) if (placed.module() == module) anchor = placed.geometry().row().y();
        binding = null;
        expandedId = module.id().equals(expandedId) ? null : module.id();
        // Opened by a click, so it grows from nothing. Left alone when it is already
        // folding, so reopening turns it round from where it is.
        if (expandedId != null && motion(module).body == null) motion(module).body = new Anim(0);
        ensureEditor(visibleModule(expandedId));
        layout();
        placeRows(false);
        for (Placed placed : rows) if (placed.module() == module) {
            scroll += placed.geometry().row().y() - anchor;
            break;
        }
        layout();
        placeRows(false);
        if (editor != null) for (Placed placed : rows) if (placed.module() == editingModule) {
            int need = placed.bodyY() + Math.min(75, placed.bodyH()) - contentBottom();
            if (need > 0) scroll += need;
            break;
        }
        layout();
    }

    private void search(String value) {
        if (query.isBlank() && !value.isBlank()) { beforeSearchScroll = scroll; beforeSearchExpanded = expandedId; }
        boolean restoring = !query.isBlank() && value.isBlank();
        query = value; jumpTo(0); searchFocused = true;
        if (restoring) { jumpTo(beforeSearchScroll); expandedId = beforeSearchExpanded; }
        if (editor != null) editor.cancelInteractions();
        results();
        if (resultCount == 1) {
            Module only = groups.values().iterator().next().getFirst();
            if (only.hasSettings() && !SettingsSearch.matchingLabels(only, query).isEmpty()) expandedId = only.id();
        }
        layout();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (binding != null && event.button() >= 2) {
            Keybinds.set(binding, Keybinds.mouse(event.button())); binding = null; return true;
        }
        layout();
        int mx = (int) event.x(), my = (int) event.y();
        int previousSettings = editingModule == null || editingModule.settings() == null ? 0 : editingModule.settings().size();
        if (editor != null && editor.mouseClicked(event, doubleClick)) {
            binding = null;
            registry.invalidateSearch();
            if (editingModule.settings().size() > previousSettings) {
                // Keep the search context and bring the newly focused row into view.
                layout();
                int bottom = editor.focusedCommandBottom();
                if (bottom > contentBottom()) { scroll += bottom - contentBottom(); layout(); }
            }
            return true;
        }
        if (event.button() == 0 && overBar(mx, my)) {
            // Dragging is direct, so it snaps: a thumb that lags the hand reads as broken.
            // A click on the track away from the thumb brings the thumb's middle to it.
            int top = contentTop() + 4, thumbY = Draw.scrollbar(null, barX(), top, barTrack(), maxScroll(), scroll, 0);
            int thumb = Draw.scrollThumb(barTrack(), maxScroll());
            barGrab = my >= thumbY && my < thumbY + thumb ? my - thumbY : thumb / 2;
            jumpTo(Draw.scrollFromThumb(top, barTrack(), maxScroll(), my, barGrab));
            return true;
        }
        if (badgeW() > 0 && contains(badgeX(), badgeY(), badgeW(), 18, mx, my)) {
            com.endsight.custom.CustomizeScreen.openName(this);
            return true;
        }
        if (contains(searchX(), searchY(), searchW(), 23, mx, my)) {
            binding = null; searchFocused = true;
            if (mx >= searchX() + searchW() - 22) search("");
            return true;
        }
        searchFocused = false;
        if (contains(panelX() + 8, moveButtonY() + 50, sidebarW() - 16, 23, mx, my)) {
            category = APPEARANCE; query = ""; jumpTo(0); expandedId = appearance.id(); binding = null;
            layout(); return true;
        }
        if (overChatDrag(mx, my)) {
            com.endsight.hud.ChatHudDrag.enabled(!com.endsight.hud.ChatHudDrag.enabled());
            com.endsight.Config.save(registry);
            return true;
        }
        if (contains(panelX() + 8, moveButtonY() + 25, sidebarW() - 16, 23, mx, my)) {
            com.endsight.hud.HudPlacementScreen.open(); return true;
        }
        if (contains(panelX() + 8, moveButtonY(), sidebarW() - 16, 23, mx, my)) {
            category = KEYBINDS; query = ""; jumpTo(0); expandedId = keybinds.id(); binding = null;
            bindList = null;
            layout(); return true;
        }
        if (contains(panelX(), navTop(), sidebarW(), navBottom() - navTop(), mx, my)) for (Nav item : nav) {
            if (!contains(panelX() + 8, item.y(), sidebarW() - 16, 23, mx, my)) continue;
            category = item.category(); query = ""; jumpTo(0); binding = null;
            if (editor != null) editor.cancelInteractions();
            results();
            layout(); return true;
        }
        if (!contains(contentX(), contentTop(), contentW(), contentBottom() - contentTop(), mx, my))
            return super.mouseClicked(event, doubleClick);
        for (Placed placed : rows) {
            ModuleRowLayout.Target target = placed.geometry().target(mx, my);
            if (target == ModuleRowLayout.Target.NONE) continue;
            Module module = placed.module();
            if (editor != null) editor.cancelInteractions();
            switch (target) {
                case KEY -> {
                    String id = Keybinds.moduleId(module);
                    if (event.button() == 1) { Keybinds.clear(id); binding = null; }
                    else binding = id.equals(binding) ? null : id;
                }
                case TOGGLE -> { binding = null; module.toggle(); }
                case PIN -> { binding = null; registry.toggleFavorite(module.id()); layout(); }
                case EXPAND, ROW -> { if (module.hasSettings()) expand(module); }
                default -> { }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (suppressCharacter) { suppressCharacter = false; return true; }
        if (binding != null) return true;
        if (editor != null && editor.capturesKeyboard() && editor.charTyped(event)) return true;
        if (event.isAllowedChatCharacter() && query.length() < 120) { search(query + event.codepointAsString()); return true; }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (binding != null) {
            if (event.key() == 256) Keybinds.clear(binding); else Keybinds.set(binding, event.key());
            binding = null; suppressCharacter = true; return true;
        }
        if (event.key() == 70 && (event.modifiers() & 2) != 0) {
            searchFocused = true;
            if (editor != null) editor.cancelInteractions();
            return true;
        }
        if (editor != null && editor.keyPressed(event)) {
            if (!editor.capturesKeyboard()) registry.invalidateSearch();
            return true;
        }
        if (event.key() == 259 && !query.isEmpty()) {
            search(query.substring(0, query.offsetByCodePoints(query.length(), -1))); return true;
        }
        if (event.key() == 256) {
            if (!query.isEmpty()) { search(""); return true; }
            // A key, so no fold: keyboard actions answer at once.
            if (editor != null) { expandedId = null; ensureEditor(null); dropClosing(); layout(); return true; }
        }
        if (event.key() == 258) { searchFocused = true; return true; }
        if ((event.key() == 257 || event.key() == 335) && resultCount > 0 && !query.isEmpty()) {
            Module first = groups.values().iterator().next().getFirst();
            if (first.hasSettings() && !first.id().equals(expandedId)) expand(first);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (barGrab >= 0) {
            jumpTo(Draw.scrollFromThumb(contentTop() + 4, barTrack(), maxScroll(), (int) event.y(), barGrab));
            return true;
        }
        return editor != null && editor.mouseDragged(event, dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (barGrab >= 0) { barGrab = -1; return true; }
        return editor != null && editor.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        layout();
        if (contains(panelX(), navTop(), sidebarW(), navBottom() - navTop(), (int) mouseX, (int) mouseY)) {
            navScroll = Math.max(0, Math.min(navScroll + (int) (-scrollY * navPitch()), maxNavScroll()));
        } else scrollBy((int) (-scrollY * 28));
        return true;
    }

    public void scrollBy(int amount) {
        scroll = Math.max(0, Math.min(scroll + amount, maxScroll()));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private static boolean contains(int x, int y, int w, int h, int px, int py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
