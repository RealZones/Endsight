package com.endsight.storage;

import com.endsight.profile.ProfileData;
import com.endsight.ui.Chrome;
import com.endsight.ui.Draw;
import com.endsight.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import java.util.*;

/** A read-only snapshot. Journal counts are gains, so only a saved profile can supply stock here. */
public final class RecipeUsesScreen extends Screen {
    private final Screen parent;
    private final String source;
    private final List<Recipes.Recipe> recipes;
    private final Map<String,Long> owned = new HashMap<>();
    private final boolean stock;
    private int index, offset, visible;
    private int x,y,w,h,grid;

    public RecipeUsesScreen(Screen parent, String name, ProfileData profile) {
        super(Component.literal("Recipes"));
        this.parent=parent;
        source=name;
        recipes=Recipes.withIngredient(name);
        stock=profile!=null && !profile.hidden;
        if (stock) for (var item:profile.assets) {
            String loc=item.location();
            if (!(loc.equals("inventory") || loc.startsWith("storage/") || loc.equals("ender_chest")
                    || loc.equals("pets"))) continue;
            String key=Recipes.ownedKey(item);
            if (key!=null) owned.merge(key,(long)item.count(),Long::sum);
        }
    }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void extractBackground(GuiGraphicsExtractor g,int mx,int my,float dt) {}
    private void step(int delta) {
        if (recipes.isEmpty()) return;
        index=Math.floorMod(index+delta,recipes.size());
        offset=0;
    }
    private void measure() {
        w=Math.min(460,width-16);
        h=Math.min(306,Math.min(height-16,recipes.isEmpty()?144:110+Math.max(4,recipes.get(index).needs().size())*20));
        x=(width-w)/2; y=(height-h)/2;
        grid=w>=398?99:0;
        visible=Math.max(1,(h-110)/20);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mx,int my,float dt) {
        measure();
        Chrome c=new Chrome(g,font);
        c.r(0,0,width,height,Theme.scrim());
        c.slab(x,y,w,h,c.b,c.line);
        c.button(x+9,y+9,47,"‹  Back",false);
        c.t(x+66,y+14,Draw.fit(font,"Uses for "+Recipes.ingredientName(source),w-78),c.hot);
        c.r(x+9,y+34,w-18,1,c.line);
        if (recipes.isEmpty()) {
            c.mid(width/2,height/2-6,"No matching recipe in the local catalog",c.quiet);
            return;
        }
        var r=recipes.get(index);
        String result=Recipes.ingredientName(r.name());
        c.t(x+13,y+48,Draw.fit(font,"§l"+result+(r.count()>1?" ×"+r.count():""),w-128),c.ink);
        c.button(x+w-104,y+42,19,"‹",false);
        c.mid(x+w-57,y+47,(index+1)+" / "+recipes.size(),c.quiet);
        c.button(x+w-30,y+42,19,"›",false);
        int left=x+13+grid, right=x+w-13, top=y+75;
        if (grid>0 && h>=180) {
            for (int i=0;i<9;i++) {
                int gx=x+14+(i%3)*25, gy=top+(i/3)*25;
                c.cut(gx,gy,23,23,c.pane);
                var cell=r.grid()[i];
                if (cell==null) continue;
                var icon=Recipes.icon(cell.name());
                if (icon!=null && !icon.isEmpty()) g.item(icon,gx+3,gy+3);
                else c.mid(gx+11,gy+7,"?",c.quiet);
                if (mx>=gx && mx<gx+23 && my>=gy && my<gy+23)
                    g.setTooltipForNextFrame(font,Component.literal(cell.count()+" × "+Recipes.ingredientName(cell.name())),mx,my);
            }
        }
        var needs=r.needs();
        offset=Math.clamp(offset,0,Math.max(0,needs.size()-visible));
        for (int i=offset;i<Math.min(needs.size(),offset+visible);i++) {
            var n=needs.get(i);
            int sy=top+(i-offset)*20;
            long count=owned.getOrDefault(n.name(),0L);
            long missing=Math.max(0,n.count()-count);
            String qty=stock?count+" / "+n.count()+(missing>0?"  ·  "+missing+" short":"  ✓"):"× "+n.count();
            int avail=right-left-font.width(qty)-10;
            String label=Recipes.ingredientName(n.name());
            c.t(left,sy+4,Draw.fit(font,label,avail),c.ink);
            c.rt(right,sy+4,qty,!stock?c.quiet:missing>0?c.hot:c.yes);
            c.r(left,sy+17,right-left,1,c.line);
            if (font.width(label)>avail && mx>=left && mx<right && my>=sy && my<sy+20)
                g.setTooltipForNextFrame(font,Component.literal(label),mx,my);
        }
        if (needs.size()>visible) Draw.scrollbar(g,right+6,top,visible*20,needs.size()-visible,offset,0);
        c.t(x+13,y+h-21,Draw.fit(font,stock?"Saved counts  ·  Inventory, Ender, storage and pets":"Recipe quantities only  ·  Stock unavailable",w-26),c.quiet);
    }

    @Override public boolean mouseClicked(MouseButtonEvent e,boolean dbl) {
        measure();
        if (e.button()!=0) return false;
        double dx=e.x()-x,dy=e.y()-y;
        if (dx>=9 && dx<56 && dy>=9 && dy<27) onClose();
        else if (dy>=42 && dy<60 && dx>=w-104 && dx<w-85) step(-1);
        else if (dy>=42 && dy<60 && dx>=w-30 && dx<w-11) step(1);
        else return false;
        return true;
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        offset+=dy>0?-1:1;
        return true;
    }
    @Override public boolean keyPressed(KeyEvent e) {
        switch (e.key()) {
            case 262 -> step(1);
            case 263 -> step(-1);
            case 264 -> offset++;
            case 265 -> offset--;
            default -> { return super.keyPressed(e); }
        }
        return true;
    }
}
