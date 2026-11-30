package com.endsight.dungeon;

import com.endsight.dragons.DragonTimer;
import com.endsight.hud.HudLayout;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Highlights only the single living clone confirmed by the arena's ceiling color. */
public final class LividHighlight {
    private static final String ID="dungeon.livid";
    private static boolean enabled=true,tracer=true,throughWalls=true,name=false;
    private static Object world;
    private static int scan;
    private static boolean fightSeen,defeated;
    private static LivingEntity target;
    private static LividIdentity.Shade selected;
    private static String title="";
    private static BlockPos ceiling;
    private static final List<Entity> nearby=new ArrayList<>(64);
    private static final List<LividIdentity.Body> bodies=new ArrayList<>(16);
    private static final Map<Integer,LividIdentity.Shade> identities=new HashMap<>();
    private static final Set<Integer> conflicting=new HashSet<>();
    private static final BlockPos.MutableBlockPos cursor=new BlockPos.MutableBlockPos();
    private static final Map<Block,LividIdentity.Shade> COLORS=blockColors();
    private LividHighlight(){ }
    public static Module module(){
        return new Module(ID,"Livid Highlight","Marks the correct Livid in its clone color.","Dungeons",()->enabled,v->{enabled=v;if(!v)reset();},List.of(
                new Setting.Toggle("Tracer","A line from you to the correct clone.",()->tracer,v->tracer=v),
                new Setting.Toggle("Through walls","Keep the selected clone visible behind the arena's scenery.",()->throughWalls,v->throughWalls=v),
                new Setting.Toggle("Target name","Show the selected clone's name on the HUD.",()->name,v->name=v)));
    }
    private static void reset(){target=null;selected=null;title="";ceiling=null;fightSeen=false;defeated=false;scan=0;nearby.clear();bodies.clear();identities.clear();conflicting.clear();}
    private static void message(String raw){
        String line=BloodRoomLogic.plain(raw);
        if(!line.startsWith("[BOSS] Livid: ") && DragonTimer.isPlayerChat(line))return;
        if(DungeonContext.startsRun(line)){reset();defeated=true;return;}
        if(line.startsWith("Warping to") || line.startsWith("Sending you to")
                || line.startsWith("Moving you to") || line.startsWith("Teleporting to")){reset();return;}
        if(line.startsWith("[BOSS] Livid: Impossible!")){reset();defeated=true;}
        if(line.startsWith("[BOSS] Livid: Welcome,")){reset();}
    }
    public static void init(){
        ClientReceiveMessageEvents.GAME.register((m,overlay)->{if(!overlay)message(m.getString());});
        ClientReceiveMessageEvents.GAME_CANCELED.register((m,overlay)->{if(!overlay)message(m.getString());});
        ClientTickEvents.END_CLIENT_TICK.register(LividHighlight::tick);
        HudLayout.register(ID,"Livid",.5f,.28f,(g,font,x,y,sample)->{
            String text=sample?"Crossed Livid":title;
            int color=sample?0xFFFF55FF:selected==null?0xFFFFFFFF:0xFF000000|selected.rgb;
            if(g!=null)g.text(font,text,x,y,color,true);
            return new int[]{font.width(text),text.isEmpty()?0:9};
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight","livid"),(g,delta)->{
            var mc=Minecraft.getInstance();
            if(enabled && name && target!=null && !mc.options.hideGui && DungeonContext.active())HudLayout.draw(ID,g,mc.font,false);
        });
    }
    private static void tick(Minecraft mc){
        if(mc.level!=world){world=mc.level;reset();}
        if(!enabled || mc.level==null || mc.player==null || !DungeonContext.active()
                || Math.abs(mc.player.getX()-1005)>64 || Math.abs(mc.player.getZ()-42)>64){reset();return;}
        if(defeated)return;
        if(--scan<=0){scan=4;discover(mc);}
        if(target==null || !target.isAlive() || target.isRemoved()) {target=null;title="";return;}
        int color=0xFF000000|selected.rgb;
        var box=target.getBoundingBox().inflate(.07);
        var edge=Gizmos.cuboid(box,GizmoStyle.strokeAndFill(0xFF101014,4f,0));
        var highlight=Gizmos.cuboid(box,GizmoStyle.strokeAndFill(color,2f,(color&0xFFFFFF)|0x18000000));
        if(throughWalls){edge.setAlwaysOnTop();highlight.setAlwaysOnTop();}
        if(tracer){
            var from=com.endsight.visual.Tracer.from(mc);
            var under=Gizmos.line(from,box.getCenter(),0xA0101014,4f);
            var line=Gizmos.line(from,box.getCenter(),color,1.8f);
            if(throughWalls){under.setAlwaysOnTop();line.setAlwaysOnTop();}
        }
    }
    private static void discover(Minecraft mc){
        nearby.clear();bodies.clear();identities.clear();conflicting.clear();
        mc.level.getEntities(net.minecraft.world.level.entity.EntityTypeTest.forClass(Entity.class),mc.player.getBoundingBox().inflate(48),
                e->nearby.size()<128 && e!=mc.player && e.isAlive() && relevant(e),nearby);
        for(Entity e:nearby)if(e instanceof LivingEntity body && !(body instanceof ArmorStand) && !body.isDeadOrDying()){
            var direct=identity(body.getCustomName()!=null?body.getCustomName():body.getName());
            // A named clone may use a player body. Ordinary teammates must not
            // borrow a nearby clone's floating label when everyone stands together.
            if(direct==null && body instanceof Player && mc.getConnection()!=null && mc.getConnection().getPlayerInfo(body.getUUID())!=null)continue;
            bodies.add(new LividIdentity.Body(body.getId(),body.getX(),body.getY(),body.getZ(),body.getBbHeight()));
            claim(body.getId(),direct);
        }
        for(Entity e:nearby){
            Component label=e instanceof Display.TextDisplay d?d.getText():e instanceof ArmorStand?e.getCustomName():null;
            var shade=identity(label);
            if(shade==null)continue;
            int body=LividIdentity.below(e.getX(),e.getY(),e.getZ(),bodies);
            if(body!=-1)claim(body,shade);
        }
        conflicting.forEach(identities::remove);
        if(identities.values().stream().distinct().limit(2).count()>=2)fightSeen=true;
        selected=fightSeen?roof(mc):null;
        int id=LividIdentity.selected(selected,identities);
        target=id==-1?null:mc.level.getEntity(id) instanceof LivingEntity living?living:null;
        title=target==null?"":selected.title()+" Livid";
    }
    private static boolean relevant(Entity entity){
        if(entity instanceof LivingEntity && !(entity instanceof ArmorStand))return true;
        Component text=entity instanceof Display.TextDisplay display?display.getText():entity.getCustomName();
        return text!=null && text.getString().toLowerCase(java.util.Locale.ROOT).contains("livid");
    }
    private static void claim(int id,LividIdentity.Shade shade){
        if(shade==null)return;
        var old=identities.putIfAbsent(id,shade);
        if(old!=null && old!=shade)conflicting.add(id);
    }
    private static LividIdentity.Shade identity(Component label){
        if(label==null)return null;
        var styled=label.visit((style,text)->{
            if(!text.toLowerCase(java.util.Locale.ROOT).contains("livid") || style.getColor()==null)return Optional.<Integer>empty();
            return Optional.of(style.getColor().getValue());
        },Style.EMPTY).orElse(null);
        return LividIdentity.label(label.getString(),styled);
    }
    private static LividIdentity.Shade roof(Minecraft mc){
        if(ceiling!=null && DungeonGrid.loaded(mc.level,ceiling.getX(),ceiling.getZ())){
            var known=dye(mc.level.getBlockState(ceiling).getBlock());if(known!=null)return known;
        }
        ceiling=null;
        for(int radius=0;radius<=2;radius++)for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++){
            if(Math.max(Math.abs(dx),Math.abs(dz))!=radius)continue;
            for(int distance=0;distance<18;distance++){
                int y=distance<5?108+distance:112-distance;
                cursor.set(1005+dx,y,42+dz);
                if(!DungeonGrid.loaded(mc.level,cursor.getX(),cursor.getZ()))continue;
                var shade=dye(mc.level.getBlockState(cursor).getBlock());
                if(shade!=null){ceiling=cursor.immutable();return shade;}
            }
        }
        return null;
    }
    private static LividIdentity.Shade dye(Block block){
        return COLORS.get(block);
    }
    private static Map<Block,LividIdentity.Shade> blockColors(){
        Map<Block,LividIdentity.Shade> map=new java.util.IdentityHashMap<>();
        String[] dyes={"white","magenta","red","gray","green","lime","blue","purple","yellow","pink","light_gray"};
        var shades=LividIdentity.Shade.values();
        for(int i=0;i<dyes.length;i++)for(String material:List.of("wool","stained_glass","stained_glass_pane")){
            Block block=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(dyes[i]+"_"+material));
            if(block!=null)map.put(block,i<shades.length?shades[i]:i==9?LividIdentity.Shade.CROSSED:LividIdentity.Shade.DOCTOR);
        }
        return map;
    }
}
