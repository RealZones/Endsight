package com.endsight.ui;

import com.endsight.EndsightClient;
import com.endsight.hud.HudFocus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * Both menu layouts share the same picker, conflict handling and confirmation rules.
 *
 * The menu stays drawn underneath. This used to replace it with a black box in the middle of the
 * screen, so choosing between three words cost you the page you were reading.
 */
public final class ControlSheet extends Screen {
    private final Screen parent;
    private final Setting.Choice choice;
    private final String message, verb;
    private final Runnable accept;
    private String query = "";
    private List<String> items;
    private int offset, index;
    /** The value that was clicked, as x, y, width, height. The list opens from it. */
    private final int[] anchor;
    private static final int ROW = 20, MOST = 9;

    private ControlSheet(String name, Setting.Choice choice, String info, String verb, Runnable accept, int[] anchor) {
        super(Component.literal(name));
        parent = Minecraft.getInstance().screen;
        this.choice = choice;
        this.message = info;
        this.verb = verb;
        this.accept = accept;
        this.anchor = anchor;
        if (choice != null) {
            items = choice.options();
            index = Math.max(0, items.indexOf(choice.get().get()));
        }
    }

    static void pick(Setting.Choice c, int x, int y, int w, int h) {
        if (c.options().size() <= 2) { c.next(1); return; }
        Minecraft.getInstance().setScreen(new ControlSheet(c.label(), c, "", "", null, new int[]{x, y, w, h}));
    }

    public static void confirm(String title, String message, String verb, Runnable action) {
        Minecraft.getInstance().setScreen(new ControlSheet(title, null, message, verb, action, null));
    }

    static void run(Module m, Setting.Action action) {
        if (action.button().equalsIgnoreCase("Reset") || action.button().equalsIgnoreCase("Relearn")) {
            confirm(action.button() + " · " + m.title(), action.label() + " — " + action.description(),
                    action.button(), action.run());
        } else action.run().run();
    }

    private static String name(String id) {
        if (id.equals(Keybinds.OPEN_MENU)) return "Open Endsight";
        if (id.equals(HudFocus.DETAILS)) return "Hold for HUD details";
        for (Module m : EndsightClient.registry().all()) {
            if (id.equals(Keybinds.moduleId(m))) return m.title();
            if (m.settings() != null) for (Setting s : m.settings()) {
                if (s instanceof Setting.KeyAction a && a.id().equals(id)) return a.label();
                if (s instanceof Setting.Command c && c.id().equals(id)) return c.command();
            }
        }
        return id;
    }

    static void bind(String id, int key) {
        if (key == 256 || key == Keybinds.NONE) return;
        if (key == 261) { Keybinds.clear(id); return; }
        if (key == Keybinds.get(id)) return;
        if (key == Keybinds.get(Keybinds.OPEN_MENU)) {
            confirm("Reserved key", "This key opens Endsight. Change Open menu in Keybinds first.", "Got it", () -> {});
            return;
        }
        for (var pair : Keybinds.all().entrySet()) {
            if (pair.getValue() != key) continue;
            confirm("Key already in use", "Move " + Keybinds.label(key) + " from " + name(pair.getKey()) + " to " + name(id) + "?",
                    "Replace", () -> Keybinds.set(id, key));
            return;
        }
        Keybinds.set(id,key);
    }

    /** Typing narrows a long list. A short one is read faster than it is typed at. */
    private boolean searching() { return choice != null && (choice.options().size() > MOST || !query.isEmpty()); }
    private int head() { return searching() ? 21 : 0; }
    private int w() {
        if (choice == null) return Math.min(width - 24, 284);
        int widest = anchor[2];
        for (String option : choice.options()) widest = Math.max(widest, font.width(option) + 30);
        return Math.min(width - 8, Math.max(96, widest));
    }
    private int x() { return choice == null ? (width - w()) / 2 : Math.clamp(anchor[0] + anchor[2] - w(), 4, Math.max(4, width - w() - 4)); }
    private int count() { return choice == null ? 0 : Math.max(1, Math.min(Math.min(MOST, choice.options().size()), (height - 40) / ROW)); }
    private int h() { return choice == null ? Math.max(105, 75+lines().size()*11) : 6 + head() + count() * ROW; }
    private List<String> lines() { return Draw.wrap(font, message, w()-26, 8); }
    private int y() {
        if (choice == null) return (height-h())/2;
        int under = anchor[1] + anchor[3] + 3;
        // Above the value when there is no room below it, so it never covers what it belongs to.
        return Math.max(4, under + h() <= height - 4 ? under : anchor[1] - h() - 3);
    }
    private int top() { return y() + 3 + head(); }
    private int bottom() { return y()+h()-29; }

