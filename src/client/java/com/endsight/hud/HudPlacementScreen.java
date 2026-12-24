package com.endsight.hud;

import com.endsight.ui.Chrome;
import com.endsight.ui.Draw;
import com.endsight.ui.Starlight;
import com.endsight.ui.Theme;
import com.endsight.visual.InventoryPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.*;

/** A draft owns its anchors until Apply. Config may save on any screen change. */
public final class HudPlacementScreen extends Screen {
    private static final String GRID = "hud.inventoryPreview";
    private static final List<String> SCENES = List.of("Live", "Starfall", "Dragons", "Mining", "Slayer",
            "Dungeons", "Goop", "Zealots", "Caches", "Essentials", "All");
    private record Point(float x, float y, float scale, boolean custom) {
        static Point original(String id) {
            float[] a = HudLayout.defaults(id);
            return new Point(a[0], a[1], 1f, false);
        }
    }
    private static final class Draft {
        final Map<String, Point> points = new LinkedHashMap<>();
        final Set<String> pins = new LinkedHashSet<>();
        InventoryPreview.Style grid;
        boolean focus, details, chat;
        Draft() {
            for (String id : HudLayout.ids()) {
                float[] a = HudLayout.saved(id);
                float[] p = a == null ? HudLayout.defaults(id) : a;
                points.put(id, new Point(p[0], p[1], HudLayout.scale(id), a != null));
            }
            pins.addAll(HudFocus.pins);
            grid = InventoryPreview.style();
            focus = HudFocus.enabled;
            details = HudFocus.expanded;
            chat = ChatHudDrag.enabled();
        }
        Draft(Draft src) {
            points.putAll(src.points);
            pins.addAll(src.pins);
            grid = src.grid;
            focus = src.focus;
            details = src.details;
            chat = src.chat;
        }
    }
    private final Screen parent;
    private final List<String> ids = HudLayout.ids();
    private final Set<String> live = new HashSet<>();
    private final Deque<Draft> history = new ArrayDeque<>();
    private final SequencedMap<String, int[]> bounds = new LinkedHashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private record Hit(int x, int y, int w, int h, Runnable run) { }
    private Draft draft = new Draft();
    private String selected, dragging, filter = "";
    private boolean layers, scenarios, solo, moved;
    private int scene, grabX, grabY, offset, cursor, rows;
    private int snapX = Integer.MIN_VALUE, snapY = Integer.MIN_VALUE;
    private long released;
    private int mx, my;
    private Chrome c;

    public HudPlacementScreen(Screen parent) { this(parent, null); }

