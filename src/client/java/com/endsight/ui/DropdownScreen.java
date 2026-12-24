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
    private static final int W = 124, HEAD = 22, ROW = 18, GAP = 8, MARGIN = 10,
            PAD = 8, TOP = 30, SEARCH_W = 180;
    private int HEADER, BODY, ON, EDGE, TEXT, DIM, WHITE;
    private Palette painted;
    private void colours() {
        if (painted == Theme.palette()) return;
        painted = Theme.palette();
        BODY = Theme.bg();
        HEADER = Draw.lerp(Theme.surface(), Theme.accent(), .15f);
        EDGE = Draw.lerp(Theme.surface(), Theme.accent(), .56f);
        ON = Draw.lerp(BODY, Theme.accent(), .13f);
        TEXT = Draw.lerp(Theme.muted(), Theme.text(), .65f);
        DIM = Theme.muted();
        WHITE = Theme.text();
    }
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
                x = Math.max(MARGIN, (width-Math.min(cols,natural.size())*(W+GAP)+GAP)/2) + col * (W + GAP);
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
        int first=hits.size();
        tray(panels);
        List<Hit> floating=new ArrayList<>(hits.subList(first,hits.size()));
        hits.subList(first,hits.size()).clear();
        // Closing a module shrinks the board; a scroll past its new end hid everything.
        int max = Math.max(0, contentBottom - (height - reserved()));
        if (scroll > max) {
            scroll = max;
            layout();
            return;
        }
        // Hits go in drawing order, so the column on top answers the click.
        for (Panel p : panels) hits.addAll(own.get(p.title()));
        hits.addAll(floating);
        tools(null);
    }

    private static int rank(List<String> cats, String title) {
        int i = cats.indexOf(title);
        return i < 0 ? Integer.MAX_VALUE : i;   // the Menu column goes last
    }

    private static final String TRAY = "@tray";
    private Module active;
    private int trayX, trayY, trayW, trayH;
    private List<Setting> quick = List.of();
    private final Map<Object,Anim> switches = new HashMap<>();
    private final Anim slideIn = new Anim();
    private void expand(Module m) {
        boolean closing = open.contains(m.id());
        open.clear();
        if (!closing) open.add(m.id());
        slideIn.set(0);
    }
    private void browse(Module m) {
        minecraft.setScreen(new EndsightScreen("Endsight",registry).detail(m,this));
    }
    private void tools(GuiGraphicsExtractor g) {
        int y=height-25, x=(width-Math.min(width-8,416))/2, size=Math.min(width-8,416)/6;
        Chrome c=g==null?null:new Chrome(g,font);
        String[] labels={"Edit HUD","Keys","Interface","Chat drag","Reset","Pages"};
        Runnable[] runs={HudPlacementScreen::open,()->minecraft.setScreen(new EndsightScreen("Endsight",registry).shortcuts().returnTo(this)),
                ()->browse(EndsightScreen.appearance()),()->com.endsight.hud.ChatHudDrag.enabled(!com.endsight.hud.ChatHudDrag.enabled()),
                this::resetLayout,()->Theme.menuStyle("Pages")};
        for (int i=0;i<labels.length;i++,x+=size) {
            if (c==null) hits.add(new Hit(x,y,size-2,18,TRAY,runs[i],null,null,null,
                    i==4?"Reset column positions":i==3?"Drag HUD layers in chat":""));
            else c.button(x,y,size-2,labels[i],i==3 && com.endsight.hud.ChatHudDrag.enabled()
                    || lastX>=x && lastX<x+size && lastY>=y && lastY<y+18);
        }
    }
    private int reserved() { return active==null?35:trayH+42; }
    private void tray(List<Panel> panels) {
        active=null;
        if (open.isEmpty()) return;
        for (Panel p:panels) for (Module m:p.modules()) if (open.contains(m.id())) active=m;
        if (active==null) return;
        Module m=active;
        var controls=new ArrayList<Setting>();
        for (Setting s:m.settings()) if (s instanceof Setting.Toggle || s instanceof Setting.Choice || s instanceof Setting.Slider)
            controls.add(s);
        if (m.id().equals("tracker.starfall"))
            controls.removeIf(s->!List.of("Star nametags","Cast now","HUD","Dragonfall").contains(s.label()));
        quick=controls.subList(0,Math.min(4,controls.size()));
        trayW=Math.min(width-12,374);
        trayH=34+((quick.size()+1)/2)*27;
        trayX=(width-trayW)/2;
        trayY=height-trayH-34+Math.round(Theme.DETAIL_OFFSET*(1-slideIn.glide(1,Theme.DETAIL_IN_MS)));
        int x=trayX,y=trayY;
        hits.add(new Hit(x,y,trayW,trayH,TRAY,null,null,null,null,""));
        hits.add(new Hit(x+trayW-110,y,85,28,TRAY,()->browse(m),null,null,null,"Open the full page"));
        hits.add(new Hit(x+trayW-25,y,25,28,TRAY,open::clear,null,null,null,"Close"));
        if (m.togglable()) hits.add(new Hit(x+trayW-149,y,32,28,TRAY,m::toggle,null,null,null,"Toggle "+m.title()));
        int w=(trayW-24)/2;
        for (int i=0;i<quick.size();i++) {
            Setting s=quick.get(i);
            Runnable run=null,back=null;
            int cx=x+8+i%2*(w+8), cy=y+29+i/2*27;
            if (s instanceof Setting.Toggle t) run=()->t.set().accept(!t.get().getAsBoolean());
            if (s instanceof Setting.Choice v) { run=()->ControlSheet.pick(v,cx,cy,w,25); back=()->v.next(-1); }
            hits.add(new Hit(x+8+i%2*(w+8),y+29+i/2*27,w,25,TRAY,run,back,null,
                    s instanceof Setting.Slider sl?sl:null,s.description()));
        }
    }
    private void toggle(GuiGraphicsExtractor g,int x,int y,Object owner,boolean on) {
        Anim state=switches.computeIfAbsent(owner,k->new Anim());
        state.switchValue(on,false);
        Draw.toggle(g,x,y,state);
    }
    private void drawTray(GuiGraphicsExtractor g,Hit hover) {
        if (active==null) return;
        Chrome c=new Chrome(g,font);
        int x=trayX,y=trayY,right=x+trayW;
        c.slab(x,y,trayW,trayH,c.b,c.line);
        c.r(x+2,y+1,trayW-4,1,c.a);
        c.t(x+12,y+11,Draw.fit(font,"§l"+active.title(),trayW-168),c.ink);
        if (active.togglable()) toggle(g,right-144,y+10,active,active.isEnabled());
        c.rt(right-33,y+11,"All settings  ›",c.hot);
        c.rt(right-10,y+11,"×",c.quiet);
        c.r(x+10,y+26,trayW-20,1,c.line);
        int w=(trayW-24)/2;
        for (int i=0;i<quick.size();i++) {
            Setting s=quick.get(i);
            int sx=x+8+i%2*(w+8),sy=y+29+i/2*27;
            boolean focus=hover!=null && hover.x()==sx && hover.y()==sy;
            if (focus) c.cut(sx,sy,w,25,c.pane);
            int l=sx+PAD,r=sx+w-PAD;
            if (s instanceof Setting.Toggle t) {
                c.t(l,sy+8,Draw.fit(font,t.label(),r-l-27),c.ink);
                toggle(g,r-20,sy+7,t,t.get().getAsBoolean());
            } else if (s instanceof Setting.Choice v) {
                String value=Draw.fit(font,v.get().get(),(r-l)/2);
                c.t(l,sy+8,Draw.fit(font,s.label(),r-l-font.width(value)-12),c.ink);
                c.rt(r,sy+8,value+" ›",c.hot);
            } else if (s instanceof Setting.Slider v) {
                double n=v.get().getAsDouble();
                c.t(l,sy+3,Draw.fit(font,s.label(),r-l-46),c.ink);
                c.rt(r,sy+3,java.math.BigDecimal.valueOf(n).stripTrailingZeros().toPlainString()+v.unit(),c.hot);
                c.r(l,sy+17,r-l,2,c.line);
                int thumb=(int)Math.round((r-l)*(n-v.min())/(v.max()-v.min()));
                c.r(l,sy+17,thumb,2,c.a);
                c.r(l+thumb-2,sy+15,4,6,c.ink);
            }
        }
    }

    private int moduleRows(String panel, Module m, int x, int y) {
        Runnable openIt=m.hasSettings()?()->expand(m):null;
        Runnable left=m.togglable()?m::toggle:openIt;
        // Only a registered feature can hold a key. A grouped page is switched here, not by the key loop.
        Runnable middle=m.togglable() && !m.id().startsWith("page.")?()->binding=Keybinds.moduleId(m):null;
        hits.add(new Hit(x,y,W,ROW,panel,left,openIt,middle,null,m.title()+"   ·   "+m.description()));
        return y+ROW;
    }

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
        colours();
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        lastX = mouseX;
        lastY = mouseY;
        layout();
        Hit hover = top(mouseX, mouseY);
        g.enableScissor(0,TOP,width,Math.max(TOP+1,height-reserved()));
        for (Panel p : panels()) {
            g.nextStratum();   // columns rarely overlap; one stratum each keeps the cost linear
            drawPanel(g, p, hover);
        }
        g.disableScissor();
        g.nextStratum();
        drawTray(g,hover);
        tools(g);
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
            Draw.textRight(g, font, "Esc", sx + SEARCH_W - 6, 11, WHITE);
        }
        if (binding != null) {
            String shown = "Esc cancels   ·   Delete clears";
            int w = font.width(shown) + 14;
            Draw.rect(g, (width - w) / 2, height - 43, w, 14, HEADER);
            Draw.textCentered(g, font, shown, width / 2, height - 40, WHITE);
        } else if (height-reserved()>170 && hover != null && !hover.tip().isEmpty()) {
            // A description only for the row under the cursor, small and out of the way.
            String hint = Draw.fit(font, hover.tip(), width - 40);
            int w = font.width(hint)+12;
            Draw.roundedRect(g,(width-w)/2,height-reserved()-17,w,17,3,BODY);
            Draw.textCentered(g,font,hint,width/2,height-reserved()-12,TEXT);
        }
    }

    private void drawPanel(GuiGraphicsExtractor g, Panel p, Hit hover) {
        int[] box=panelBox.get(p.title());
        int x=box[0],y=box[1],h=box[3];
        if (y+h<0 || y>height) return;
        Chrome c=new Chrome(g,font);
        boolean folded=collapsed.contains(p.title());
        c.slab(x,y,W,h+3,c.b,c.line);
        c.r(x+1,y+2,W-2,HEAD-3,c.pane);
        c.t(x+8,y+7,p.title(),c.ink);
        c.rt(x+W-9,y+7,folded?"+":"−",c.hot);
        if (folded) return;
        int ry=y+HEAD;
        for (Module m:p.modules()) {
            boolean hot=hover!=null && hover.y()==ry && hover.x()==x;
            boolean selected=open.contains(m.id());
            boolean enabled=m.togglable() && m.isEnabled();
            if (selected || hot) c.r(x+2,ry,W-4,ROW-1,c.blend(c.b,c.a,selected?.22f:.10f));
            if (selected) c.r(x+1,ry,2,ROW-1,c.a);
            if (enabled) c.r(x+6,ry+7,4,4,c.yes);
            String label=binding!=null && binding.equals(Keybinds.moduleId(m))?"Press a key":m.title();
            c.t(x+13,ry+5,Draw.fit(font,label,W-29),selected?c.hot:enabled||hot?c.ink:c.quiet);
            if (m.hasSettings()) c.rt(x+W-7,ry+5,selected?"‹":"›",selected?c.hot:c.quiet);
            ry+=ROW;
        }
    }

    // ── input ─────────────────────────────────────────────────────────────────

    private Hit top(double mx, double my) {
        for (int i=hits.size()-1;i>=0;i--) {
            Hit h=hits.get(i);
            if (!TRAY.equals(h.panel()) && (my<TOP || my>=height-reserved())) continue;
            if (h.at(mx,my)) return h;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        lastX = event.x();
        lastY = event.y();
        layout();
        if (binding != null) {
            // A mouse button is a key like any other, so binding one is allowed.
            ControlSheet.bind(binding, Keybinds.mouse(event.button()));
            binding = null;
            return true;
        }
        Hit hit = top(event.x(), event.y());
        if (hit == null) return super.mouseClicked(event, doubleClick);
        if (!TRAY.equals(hit.panel())) front(hit.panel());
        if (hit.slider() != null && event.button() == 0) {
            if (event.y() < hit.y()+11 || event.x()<hit.x()+PAD-2 || event.x()>hit.x()+hit.w()-PAD+2) return true;
            sliding = hit;
            slide(event.x());
            return true;
        }
        if (event.button() == 0 && hit.right() != null && hit.h() == ROW
                && hit.middle() != null && event.x() >= hit.x() + hit.w() - 18) {
            hit.right().run();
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
        double f = Math.max(0, Math.min(1, (mx - sliding.x() - PAD) / (double) (sliding.w() - PAD * 2)));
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
        int max = Math.max(0, contentBottom - (height - reserved()));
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
            ControlSheet.bind(binding, event.key());
            binding = null;
            return true;
        }
        if (event.key() == 259 && !query.isEmpty()) {
            query = query.substring(0, query.offsetByCodePoints(query.length(),-1));
            registry.invalidateSearch();
            return true;
        }
        if (event.key() == 256 && !query.isEmpty()) {
            query = "";
            registry.invalidateSearch();
            return true;
        }
        if (event.key()==256 && !open.isEmpty()) { open.clear(); return true; }
        if (event.key()==257) {
            if (active!=null) browse(active);
            else if (!panels().isEmpty()) browse(panels().getFirst().modules().getFirst());
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() { return false; }
}