    @Override protected void init() {
        // Resizing moves the value this list hangs from, so there is nothing left to hang it on.
        if (choice != null && parent != null && (parent.width != width || parent.height != height)) onClose();
        else reveal();
    }
    private void reveal() {
        if (choice == null) return;
        offset = Math.clamp(index - count()/2, 0, Math.max(0,items.size()-count()));
    }
    private void filter(String text) {
        query = text;
        items = choice.options().stream().filter(o -> SettingsSearch.matches(text, o)).toList();
        offset = index = 0;
    }
    private void select(int selected) {
        if (choice != null && (selected < 0 || selected >= items.size())) return;
        if (choice != null) {
            choice.set().accept(items.get(selected));
            onClose();
        } else {
            onClose();
            accept.run();
        }
        if (choice == null) Starlight.chime(false, true);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float tick) {
        super.extractRenderState(g,mx,my,tick);
        if (!Chrome.behind(parent,g,width,height,tick,choice==null)) g.fill(0,0,width,height,Theme.scrim());
        int x=x(), y=y(), w=w(), h=h();
        Chrome.sheet(g,x,y,w,h);
        if (choice == null) {
            Draw.text(g,font,Draw.fit(font,"§l"+title.getString(),w-56),x+13,y+12,Theme.text());
            Draw.textRight(g,font,"Esc",x+w-12,y+12,Theme.muted());
            int ty=y+31;
            for(String line:lines()) { Draw.text(g,font,line,x+13,ty,Draw.lerp(Theme.muted(),Theme.text(),.4f)); ty+=11; }
            for (int i=0;i<2;i++) {
                int bx=x+10+i*w/2;
                boolean hot = mx>=bx && mx<bx+w/2-20 && my>=bottom() && my<bottom()+20;
                // The one that does it is the one with the colour.
                int fill = i==0 ? hot?Theme.hover():Theme.control() : Draw.lerp(Theme.base(),Theme.accent(),hot?.55f:.4f);
                Draw.roundedRect(g,bx,bottom(),w/2-20,20,3,fill);
                Draw.textCentered(g,font,i==0?"Cancel":verb,bx+w/4-10,bottom()+6,Theme.text());
            }
            return;
        }
        if (searching()) {
            Draw.roundedRect(g,x+4,y+4,w-8,17,3,Theme.input());
            Draw.text(g,font,query.isEmpty()?"Type to filter":Draw.fit(font,query,w-20),x+10,y+9,query.isEmpty()?Theme.muted():Theme.text());
        }
        for(int i=0;i<count() && i+offset<items.size();i++) {
            String value=items.get(offset+i);
            int ry=top()+ROW*i;
            boolean hot = mx>=x && mx<x+w && my>=ry && my<ry+ROW;
            boolean active = value.equals(choice.get().get());
            if (hot || i+offset==index) Draw.roundedRect(g,x+3,ry+1,w-6,ROW-2,3,hot?Theme.raised():Theme.surface());
            if (active) {
                if (!hot) Draw.roundedRect(g,x+3,ry+1,w-6,ROW-2,3,Draw.lerp(Theme.base(),Theme.accent(),.22f));
                Draw.rect(g,x+3,ry+4,2,ROW-8,Theme.accent());
            }
            Draw.text(g,font,Draw.fit(font,value,w-20),x+11,ry+6,active||hot?Theme.text():Draw.lerp(Theme.muted(),Theme.text(),.6f));
        }
        if(items.isEmpty()) Draw.text(g,font,"No matches",x+11,top()+6,Theme.muted());
        int more=items.size()-count();
        if(more>0) Draw.scrollbar(g,x+w-4,top(),count()*ROW,more*ROW,offset*ROW,0);
    }
    @Override public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        boolean inside = e.x()>=x() && e.x()<x()+w() && e.y()>=y() && e.y()<y()+h();
        if (choice!=null) {
            // Anywhere else is "never mind", like every other dropdown.
            if (!inside) onClose();
            else if (e.button()==0 && e.y()>=top() && e.y()<top()+count()*ROW) select(offset+((int)e.y()-top())/ROW);
            return true;
        }
        if (e.button()!=0 || !inside) return true;
        if (e.y()<y()+26 && e.x()>x()+w()-38) { onClose(); return true; }
        if (e.y()>=bottom() && e.y()<bottom()+20) {
            int dx=(int)e.x()-x();
            if (dx>=10 && dx<w()/2-10) onClose();
            else if (dx>=w()/2+10 && dx<w()-10) select(0);
        }
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if (choice!=null) {
            offset=Math.clamp(offset-(int)Math.signum(dy)*2,0,Math.max(0,items.size()-count()));
            index=Math.clamp(index,offset,offset+count()-1);
        }
        return true;
    }
    @Override public boolean charTyped(CharacterEvent e) {
        if (choice!=null && query.length()<48 && e.isAllowedChatCharacter()) filter(query+e.codepointAsString());
        return true;
    }
    @Override public boolean keyPressed(KeyEvent e) {
        int key=e.key();
        if (key==256) { onClose(); return true; }
        if (choice==null) return true;
        if (key==257 || key==335) select(index);
        if (key==259 && !query.isEmpty()) filter(query.substring(0,query.offsetByCodePoints(query.length(),-1)));
        if ((key==264 || key==265) && !items.isEmpty()) {
            index=Math.clamp(index+(key==264?1:-1),0,items.size()-1);
            if(index<offset || index>=offset+count()) reveal();
        }
        return true;
    }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
