package com.endsight.ui;

import com.endsight.hud.HudFocus;
import net.minecraft.world.item.Items;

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

/**
 * The menu: categories, features, settings, side by side. Playing is the same three columns with
 * the features for what you are doing on top, so the window never changes shape under you.
 */
public class EndsightScreen extends Screen {
    private final ModuleRegistry registry;
    private final String brand;
    private static String category, expandedId;
    private static String query = "";
    private static int scroll;
    private static final String APPEARANCE = "@appearance", KEYBINDS = "@keybinds", PLAYING = "@playing";
    private record ViewState(String category, String query, int scroll, String expanded) { }
    private static final Map<ModuleRegistry, ViewState> views = new WeakHashMap<>();
    private static ModuleRegistry activeRegistry;
    /** Where Features was left, so a look at Playing or Keys comes back to the same page. */
    private static ViewState features;

    private final Module appearance = appearance();

    /** Shared with the dropdown menu, which has no sidebar and opens this as its own page. */
    public static Module appearance() {
        return Module.group("ui.appearance", "Appearance", "Theme, HUD style and menu options.", "Appearance", List.of(
                new Setting.Choice("HUD layout", "Focus groups active trackers. Classic uses your original placements.",
                        List.of("Focus", "Classic"), () -> HudFocus.enabled ? "Focus" : "Classic", v -> HudFocus.enabled = v.equals("Focus")),
                new Setting.Toggle("Keep details open", "Keep totals and secondary trackers expanded in Focus.",
                        () -> HudFocus.expanded, v -> HudFocus.expanded = v),
                new Setting.Slider("Tracker background", "Opacity of Focus cards.", 0, 100, 1,
                        () -> HudFocus.opacity, v -> HudFocus.opacity = (int) v, "%"),
                new Setting.Toggle("Open on Playing", "Start on the activity and quick controls when using Pages.", () -> Starlight.home, v -> Starlight.home = v),
                new Setting.Toggle("Interface motion", "Smooth switches, scrolling and star particles.", () -> Starlight.motion, Starlight::setMotion),
                new Setting.Toggle("Interface sounds", "Menu and star pickup chimes. Follows Notifications.", () -> Starlight.sound, v -> Starlight.sound = v),
                new Setting.Choice("Menu style", "Pages: one module at a time. Dropdown: every category as a column.",
                        Theme.MENU_STYLES, Theme::menuStyle, Theme::menuStyle),
                // Your name at the foot of the menu used to open this, which nobody could have guessed.
                new Setting.Action("Nickname", "Change how your own name looks to you.", "Edit",
                        () -> com.endsight.custom.CustomizeScreen.openName(net.minecraft.client.Minecraft.getInstance().screen)),
                new Setting.Choice("Theme", "Shared by both menus and your readouts.", Theme.palettes().stream().map(Palette::name).toList(),
                        () -> Theme.palette().name(), name -> Theme.palettes().stream().filter(p -> p.name().equals(name)).findFirst().ifPresent(Theme::set)),
                new Setting.Slider("Menu opacity", "How much of the game shows through.", 60, 100, 2,
                        () -> Theme.panelOpacity() * 100, value -> Theme.panelOpacity((float) value / 100f), "%")));
    }
    private final Module keybinds = Module.group("ui.keybinds", "Keybinds", "Click a key to set it, right-click to clear it.", "Keybinds",
            List.of(new Setting.Binds("Keybinds", this::binds)));
    private List<Setting.Bind> bindList;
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
        reading=expandedId!=null;
    }

    /** The menu opened on what you are doing right now. */
    public static EndsightScreen playing(ModuleRegistry registry) {
        EndsightScreen screen = new EndsightScreen("Endsight", registry);
        screen.category(PLAYING);
        screen.reading = false;
        return screen;
    }

    @Override
    public void removed() {
        views.put(registry, new ViewState(category, query, scroll, expandedId));
        registry.browserView(playing() || keys() ? features == null ? ModuleRegistry.FAVORITES : features.category() : category);
        if (editor != null) editor.cancelInteractions();
        super.removed();
    }

    private List<Setting.Bind> binds() {
        if (bindList != null) return bindList;
        List<Setting.Bind> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        out.add(new Setting.Bind(Keybinds.OPEN_MENU, "Open menu", "", "Menu"));
        out.add(new Setting.Bind(HudFocus.DETAILS, "Hold for HUD details", "Focus layout", "Menu"));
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
            if (Keybinds.get(id) != Keybinds.NONE && seen.add(id)) out.add(new Setting.Bind(id, module.title(), "", shelf(module)));
        }
        // Those came last, so they go back beside the rest of their category, not under a second heading.
        List<String> order = new ArrayList<>(registry.categories());
        order.addFirst("Menu");
        out.sort(java.util.Comparator.comparingInt(bind -> { int at = order.indexOf(bind.group()); return at < 0 ? order.size() : at; }));
        bindList = List.copyOf(out);
        return bindList;
    }

    /** The category this menu shows a feature under. The feature's own is the one it had before any regrouping. */
    private String shelf(Module module) {
        for (Map.Entry<String, List<Module>> group : registry.grouped(null, "").entrySet())
            for (Module shown : group.getValue()) if (shown.id().equals(module.id())) return group.getKey();
        return module.category();
    }

    private Screen parent;
    private final boolean openedAsDropdown = Theme.dropdown();
    private final Anim listMotion = new Anim(), detailMotion = new Anim(), pageMotion = new Anim();
    /** The selection slides to where you clicked: which row, which tab, which header tab. */
    private final Anim railMark = new Anim(), listMark = new Anim(), tabX = new Anim(), tabW = new Anim(), navX = new Anim(), navW = new Anim();
    private final Map<String, Anim> switches = new HashMap<>();
    private final List<Hit> targets = new ArrayList<>();
    private record Hit(int x,int y,int w,int h,Runnable left,Runnable right) {}
    private List<Module> list = List.of();
    /** A caption above the row at that index: "Right now", "Pinned", or a category in the full list. */
    private final Map<Integer, String> captions = new HashMap<>();
    private int[] tops = {0};
    private int listEnd;
    /** Read on opening, so a fight ending cannot move a switch from under a click. */
    private final String activity = HudFocus.current();
    private List<FeatureTabs.Part> tabs = List.of();
    private Module selected, page;
    private SettingsScreen editor;
    private int tab, left, top, w, h, rail, listW, start, bottom, paneX, paneW, paneTop, paneBottom;
    private int listMax, navMax, navScroll, detailMax, detailScroll, ticks, mx, my, barGrab = -1;
    private String binding, before, tooltip, fieldQuery = "";
    private int tooltipX, tooltipY;
    private Object listShown, tabShown;
    private int beforeScroll,beforeTab;
    private boolean restoring;
    private static final int HEADER = 34, PITCH = 27, ROW = 24, PREVIEW_MAX = 56;
    private static final float SLIDE_MS = 180f;
    private final Draw.Caret caret = new Draw.Caret();
    private boolean railGone = true;
    private boolean reading, keyboard, type, compact, suppress;
    private Chrome c;

    EndsightScreen returnTo(Screen screen) { parent=screen; return this; }
    EndsightScreen shortcuts() { return detail(keybinds, null); }

    EndsightScreen detail(Module m, Screen back) {
        parent = back;
        category = m.id().equals(appearance.id()) ? APPEARANCE : m.id().equals(keybinds.id()) ? KEYBINDS : m.category();
        query = "";
        choose(m.id(), true);
        return this;
    }

    @Override protected void init() {
        if (editor != null) editor.init(width,height);
    }

    @Override public void tick() {
        if (Theme.dropdown() != openedAsDropdown) {
            minecraft.setScreen(Theme.dropdown() ? new DropdownScreen(registry) : new EndsightScreen(brand,registry));
            return;
        }
        suppress=false;
        if (editor!=null) editor.tick();
        if (++ticks % 20 == 0) bindList=null;
        if (ticks%10==0 && !query.isBlank() && (editor==null || !editor.capturesKeyboard())) registry.invalidateSearch();
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void extractBackground(GuiGraphicsExtractor g,int x,int y,float dt) {}

    private boolean keys() { return KEYBINDS.equals(category); }
    private boolean prefs() { return APPEARANCE.equals(category); }
    private boolean playing() { return PLAYING.equals(category); }

    private void choose(String id, boolean show) {
        expandedId=id;
        reading=show;
        type=false;
        binding=null;
        tab=0;
        if (editor!=null) editor.cancelInteractions();
        editor=null;
        page=null;
        selected=null;
        detailScroll=0;
        detailMotion.set(0);
        pageMotion.set(keyboard?1:0);
    }
    private void category(String id) {
        if (!playing() && !keys()) features=new ViewState(category,"",scroll,expandedId);
        category=id;
        query="";
        scroll=0;
        listMotion.set(0);
        choose(null, keys() || prefs());
    }
    /** Back to where Features was left. Already there, it lists every feature. */
    private void showFeatures() {
        if (!playing() && !keys() || features==null) { category(playing() || keys() ? ModuleRegistry.FAVORITES : null); return; }
        ViewState at=features;
        category(at.category());
        choose(at.expanded(), prefs());
        scroll=at.scroll();
        listMotion.set(scroll);
    }
    private void find(String text) {
        if (query.isEmpty() && !text.isEmpty()) { before=expandedId; beforeScroll=scroll; beforeTab=tab; }
        restoring=text.isEmpty();
        query=text;
        scroll=query.isEmpty()?beforeScroll:0;
        listMotion.set(scroll);
        choose(query.isEmpty()?before:null,keys()||prefs()&&query.isEmpty());
        type=true;
    }

    /** The features for an activity, the one you would reach for first at the top. */
    private static List<String> related(String activity) {
        return switch (activity) {
            case "Starfall" -> List.of("tracker.starfall");
            case "Mining" -> List.of("page.miningTracking", "storage.forge");
            case "Dungeons" -> List.of("dungeon.map", "dungeon.session", "page.roomPuzzles", "dungeon.keys", "dungeon.doors",
                    "dungeon.roomGlow", "dungeon.bloodRoom", "dungeon.livid", "dungeon.terminals");
            case "Slayer" -> List.of("slayer.boss", "page.slayerTracking", "page.spawnMarkers", "dragon.bossdrops");
            case "Dragons" -> List.of("page.dragonTools", "dragon.bossdrops", "page.bossIndicators", "dragon.loot");
            case "Zealots" -> List.of("zealot.tracker", "page.dragonTools", "dragon.loot");
            case "Goop" -> List.of("page.goop");
            case "Caches" -> List.of("tracker.caches");
            default -> List.of();
        };
    }
    private void group(List<Module> into, String name, List<Module> modules) {
        if (modules.isEmpty()) return;
        captions.put(into.size(), name);
        into.addAll(modules);
    }
    private List<Module> byId(List<String> ids) {
        List<Module> all=registry.grouped(null,"").values().stream().flatMap(List::stream).toList();
        return ids.stream().flatMap(id->all.stream().filter(m->m.id().equals(id))).toList();
    }

    private void resolve() {
        List<Module> found = new ArrayList<>();
        captions.clear();
        if (keys()) found.add(keybinds);
        else if (prefs() && query.isBlank()) found.add(appearance);
        else if (playing() && query.isBlank()) {
            group(found,"Right now",byId(related(activity)));
            List<Module> pins=new ArrayList<>(registry.favorites().values().stream().flatMap(List::stream).toList());
            pins.removeAll(found);
            group(found,"Pinned",pins);
            if (found.isEmpty()) group(found,"Start here",byId(List.of("tracker.starfall","page.miningTracking","dungeon.map")));
        } else {
            boolean pinned=ModuleRegistry.FAVORITES.equals(category) && query.isBlank();
            var groups = pinned ? registry.favorites() : registry.grouped(query.isBlank()?category:null,query);
            if (category==null && query.isBlank()) groups.forEach((name,modules)->group(found,name,modules));
            else for (List<Module> modules : groups.values()) found.addAll(modules);
            if (!query.isBlank()) {
                if (appearance.matches(query)) found.add(appearance);
                found.sort(java.util.Comparator.comparingInt(m->SettingsSearch.matches(query,m.title())?0:1));
            }
        }
        list=found;
        tops=new int[list.size()+1];
        for (int i=0,y=0;i<=list.size();i++) {
            if (captions.containsKey(i)) y+=i==0?18:24;
            tops[i]=y;
            y+=PITCH;
        }
        listEnd=list.isEmpty()?0:tops[list.size()-1]+PITCH;
        Module next=null;
        for (Module m:list) if (m.id().equals(expandedId)) { next=m; break; }
        if (next==null && !list.isEmpty()) next=list.getFirst();
        // A search drops the selection first, so finding nothing leaves it null both before and
        // after. Without the second half the old page's tabs outlived it and the menu crashed.
        if (next!=selected || next==null && !tabs.isEmpty()) {
            selected=next;
            expandedId=next==null?null:next.id();
            tabs=next!=null && next.hasSettings() ? FeatureTabs.forPage(next):List.of();
            tab=restoring?Math.min(beforeTab,Math.max(0,tabs.size()-1)):0;
            restoring=false;
            // A page whose name you typed opens whole. Only a setting you searched for narrows it.
            fieldQuery=next==null || !keys() && SettingsSearch.matchingLabels(next,query).isEmpty() ? "" : query;
            if (next!=null && scroll==0) {
                scroll=Math.max(0,tops[list.indexOf(next)]-PITCH*3);
                listMotion.set(scroll);
            }
        }
        Module target = tabs.isEmpty()? null : fieldQuery.isEmpty()?tabs.get(tab).page():selected;
        if (target!=page) {
            if (editor!=null) editor.cancelInteractions();
            page=target;
            editor=page==null?null:SettingsScreen.embedded(this, brand, page);
            if (editor!=null && !selected.id().startsWith("page.")) editor.headerKey=Keybinds.moduleId(selected);
            if (editor!=null) editor.init(width,height);
            detailScroll=0;
            detailMotion.set(0);
        }
    }
    private boolean over(int x,int y,int width,int height) {
        return mx>=x && mx<x+width && my>=y && my<y+height;
    }
    private void hit(int x,int y,int w,int h,Runnable action) {
        targets.add(new Hit(x,y,w,h,action,null));
    }
    private void tip(String text, int x, int y) { tooltip=text; tooltipX=x; tooltipY=y; }
    private float slide(Anim mark, float to, boolean fresh) {
        if (fresh || keyboard) mark.set(to);
        return mark.glide(to,SLIDE_MS);
    }
    /** One header tab. Returns where the next one starts. */
    private int nav(int x,String label,boolean active,Runnable run) {
        int width=font.width(label);
        boolean hover=over(x-9,top,width+18,HEADER);
        c.t(x,top+13,label,active?c.ink:hover?c.blend(c.quiet,c.ink,.7f):c.quiet);
        if (active) {
            float nx=slide(navX,x,false), nw=slide(navW,width,false);
            c.r(Math.round(nx),top+HEADER-2,Math.round(nw),2,c.a);
        }
        hit(x-9,top,width+18,HEADER,run);
        return x+width+(compact?16:22);
    }
    private void header() {
        int right=left+w;
        Draw.roundedRect(c.g,left-3,top+3,w+6,h+3,7,0x59000000);
        Draw.roundedRect(c.g,left,top,w,h,5,Theme.menu());
        c.r(left+1,top+HEADER,w-2,1,Theme.surface());
        int x=left+14;
        if (!compact) {
            Starlight.eye(c.g,left+21,top+17,mx,my);
            c.t(left+39,top+13,"§l"+brand,c.ink);
            x=left+Math.max(rail,112)+15;
        }
        x=nav(x,"Playing",playing(),()->category(PLAYING));
        x=nav(x,"Features",!keys()&&!playing(),this::showFeatures);
        x=nav(x,"Keys",keys(),()->category(KEYBINDS));

        int close=right-27;
        boolean out=over(close,top+7,20,20);
        if (out) Draw.roundedRect(c.g,close,top+7,20,20,3,Theme.surface());
        c.mid(close+10,top+13,parent==null?"×":"‹",out?c.ink:c.quiet);
        hit(close-2,top,right-close+2,HEADER,this::onClose);

        int edit=font.width("Edit HUD")+16, ex=close-8-edit;
        c.g.nextStratum();
        button(ex,top+8,edit,"Edit HUD",com.endsight.hud.HudPlacementScreen::open);

        int search=Math.max(x-6,ex-8-150), sw=ex-8-search;
        if (sw<44) return;
        boolean lit=type || over(search,top+8,sw,18);
        Draw.roundedOutline(c.g,search,top+8,sw,18,3,type?c.a:lit?Theme.hover():c.line,Theme.input());
        String hint=sw<96?"Search":"Type to search";
        // The end of a long search is what you are typing, so that is the end that stays in view.
        String shown=query;
        while (font.width(shown)>sw-26) shown=shown.substring(shown.offsetByCodePoints(0,1));
        c.t(search+8,top+13,query.isEmpty()&&!type?hint:shown,query.isEmpty()?c.quiet:c.ink);
        if (type && caret.on(query,query.length())) c.r(search+8+font.width(shown),top+12,1,10,c.ink);
        if (!query.isEmpty()) c.mid(right-(right-(search+sw))-9,top+13,"×",over(search+sw-18,top+8,18,18)?c.ink:c.quiet);
        hit(search,top+8,sw,18,()->{ if (mx>=search+sw-18 && !query.isEmpty()) find(""); type=true; });
    }
    private void button(int x,int y,int width,String label,Runnable run) {
        Draw.roundedRect(c.g,x,y,width,18,3,over(x,y,width,18)?Theme.hover():Theme.control());
        c.mid(x+width/2,y+5,label,c.ink);
        hit(x,y,width,18,run);
    }
    /** The one highlight for "you are here": the accent, low, with a bar on its leading edge. */
    private void mark(int x,int y,int width) {
        Draw.roundedRect(c.g,x,y,width,ROW,3,c.blend(Theme.base(),c.a,.22f));
        c.r(x,y+4,2,ROW-8,c.a);
    }
    private net.minecraft.world.item.Item icon(String name) {
        return switch(name) {
            case ModuleRegistry.FAVORITES -> Items.NETHER_STAR;
            case "Slayers" -> Items.IRON_SWORD;
            case "The End" -> Items.ENDER_PEARL;
            case "Dungeons" -> Items.BONE;
            case "Mining" -> Items.GOLDEN_PICKAXE;
            case "Inventory" -> Items.BUNDLE;
            case "Alerts" -> Items.BELL;
            case "Visuals" -> Items.SPYGLASS;
            case APPEARANCE -> Items.AMETHYST_SHARD;
            case "General" -> Items.COMPARATOR;
            default -> Items.BOOK;
        };
    }
    private void category(int x,int y,String id,int pitch,int from,int to) {
        String title=id.equals(ModuleRegistry.FAVORITES)?"Pinned":id.equals(APPEARANCE)?"Interface":id;
        boolean active=id.equals(category) && query.isBlank(), hover=over(x,Math.max(y,from),rail,Math.min(y+pitch,to)-Math.max(y,from));
        if (hover && !active) Draw.roundedRect(c.g,x+6,y,rail-13,ROW,3,Theme.surface());
        c.item(x+13,y+4,icon(id));
        c.t(x+36,y+8,Draw.fit(font,title,rail-44),active||hover?c.ink:c.blend(c.quiet,c.ink,.25f));
        hit(x,Math.max(y,from),rail,Math.min(y+pitch,to)-Math.max(y,from),()->category(id));
    }
    private void rail() {
        if (rail==0) return;
        int x=left+1, foot=bottom-ROW-7;
        Draw.roundedRect(c.g,x,start,rail-1,bottom-start,4,Theme.hair(),false,false,true,false);
        c.r(left+rail,start,1,bottom-start,Theme.surface());
        var cats=new ArrayList<>(registry.categories());
        cats.addFirst(ModuleRegistry.FAVORITES);
        int pitch=Math.clamp((foot-start-10)/cats.size(),ROW+1,PITCH);
        navMax=Math.max(0,cats.size()*pitch+10-(foot-start));
        int y=start+7-(navScroll=Math.clamp(navScroll,0,navMax));
        int at=query.isBlank()?cats.indexOf(category):-1;
        c.g.enableScissor(x,start,x+rail,foot);
        if (at>=0) mark(x+6,Math.round(slide(railMark,at*pitch,railGone))+y,rail-13);
        railGone=at<0;
        c.g.nextStratum();
        for (String id:cats) {
            if (y+pitch>start && y<foot) category(x,y,id,pitch,start,foot);
            y+=pitch;
        }
        c.g.disableScissor();
        if (prefs() && query.isBlank()) mark(x+6,foot,rail-13);
        c.g.nextStratum();
        category(x,foot,APPEARANCE,ROW,foot,bottom);
    }
    private void cycle(int direction) {
        List<String> cats=new ArrayList<>(registry.categories());
        cats.addFirst(ModuleRegistry.FAVORITES);
        cats.addFirst(null);
        cats.add(APPEARANCE);
        category(cats.get(Math.floorMod(cats.indexOf(category)+direction,cats.size())));
    }
    private void browser() {
        if (listW==0) return;
        int x=left+rail+1, from=start;
        c.r(x+listW-1,start,1,bottom-start,Theme.surface());
        if (rail==0) {
            String name=!query.isBlank()?"Matches":category==null?"All features":playing()?"Playing":ModuleRegistry.FAVORITES.equals(category)?"Pinned":category;
            c.mid(x+listW/2,start+9,"‹    "+name+"    ›",c.ink);
            hit(x,start,listW,26,()->cycle(mx<x+listW/2?-1:1));
            from+=24;
        }
        int head=from+7;
        listMax=Math.max(0,listEnd+12-(bottom-from));
        scroll=Math.clamp(scroll,0,listMax);
        int offset=head-Math.round(listMotion.glide(scroll,Theme.MENU_SCROLL_MS));
        c.g.enableScissor(x,from,x+listW,bottom);
        int at=list.indexOf(selected);
        // A new list has nothing to slide from. Rows are the same rows, so compare what is listed.
        Object shown=category+"|"+query;
        if (at>=0) mark(x+6,Math.round(slide(listMark,tops[at],!shown.equals(listShown)))+offset,listW-13);
        listShown=shown;
        c.g.nextStratum();
        for (int i=0;i<list.size();i++) {
            Module m=list.get(i);
            int y=offset+tops[i];
            String caption=captions.get(i);
            if (caption!=null && y>from && y-16<bottom) c.t(x+16,y-12,caption,c.quiet);
            if (y+PITCH<=from || y>=bottom) continue;
            boolean active=m==selected, on=!m.togglable() || m.isEnabled();
            int row=Math.max(from,y), rh=Math.min(bottom,y+PITCH)-row;
            boolean hover=over(x,row,listW-1,rh);
            if (hover && !active) Draw.roundedRect(c.g,x+6,y,listW-13,ROW,3,Theme.surface());
            boolean pinned=registry.favorite(m.id());
            int room=listW-32-(m.togglable()?30:0)-(pinned?14:0);
            String title=Draw.fit(font,m==appearance?"Interface":m.title(),room);
            c.t(x+16,y+8,title,active||hover?c.ink:on?c.blend(c.quiet,c.ink,.6f):c.blend(Theme.dim(),c.quiet,.7f));
            if (pinned) pin(x+16+font.width(title)+9,y+11,Starlight.GOLD);
            targets.add(new Hit(x,row,listW,rh,()->choose(m.id(),true),()->{ if (m!=appearance) registry.toggleFavorite(m.id()); }));
            if (m.togglable()) {
                Draw.toggle(c.g,x+listW-35,y+7,thumb(m),!flippedInPane);
                hit(x+listW-41,row,32,rh,()->{ flippedInPane=false; flip(m); });
            }
        }
        if (list.isEmpty()) c.t(x+16,from+15,!query.isBlank()?"No matches":"No pins yet",c.quiet);
        c.g.disableScissor();
        if (listMax>0) Draw.scrollbar(c.g,x+listW-5,from+2,bottom-from-4,listMax,listMotion.value(),0);
    }
    /** The open feature's switch is on screen twice, in the list and on its page. The clicked one sparks. */
    private boolean flippedInPane;
    private Anim thumb(Module m) {
        Anim state=switches.computeIfAbsent(m.id(),k->new Anim());
        state.switchValue(m.isEnabled(),keyboard);
        return state;
    }
    private void flip(Module m) {
        m.toggle();
        // The switch and the page beside it should be about the same feature.
        if (m!=selected && !compact) choose(m.id(),true);
    }
    private void pin(int x,int y,int color) {
        c.r(x-3,y,7,1,Draw.alpha(color,.8f));
        c.r(x,y-3,1,7,Draw.alpha(color,.8f));
        c.r(x-1,y-1,3,3,color);
    }

    private String layer() {
        if (selected==null) return "";
        String name=tabs.isEmpty()?"":tabs.get(tab).name();
        return switch(selected.id()) {
            case "page.miningTracking" -> name.equals("Powder")?"mining.powder":name.equals("Drill")?"mining.fuel":"mining.session";
            case "page.playerHud" -> name.equals("Stats")?"hud.stats":name.equals("Cooldowns")?"cooldown.abilities":"hud.armor";
            case "page.previews" -> name.equals("Inventory")?"hud.inventoryPreview":"";
            case "slayer.boss" -> "slayer.voidgloom";
            case "page.slayerTracking" -> name.equals("Profit")?"slayer.profit":"slayer.timer";
            case "page.dragonTools" -> "dragon.timer";
            case "page.bossIndicators" -> "dragon.protector";
            case "storage.forge" -> "storage.forge.timer";
            case "page.goop" -> name.equals("Farming")?"tracker.goopFarm":name.equals("Loot")?"tracker.goop":"goop.timer";
            default -> selected.id();
        };
    }
    /** The readout at the size it has in game, or null when that is too big for one row. */
    private int[] fits(String id,int width) {
        var renderer=com.endsight.hud.HudLayout.renderer(id);
        if (renderer==null) return null;
        int[] size=renderer.draw(null,font,0,0,true);
        float scale=com.endsight.hud.HudLayout.scale(id);
        int pw=Math.round(size[0]*scale), ph=Math.round(size[1]*scale);
        return pw<=0 || ph<=0 || ph>PREVIEW_MAX || pw>width-font.width("On your screen")-14 ? null : new int[]{pw,ph};
    }
    /**
     * It used to sit in a black box that took a third of the page, with tall trackers shrunk until
     * nothing on them could be read. Now it is one more row, real size, and one that does not fit
     * is left to Edit HUD, which shows it where it belongs.
     */
    private void preview(String id,int[] size,int x,int right,int y) {
        c.t(x,y+6,"On your screen",c.ink);
        c.t(x,y+18,"Live preview",c.quiet);
        var renderer=com.endsight.hud.HudLayout.renderer(id);
        float scale=com.endsight.hud.HudLayout.scale(id);
        c.g.nextStratum();
        c.g.pose().pushMatrix();
        try {
            c.g.pose().translate((float)(right-size[0]),(float)(y+Math.max(4,(32-size[1])/2)));
            c.g.pose().scale(scale,scale);
            renderer.draw(c.g,font,0,0,true);
        } finally { c.g.pose().popMatrix(); }
    }

    /** What a button along the bottom says. The row it came from had a name and a verb; here one of them has to do. */
    private static String caption(Setting.Action action) {
        return switch (action.label()) {
            case "Session", "Reset Session" -> "Reset session";
            case "Relearn Rates" -> "Relearn rates";
            case "Reposition preview" -> "Move preview";
            case "Slayer drop prices" -> "Drop prices";
            default -> action.label();
        };
    }
    private static boolean moves(Setting.Action action) {
        return action.label().equals("Position") || action.label().equals("Position and size");
    }
    /** This page's buttons: its own, then Move HUD once if it has something on screen. */
    private List<Setting.Action> actions(String layer) {
        List<Setting.Action> out=new ArrayList<>();
        if (!fieldQuery.isBlank()) return out;
        if (page!=null) for (Setting s:page.settings()) if (s instanceof Setting.Action a && !moves(a)) out.add(a);
        if (com.endsight.hud.HudLayout.renderer(layer)!=null) out.add(new Setting.Action("Move HUD","Drag it where you want it. Scroll to resize.","Move",
                ()->minecraft.setScreen(new com.endsight.hud.HudPlacementScreen(this,layer))));
        return out;
    }

    private void panel() {
        if (paneW<=0) return;
        int x=paneX+16,right=paneX+paneW-16,y=start+13;
        if (selected==null) {
            c.mid(paneX+paneW/2,start+58,!query.isBlank()?"Try another word":"Open a feature and click its star to pin it",c.quiet);
            return;
        }
        if (compact) {
            c.t(paneX+6,y,"‹",c.ink);
            hit(paneX,y-10,20,28,()->{ reading=false; if (keys()||prefs()) showFeatures(); });
        }
        Module m=selected;
        int end=right;
        if (m.togglable()) {
            Draw.toggle(c.g,right-20,y+4,thumb(m),flippedInPane || listW==0);
            hit(right-26,y-4,32,26,()->{ flippedInPane=true; m.toggle(); });
            end-=32;
            String id=Keybinds.moduleId(m);
            if (!m.id().startsWith("page.") && (Keybinds.worthAKey(id) || id.equals(binding))) {
                int px=end-Keybinds.CHIP_W;
                Keybinds.chip(c.g,font,id,px,y+1,over(px,y,40,18)?1:0,id.equals(binding));
                targets.add(new Hit(px,y,40,18,()->binding=id,()->Keybinds.clear(id)));
                end-=Keybinds.CHIP_W+10;
            }
        }
        if (m!=keybinds && m!=appearance) {
            boolean pinned=registry.favorite(m.id()), hover=over(end-15,y-2,18,22);
            pin(end-6,y+9,pinned?Starlight.GOLD:hover?c.ink:c.blend(Theme.dim(),c.quiet,.6f));
            hit(end-15,y-2,18,22,()->registry.toggleFavorite(m.id()));
            if (hover) tip(pinned?"Unpin":"Pin",end-6,y-18);
            end-=22;
        }
        c.t(x,y,Draw.fit(font,"§l"+(m==appearance?"Interface":m.title()),end-x),c.ink);
        boolean listening=binding!=null || editor!=null && editor.bindingKey();
        c.t(x,y+13,Draw.fit(font,listening?"Press a key, or Delete to clear it.":m.description(),end-x),listening?c.ink:c.quiet);
        y+=30;
        if (tabs.size()>1 && fieldQuery.isBlank()) {
            int tx=x, gap=18;
            int names=0;
            for (FeatureTabs.Part part:tabs) names+=font.width(part.name());
            // Four tabs on a small window: closer together beats running off the page.
            gap=Math.clamp((right-x-names)/Math.max(1,tabs.size()-1),7,18);
            c.r(x,y+18,right-x,1,Theme.surface());
            for (int i=0;i<tabs.size();i++) {
                int j=i;
                String name=tabs.get(i).name();
                int n=font.width(name);
                boolean active=i==tab;
                c.t(tx,y+4,name,active?c.ink:over(tx-gap/2,y-3,n+gap,22)?c.blend(c.quiet,c.ink,.7f):c.quiet);
                if (active) {
                    boolean fresh=tabShown!=selected;
                    float ax=slide(tabX,tx-x,fresh), aw=slide(tabW,n,fresh);
                    c.r(x+Math.round(ax),y+17,Math.round(aw),2,c.a);
                    tabShown=selected;
                }
                hit(tx-gap/2,y-3,n+gap,22,()->{tab=j; pageMotion.set(keyboard?1:0);});
                tx+=n+gap;
            }
            y+=23;
        } else {
            if (editor!=null && !fieldQuery.isBlank() && !keys()) {
                c.t(x,y+4,Draw.fit(font,"Matching settings",right-x-72),c.quiet);
                boolean all=over(right-61,y-3,66,22);
                c.rt(right,y+4,"Show all",all?c.ink:c.blend(c.quiet,c.ink,.6f));
                hit(right-61,y-3,66,22,()->fieldQuery="");
                y+=18;
            } else y+=2;
            c.r(x,y,right-x,1,Theme.surface());
            y+=5;
        }

        String id=layer();
        List<Setting.Action> actions=actions(id);
        paneBottom=bottom-6;
        if (!actions.isEmpty()) paneBottom=strip(actions,x,right);
        if (editor==null) return;
        editor.strip(actions);

        if (m==appearance && !tabs.isEmpty() && tabs.get(tab).name().equals("Theme") && fieldQuery.isEmpty()) {
            int tx=x;
            y+=3;
            for (Palette p:Theme.palettes()) {
                boolean hover=over(tx,y,20,20), now=p==Theme.palette();
                if (now || hover) Draw.roundedRect(c.g,tx,y,20,20,5,now?c.ink:Theme.hover());
                if (now) Draw.roundedRect(c.g,tx+1,y+1,18,18,4,Theme.base());
                Draw.roundedRect(c.g,tx+3,y+3,14,14,3,p.accentColor());
                hit(tx,y,20,20,()->Theme.set(p));
                if (hover) tip(p.name(),tx+10,y-17);
                tx+=24;
            }
            y+=25;
        }
        paneTop=y;
        int dh=paneBottom-paneTop;
        if (dh<=0) return;
        int ew=paneW-8, rows=editor.embeddedHeight(ew,fieldQuery);
        int[] size=fieldQuery.isBlank() ? fits(id,right-x) : null;
        int full=rows+(size==null?0:Math.max(32,size[1]+8)+4);
        detailMax=Math.max(0,full-dh);
        detailScroll=Math.clamp(detailScroll,0,detailMax);
        float offset=detailMotion.glide(detailScroll,Theme.MENU_SCROLL_MS);
        int shift=Math.round(Theme.DETAIL_OFFSET*(1-pageMotion.glide(1,Theme.DETAIL_IN_MS)));
        int at=paneTop+shift-Math.round(offset);
        editor.embeddedBounds(paneX+4,at,ew,paneTop,paneBottom,fieldQuery);
        editor.embeddedPopupBounds(left+4,start,left+w-4,bottom);
        editor.renderEmbedded(c.g,mx,my);
        // Only a small window cuts one short, and then hovering it is the way to read the rest.
        if (tooltip==null && editor.cut!=null) tip(editor.cut,mx,Math.max(paneTop,editor.cutY-17));
        if (size!=null && at+rows<paneBottom && at+full>paneTop) {
            c.g.enableScissor(paneX,paneTop,paneX+paneW,paneBottom);
            try { preview(id,size,x,right,at+rows); } finally { c.g.disableScissor(); }
        }
        if (detailMax>0) Draw.scrollbar(c.g,paneX+paneW-6,paneTop,dh,detailMax,offset,over(paneX+paneW-9,paneTop,9,dh)?1:0);
    }

    /** The page's buttons along the bottom, wrapped if a small window needs it. Returns where the settings must stop. */
    private int strip(List<Setting.Action> actions,int x,int right) {
        int lines=1, tx=x;
        for (Setting.Action a:actions) {
            int width=font.width(caption(a))+16;
            if (tx>x && tx+width>right) { lines++; tx=x; }
            tx+=width+6;
        }
        int edge=bottom-12-lines*22;
        c.r(x,edge,right-x,1,Theme.surface());
        int focus=editor==null?-1:editor.stripFocus(), y=edge+8;
        tx=x;
        for (int i=0;i<actions.size();i++) {
            Setting.Action a=actions.get(i);
            String label=caption(a);
            int width=font.width(label)+16;
            if (tx>x && tx+width>right) { y+=22; tx=x; }
            if (i==focus) Draw.roundedRect(c.g,tx-1,y-1,width+2,20,4,c.a);
            button(tx,y,width,label,()->{ if (editor!=null) editor.press(a); else ControlSheet.run(selected,a); });
            if (over(tx,y,width,18) && !a.description().isBlank()) tip(a.description(),tx+width/2,y-19);
            tx+=width+6;
        }
        return edge-3;
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int x,int y,float dt) {
        c=new Chrome(g,font);
        mx=x; my=y;
        targets.clear();
        tooltip=null;
        resolve();
        w=Math.min(704,width-12);
        h=Math.min(388,height-12);
        left=(width-w)/2; top=(height-h)/2;
        start=top+HEADER+1; bottom=top+h-1;
        compact=w<469;
        rail=w>=604?119:0;
        // A search from Interface lists what it found, so only a page on its own takes the full width.
        listW=keys()||prefs()&&query.isBlank()||compact&&reading ? 0 : compact?w-2:Math.min(186,(w-rail)/3);
        paneX=left+rail+listW+1;
        paneW=w-rail-listW-2;
        c.r(0,0,width,height,Theme.scrim());
        header();
        rail();
        browser();
        panel();
        g.nextStratum();
        Draw.roundedRing(g,left,top,w,h,5,c.line);
        if (tooltip!=null) {
            int tw=Math.min(width-8,font.width(tooltip)+14), tx=Math.clamp(tooltipX-tw/2,3,width-tw-3);
            g.nextStratum();
            Draw.roundedOutline(g,tx,tooltipY,tw,17,3,Theme.hover(),Theme.bg());
            c.t(tx+7,tooltipY+5,Draw.fit(font,tooltip,tw-12),c.ink);
        }
        if (editor!=null && paneW>0) editor.renderEmbeddedOverlay(g,mx,my);
    }

    private boolean editing() { return paneW>0 && editor!=null; }
    private void jump(int v) { detailScroll=Math.clamp(v,0,detailMax); detailMotion.set(detailScroll); }
    @Override public boolean mouseClicked(MouseButtonEvent e,boolean dbl) {
        mx=(int)e.x(); my=(int)e.y(); keyboard=false;
        if (binding!=null && e.button()>=2) { ControlSheet.bind(binding,Keybinds.mouse(e.button())); binding=null; return true; }
        binding=null;
        type=false;
        if (editing() && detailMax>0 && over(paneX+paneW-9,paneTop,9,paneBottom-paneTop) && e.button()==0) {
            int dh=paneBottom-paneTop;
            int thumb=Draw.scrollThumb(dh,detailMax);
            int sy=Draw.scrollbar(null,paneX+paneW-6,paneTop,dh,detailMax,detailMotion.value(),0);
            barGrab=my>=sy && my<sy+thumb?my-sy:thumb/2;
            jump(Draw.scrollFromThumb(paneTop,dh,detailMax,my,barGrab));
            return true;
        }
        if (editing() && editor.mouseClicked(e,dbl)) {
            registry.invalidateSearch();
            if (editor.capturesKeyboard()) {
                detailMax=Math.max(0,editor.embeddedHeight(paneW-8,fieldQuery)-paneBottom+paneTop);
                int y=editor.focusedCommandBottom();
                if (y>paneBottom) jump(detailScroll+y-paneBottom);
            }
            return true;
        }
        for (Hit target:targets.reversed()) if (over(target.x,target.y,target.w,target.h)) {
            Runnable action=e.button()==0?target.left:e.button()==1?target.right:null;
            if (action!=null) action.run();
            return true;
        }
        return false;
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double x,double y) {
        if (barGrab>=0) { jump(Draw.scrollFromThumb(paneTop,paneBottom-paneTop,detailMax,(int)e.y(),barGrab)); return true; }
        return editing() && editor.mouseDragged(e,x,y);
    }
    @Override public boolean mouseReleased(MouseButtonEvent e) {
        barGrab=-1;
        return editing() && editor.mouseReleased(e);
    }
    public void scrollBy(int amount) { detailScroll=Math.clamp(detailScroll+amount,0,detailMax); }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        int amount=(int)Math.round(-dy*32);
        if (x<left+rail) navScroll=Math.clamp(navScroll+amount,0,navMax);
        else if (x<paneX) scroll=Math.clamp(scroll+amount,0,listMax);
        else scrollBy(amount);
        return true;
    }
    @Override public boolean charTyped(CharacterEvent e) {
        if (suppress) { suppress=false; return true; }
        if (editing() && editor.capturesKeyboard() && editor.charTyped(e)) return true;
        if (binding==null && e.isAllowedChatCharacter() && query.length()<100) {
            if (!type && e.codepointAsString().equals("/")) { type=true; return true; }
            find(query+e.codepointAsString());
            return true;
        }
        return false;
    }
    @Override public boolean keyPressed(KeyEvent e) {
        keyboard=true;
        int k=e.key();
        if (binding!=null) {
            ControlSheet.bind(binding,k); binding=null; suppress=true; return true;
        }
        if (editing() && editor.keyPressed(e)) return true;
        if (k==256) {
            if (!query.isEmpty()) { find(""); type=false; }
            else if (editing() && editor.leaveRows()) return true;
            else if (compact && reading && parent==null) { reading=false; if (prefs()||keys()) showFeatures(); }
            else onClose();
            return true;
        }
        if (k==259 && !query.isEmpty()) { find(query.substring(0,query.offsetByCodePoints(query.length(),-1))); return true; }
        if (k==47 || (k==70 && (e.modifiers()&2)!=0)) { type=true; suppress=true; return true; }
        if (k==266 || k==267) { jump(detailScroll+(k==266?-1:1)*Math.max(36,paneBottom-paneTop-10)); return true; }
        if (k==258 && (e.modifiers()&2)!=0 && tabs.size()>1) {
            tab=Math.floorMod(tab+((e.modifiers()&1)==0?1:-1),tabs.size()); fieldQuery=""; return true;
        }
        if (editing() && (k==258 || editor.rowFocused() && !type)) {
            if (k==32) suppress=true;
            if (editor.navigate(k==32?257:k,(e.modifiers()&1)!=0)) {
                type=false; jump(detailScroll+editor.revealRow()); return true;
            }
        }
        if ((k==264 || k==265) && !list.isEmpty()) {
            int i=Math.floorMod(list.indexOf(selected)+(k==264?1:-1),list.size());
            choose(list.get(i).id(),false);
            scroll=Math.max(0,tops[i]-(bottom-start-48)/2);
            listMotion.set(scroll);
            return true;
        }
        if (k==262 || k==263) { cycle(k==262?1:-1); return true; }
        if (k==257 && selected!=null) {
            reading=true; type=false;
            if (editor!=null) { editor.navigate(258,false); jump(detailScroll+editor.revealRow()); }
            return true;
        }
        return super.keyPressed(e);
    }
}