    public HudPlacementScreen(Screen parent, String id) {
        super(Component.literal("Edit HUD"));
        this.parent = parent;
        for (String key : ids) if (HudLayout.liveWithin(key, 3000)) live.add(key);
        if (ids.contains(id == null ? "" : id)) {
            selected = id;
            solo = true;
            scene = SCENES.indexOf(HudFocus.group(id));
        } else if (live.isEmpty()) scene = 1;
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new HudPlacementScreen(mc.screen));
    }

    private void remember() {
        if (history.size() == 48) history.removeLast();
        history.push(new Draft(draft));
    }
    private void undo() {
        if (!history.isEmpty()) draft = history.pop();
        dragging = null;
    }
    private void apply() {
        for (var e : draft.points.entrySet()) {
            String id = e.getKey();
            Point p = e.getValue();
            if (p.custom) HudLayout.restore(id, p.x, p.y);
            else HudLayout.reset(id);
            HudLayout.setScale(id, p.scale);
        }
        HudFocus.pins.clear();
        HudFocus.pins.addAll(draft.pins);
        HudFocus.enabled = draft.focus;
        HudFocus.expanded = draft.details;
        InventoryPreview.apply(draft.grid);
        ChatHudDrag.enabled(draft.chat);
        Starlight.chime(false, true);
        onClose();
    }
    private int[] sample(String id, GuiGraphicsExtractor g) {
        if (id.equals(GRID)) return InventoryPreview.preview(g, font, 0, 0, true,
                draft.grid.hotbar(), draft.grid.opacity());
        return HudLayout.renderer(id).draw(g, font, 0, 0, true);
    }
    private void place(String id, int x, int y, int w, int h) {
        Point p = draft.points.get(id);
        draft.points.put(id, new Point(Math.clamp((float)x / Math.max(1, width - w), 0f, 1f),
                Math.clamp((float)y / Math.max(1, height - h), 0f, 1f), p.scale, true));
    }
    private void clean() {
        remember();
        draft.focus = true;
        draft.details = false;
        draft.grid = new InventoryPreview.Style(false, .35);
        int y = Math.min(86, height / 4);
        for (String id : List.of("hud.armor", "hud.activePet", GRID, "cooldown.abilities")) {
            Point p = draft.points.get(id);
            if (p == null) continue;
            float scale = id.equals(GRID) ? .85f : Math.min(1, p.scale);
            draft.points.put(id, new Point(0, 0, scale, true));
            int[] size = sample(id, null);
            int h = Math.round(size[1] * scale);
            place(id, 14, y, Math.round(size[0] * scale), h);
            y += h + 8;
        }
        // Spread even the fallback anchors. A later switch back to Classic must
        // not put all the trackers for one activity at a single coordinate.
        Map<String,Integer> next = new HashMap<>();
        for (String id : ids) {
            String group = HudFocus.group(id);
            if (group.equals("Essentials")) continue;
            int[] size = sample(id, null);
            float scale = draft.points.get(id).scale;
            int w = Math.round(size[0] * scale), h = Math.round(size[1] * scale);
            int sy=next.getOrDefault(group,16);
            place(id, group.equals("Dungeons") ? width - w - 14 : 14, sy, w, h);
            next.put(group,sy+h+8);
        }
        solo = layers = scenarios = false;
        if ((scene == 0 && live.isEmpty()) || scene == SCENES.size() - 1) scene = 1;
        selected = GRID;
    }

    private boolean show(String id) {
        if (solo) return id.equals(selected);
        String group = HudFocus.group(id), name = SCENES.get(scene);
        if (name.equals("Starfall") && group.equals("Mining")) return false;
        if (id.equals(selected) || name.equals("All")) return true;
        if (scene == 0) return live.contains(id);
        if (group.equals("Essentials")) return name.equals(group) || live.contains(id)
                || id.equals(GRID) || id.equals("hud.armor") || id.equals("hud.activePet");
        if (!group.equals(name)) return false;
        if (!draft.focus || draft.pins.contains(id)) return true;
        return switch (id) {
            case "mining.powder", "mining.fuel", "tracker.goopFarm", "dungeon.bloodSpawn" -> false;
            case "dragon.bossdrops", "slayer.profit" -> draft.details;
            default -> true;
        };
    }

    private void canvas(GuiGraphicsExtractor g) {
        bounds.clear();
        ArrayList<String> shown = new ArrayList<>();
        for (String id : ids) if (show(id)) shown.add(id);
        shown.sort(Comparator.comparingInt(id -> id.equals("dungeon.map") ? 0 :
                id.equals("dungeon.session") ? 1 : HudFocus.group(id).equals("Essentials") ? 3 : 2));
        HudFocus.clear();
        if (draft.focus && !solo) HudFocus.reserveGame(width, height);
        for (String id : shown) {
            Point p = draft.points.get(id);
            int[] sz = sample(id, null);
            int w = Math.max(8, Math.round(sz[0] * p.scale)), h = Math.max(8, Math.round(sz[1] * p.scale));
            int x = Math.round(p.x * Math.max(0, width - w)), y = Math.round(p.y * Math.max(0, height - h));
            int[] fit = draft.focus && !solo && !id.equals(dragging)
                    ? HudFocus.position(id, x, y, w, h, width, height, draft.pins) : null;
            if (fit == null) fit = new int[]{x, y, w, h};
            bounds.put(id, fit);
            HudFocus.reserve(id, fit);
        }
        HudFocus.clear();
        if (bounds.containsKey(selected)) bounds.putLast(selected, bounds.get(selected));
        for (var e : bounds.entrySet()) {
            String id = e.getKey();
            int[] b = e.getValue();
            int x = b[0], y = b[1], w = b[2], h = b[3];
            boolean focus = id.equals(selected);
            if (focus) c.r(x-3, y-3, w+6, h+6, Draw.alpha(c.b, .76f));
            float scale = draft.points.get(id).scale;
            g.pose().pushMatrix();
            try {
                g.pose().translate((float)x, (float)y);
                g.pose().scale(scale, scale);
                Readout.mirror = x + w/2 > width/2;
                sample(id, g);
            } finally {
                Readout.mirror = false;
                g.pose().popMatrix();
            }
            Draw.frame(g, x-3, y-3, w+6, h+6, focus ? c.hot : inside(x,y,w,h) ? c.ink : Draw.alpha(c.quiet, .34f));
            if (focus) for (int dx : new int[]{-3,w+2}) for (int dy : new int[]{-3,h+2})
                c.r(x+dx-1, y+dy-1, 3, 3, c.ink);
        }
        if (bounds.isEmpty()) c.mid(width/2, height/2, "No live layers   ·   Select a scene or open Layers", c.ink);
    }

    private boolean inside(int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x+w && my < y+h;
    }
    private void button(int x, int y, int w, String title, boolean active, Runnable run) {
        c.button(x, y, w, title, active || inside(x,y,w,18));
        hits.add(new Hit(x,y,w,18,run));
    }
    private void block(int x,int y,int w,int h) {
        c.slab(x,y,w,h,c.pane,c.line);
        hits.add(new Hit(x,y,w,h,()->{}));
    }
    private void reset(String id) {
        remember();
        draft.points.put(id, Point.original(id));
    }
    private void scale(String id, int step) {
        Point p = draft.points.get(id);
        float scale = Math.clamp((Math.round(p.scale*20) + step)/20f, HudLayout.MIN_SCALE, HudLayout.MAX_SCALE);
        if (p.scale == scale) return;
        remember();
        draft.points.put(id, new Point(p.x, p.y, scale, p.custom));
    }
    private void inspector(int[] b, int bottom) {
        String id = selected;
        int w = 166, h = 99;
        int x = b[0]+b[2]+14;
        if (x+w > width-5) x = Math.max(5,b[0]-w-14);
        int y = Math.clamp(b[1]-3, 4, Math.max(4,bottom-h-(height>=330?27:5)));
        if (x < b[0]+b[2] && x+w > b[0]) y = b[1] > h+6 ? 4 : bottom-h-5;
        block(x,y,w,h);
        c.t(x+9,y+9,Draw.fit(font,"§l"+HudLayout.label(id),w-32),c.ink);
        c.rt(x+w-9,y+9,"×",c.quiet);
        hits.add(new Hit(x+w-22,y,22,22,()->{ selected = null; solo = false; }));
        c.r(x+8,y+23,w-16,1,c.line);
        button(x+8,y+29,70,draft.pins.contains(id)?"Pinned":"Pin",draft.pins.contains(id),()->{
            remember();
            if (!draft.pins.remove(id)) draft.pins.add(id);
        });
        if (id.equals(GRID)) button(x+82,y+29,76,"Hotbar "+(draft.grid.hotbar()?"on":"off"),false,()->{
            remember();
            draft.grid = new InventoryPreview.Style(!draft.grid.hotbar(),draft.grid.opacity());
        });
        else button(x+82,y+29,76,solo?"Show scene":"Solo",solo,()->solo = !solo);
        button(x+8,y+53,20,"−",false,()->scale(id,-1));
        c.mid(x+50,y+58,Math.round(draft.points.get(id).scale*100)+"%",c.ink);
        button(x+72,y+53,20,"+",false,()->scale(id,1));
        button(x+97,y+53,61,"Reset",false,()->reset(id));
        c.t(x+9,y+80,b[0]+", "+b[1],c.quiet);
        c.rt(x+w-8,y+80,"Arrows to move",c.hot);
    }

    private List<String> filtered() {
        String q = filter.toLowerCase(Locale.ROOT);
        return ids.stream().filter(id -> (HudLayout.label(id)+" "+HudFocus.group(id)).toLowerCase(Locale.ROOT).contains(q)).toList();
    }
    private void select(String id) {
        selected = id;
        solo = true;
        scene = SCENES.indexOf(HudFocus.group(id));
        layers = scenarios = false;
    }
    private void popup(int x, int bottom) {
        List<String> list = layers ? filtered() : SCENES;
        int head = layers ? 32 : 8;
        rows = Math.min(12, Math.max(1,(bottom-head-20)/17));
        int count = Math.min(rows, Math.max(1,list.size()));
        int y = bottom-head-count*17-12;
        offset = Math.clamp(offset,0,Math.max(0,list.size()-rows));
        block(x,y,180,head+count*17+6);
        if (layers) {
            c.cut(x+6,y+6,168,19,c.b);
            c.t(x+11,y+12,Draw.fit(font,filter.isEmpty()?"Search "+ids.size()+" layers":filter+"_",158),c.hot);
        }
        if (list.isEmpty()) c.t(x+10,y+head+5,"No matches",c.quiet);
        for (int i=offset;i<Math.min(offset+rows,list.size());i++) {
            int j=i, ry=y+head+(i-offset)*17;
            String id=list.get(i);
            boolean focus=inside(x,ry,180,17) || cursor==i;
            if (focus) c.r(x+4,ry,172,17,c.b2);
            c.t(x+10,ry+5,Draw.fit(font,layers?HudLayout.label(id):id,148),focus?c.hot:c.ink);
            if (layers ? bounds.containsKey(id) : scene==i) c.r(x+164,ry+7,4,4,c.yes);
            hits.add(new Hit(x,ry,180,17,()->pick(j)));
        }
        if (list.size()>rows) c.r(x+176,y+head+offset*rows*17/list.size(),1,rows*rows*17/list.size(),c.hot);
    }
    private void pick(int i) {
        if (layers) {
            var list = filtered();
            if (i >= 0 && i < list.size()) select(list.get(i));
        } else {
            scene = i;
            solo = scenarios = false;
            selected = null;
        }
    }
    @Override public void extractBackground(GuiGraphicsExtractor g,int x,int y,float dt) {}
    @Override public void extractRenderState(GuiGraphicsExtractor g,int x,int y,float dt) {
        hits.clear();
        mx=x; my=y;
        c = new Chrome(g,font);
        c.r(0,0,width,height,0x44000000);
        HudFocus.preview(draft.focus,draft.details);
        try { canvas(g); } finally { HudFocus.endPreview(); }
        g.nextStratum();
        float fade = dragging != null ? 1 : !Starlight.motion ? 0 :
                1 - (System.nanoTime()-released)/1_000_000f/Theme.GUIDE_FADE_MS;
        if (fade > 0) {
            if (snapX != Integer.MIN_VALUE) c.r(snapX,0,1,height,Draw.alpha(c.hot,.78f*fade));
            if (snapY != Integer.MIN_VALUE) c.r(0,snapY,width,1,Draw.alpha(c.hot,.78f*fade));
        }
        if (dragging != null && moved) return;
        boolean slim = width < 534;
        int w = slim ? 306 : 520, left = (width-w)/2;
        int bottom = height-(slim?58:35);
        if (bounds.containsKey(selected) && !layers && !scenarios) inspector(bounds.get(selected),bottom);
        block(left,bottom,w,slim?51:29);
        int bx=left+6, by=bottom+6;
        button(bx,by,48,"Layers",layers,()->{
            layers=!layers; scenarios=false; filter=""; offset=cursor=0;
        });
        button(bx+52,by,83,(solo?"Solo":SCENES.get(scene))+"  ▾",scenarios,()->{
            scenarios=!scenarios; layers=false; cursor=scene; offset=Math.max(0,scene-rows+1);
        });
        button(bx+139,by,slim?77:84,"Clean layout",false,this::clean);
        button(bx+(slim?220:227),by,slim?73:59,draft.focus?"Focus":"Classic",draft.focus,()->{
            remember(); draft.focus=!draft.focus;
        });
        int ax = slim?bx:bx+290, ay = slim?by+22:by;
        button(ax,ay,slim?93:70,draft.chat?"Chat drag":"Chat fixed",draft.chat,()->{
            remember(); draft.chat=!draft.chat;
        });
        ax += slim?97:74;
        button(ax,ay,slim?54:40,"Undo",false,this::undo);
        button(ax+(slim?58:44),ay,slim?63:46,"Cancel",false,this::onClose);
        button(ax+(slim?125:94),ay,slim?71:50,"Apply",true,this::apply);
        if (layers || scenarios) popup(bx,bottom);
        else if (width>450 && height>=330) {
            String help = (scene==0?"Live layers":"Preview")+"   ·   Scroll to scale    Shift to unsnap    Tab to solo";
            int hw=font.width(help)+16;
            c.cut((width-hw)/2,bottom-22,hw,17,Draw.alpha(c.b,.86f));
            c.mid(width/2,bottom-17,help,c.ink);
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        mx=(int)e.x(); my=(int)e.y();
        for (Hit hit : hits.reversed()) if (inside(hit.x,hit.y,hit.w,hit.h)) {
            if (e.button()==0) hit.run.run();
            return true;
        }
        if (layers || scenarios) { layers=scenarios=false; return true; }
        for (var entry : bounds.reversed().entrySet()) {
            int[] b=entry.getValue();
            if (!inside(b[0]-3,b[1]-3,b[2]+6,b[3]+6)) continue;
            selected=entry.getKey();
            if (e.button()==1) reset(selected);
            else if (e.button()==0) {
                dragging=selected; moved=false;
                grabX=mx-b[0]; grabY=my-b[1];
                snapX=snapY=Integer.MIN_VALUE;
            }
            return true;
        }
        selected=null; solo=false;
        return true;
    }
    @Override public boolean mouseDragged(MouseButtonEvent e,double dx,double dy) {
        int[] b=bounds.get(dragging);
        if (b==null) return false;
        int x=(int)e.x()-grabX, y=(int)e.y()-grabY;
        if (!moved && Math.abs(x-b[0])+Math.abs(y-b[1])<2) return true;
        if (!moved) { remember(); moved=true; }
        snapX=snapY=Integer.MIN_VALUE;
        if ((e.modifiers()&1)==0) {
            int[] p=snap(dragging,x,y,b[2],b[3],bounds,width,height);
            x=p[0]; y=p[1]; snapX=p[2]; snapY=p[3];
        }
        place(dragging,x,y,b[2],b[3]);
        return true;
    }
    @Override public boolean mouseReleased(MouseButtonEvent e) {
        if (dragging==null) return false;
        dragging=null; released=System.nanoTime();
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (layers || scenarios) { offset+=dy>0?-2:2; return true; }
        mx=(int)x; my=(int)y;
        for (var entry : bounds.reversed().entrySet()) {
            int[] b=entry.getValue();
            if (inside(b[0],b[1],b[2],b[3])) {
                selected=entry.getKey(); scale(selected,dy>0?1:-1); return true;
            }
        }
        return false;
    }
    @Override public boolean charTyped(CharacterEvent e) {
        if (!layers || !e.isAllowedChatCharacter() || filter.length()>48) return false;
        filter+=e.codepointAsString(); offset=cursor=0; return true;
    }
    @Override public boolean keyPressed(KeyEvent e) {
        int k=e.key();
        if (k==256) {
            if (layers || scenarios) layers=scenarios=false; else onClose();
            return true;
        }
        if (k==90 && (e.modifiers()&2)!=0) { undo(); return true; }
        if (layers || scenarios) {
            if (k==259 && !filter.isEmpty()) { filter=filter.substring(0,filter.offsetByCodePoints(filter.length(),-1)); cursor=offset=0; }
            int n=layers?filtered().size():SCENES.size();
            if (n>0 && (k==264 || k==265)) {
                cursor=Math.floorMod(cursor+(k==264?1:-1),n);
                offset=Math.max(0,Math.min(cursor,Math.max(offset,cursor-rows+1)));
            }
            if (k==257 && n>0) pick(cursor);
            return true;
        }
        if (k==258 && !ids.isEmpty()) {
            int i=selected==null?-1:ids.indexOf(selected);
            select(ids.get(Math.floorMod(i+((e.modifiers()&1)==0?1:-1),ids.size())));
            return true;
        }
        if (k==257) { apply(); return true; }
        int[] b=bounds.get(selected);
        if (b!=null && k>=262 && k<=265) {
            int step=(e.modifiers()&1)==0?1:8;
            remember();
            place(selected,b[0]+(k==262?step:k==263?-step:0),b[1]+(k==264?step:k==265?-step:0),b[2],b[3]);
            return true;
        }
        return super.keyPressed(e);
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }

    static int[] snap(String dragging, int px, int py, int w, int h, Map<String, int[]> others, int width, int height) {
        int snapX = Integer.MIN_VALUE, snapY = Integer.MIN_VALUE;
        List<int[]> xs = new ArrayList<>(), ys = new ArrayList<>();   // {line, offset of my edge that meets it}
        xs.add(new int[]{width / 2, w / 2});
        ys.add(new int[]{height / 2, h / 2});
        for (Map.Entry<String, int[]> e : others.entrySet()) {
            if (e.getKey().equals(dragging)) continue;
            int[] o = e.getValue();
            for (int line : new int[]{o[0], o[0] + o[2], o[0] + o[2] / 2}) for (int mine : new int[]{0, w, w / 2}) xs.add(new int[]{line, mine});
            for (int line : new int[]{o[1], o[1] + o[3], o[1] + o[3] / 2}) for (int mine : new int[]{0, h, h / 2}) ys.add(new int[]{line, mine});
            xs.add(new int[]{o[0] + o[2] + GAP, 0});   // flush to its right
            xs.add(new int[]{o[0] - GAP, w});          // flush to its left
            ys.add(new int[]{o[1] + o[3] + GAP, 0});   // flush under it
            ys.add(new int[]{o[1] - GAP, h});          // flush above it
        }
        int bestX = SNAP + 1, bestY = SNAP + 1;
        for (int[] c : xs) {
            int d = Math.abs(px + c[1] - c[0]);
            if (d < bestX) { bestX = d; px = c[0] - c[1]; snapX = c[0]; }
        }
        for (int[] c : ys) {
            int d = Math.abs(py + c[1] - c[0]);
            if (d < bestY) { bestY = d; py = c[0] - c[1]; snapY = c[0]; }
        }
        return new int[]{px, py, snapX, snapY};
    }

    /** Snap distance in GUI pixels, and the gap left between two readouts placed flush. */
    private static final int SNAP = 5, GAP = 4;
}
