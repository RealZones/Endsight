package com.endsight.dungeon;

import com.endsight.dragons.DragonTimer;
import com.endsight.hud.HudLayout;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Observes resting skull displays and marks their projected arrival during the Blood Room. */
final class BloodSpawn {
    private record Track(BloodFlight flight, Entity entity, BloodFlight.Point origin) { }
    private static final Map<Integer,Track> flights=new HashMap<>();
    private static final List<Display.ItemDisplay> nearby=new ArrayList<>(64);
    private static final Map<Integer,BloodFlight.Point> retired=new HashMap<>();
    private static Object world;
    private static int ticks;
    private static boolean watching,finished;
    private static String text="";
    private BloodSpawn() { }
    private static void reset() {flights.clear();retired.clear();nearby.clear();watching=false;finished=false;text="";}
    private static void message(String raw) {
        String line=BloodRoomLogic.plain(raw);
        if(DragonTimer.isPlayerChat(line))return;
        if(DungeonContext.startsRun(line) || line.startsWith("Warping to") || line.startsWith("Moving you to")
                || line.startsWith("Sending you to") || line.startsWith("Teleporting to") || line.startsWith("Dungeon Cleared!")) {reset();return;}
        if(BloodRoomLogic.door(line)) {watching=true;finished=false;}
        if(!line.startsWith("[BOSS] The Watcher:"))return;
        if(line.contains("proven yourself") || line.contains("I have more important matters")) {reset();return;}
        if(line.contains("That will be enough for now") || line.contains("That will have to do")) finished=true;
        if(!finished)watching=true;
    }
    static void init(BooleanSupplier enabled) {
        ClientReceiveMessageEvents.GAME.register((m,overlay)->{if(!overlay)message(m.getString());});
        ClientReceiveMessageEvents.GAME_CANCELED.register((m,overlay)->{if(!overlay)message(m.getString());});
        ClientTickEvents.END_CLIENT_TICK.register(mc->{
            ticks++;
            if(mc.level!=world){world=mc.level;reset();}
            if(!enabled.getAsBoolean() || mc.level==null || mc.player==null || !DungeonContext.active()){reset();return;}
            if(!watching)return;
            nearby.clear();
            mc.level.getEntities(EntityType.ITEM_DISPLAY,mc.player.getBoundingBox().inflate(32),
                    e->nearby.size()<96 && carrier(e),nearby);
            int soonest=Integer.MAX_VALUE;
            for(Display.ItemDisplay entity:nearby){
                // The interpolation target is the received server position. Render
                // smoothing invents intermediate steps and cannot measure this flight.
                var interpolation=entity.getInterpolation();
                var position=interpolation==null?entity.position():interpolation.position();
                var point=new BloodFlight.Point(position.x,position.y,position.z);
                Track track=flights.get(entity.getId());
                if(track==null){
                    var previous=retired.get(entity.getId());
                    if(previous!=null && point.distance(previous)>.01)continue;
                    retired.remove(entity.getId());
                    if(!finished && flights.size()<64)flights.put(entity.getId(),new Track(new BloodFlight(point,ticks),entity,point));
                    continue;
                }
                var prediction=track.flight.observe(point,ticks);
                if(prediction==null)continue;
                soonest=Math.min(soonest,prediction.ticksLeft());
                var destination=prediction.destination();
                Gizmos.cuboid(new net.minecraft.world.phys.AABB(destination.x()-.4,destination.y()-.05,destination.z()-.4,
                        destination.x()+.4,destination.y()+.05,destination.z()+.4),GizmoStyle.strokeAndFill(Theme.accent(),1.5f,Theme.accent()&0x18FFFFFF));
            }
            var entries=flights.entrySet().iterator();
            while(entries.hasNext()){
                var entry=entries.next();var track=entry.getValue();
                if(!track.entity.isAlive() || track.flight.expired(ticks)){
                    // A paused head must not be mistaken for a new launch point.
                    // Reused displays may rearm once they return to their original rest.
                    if(track.entity.isAlive() && retired.size()<128)retired.put(entry.getKey(),track.origin);
                    entries.remove();
                }
            }
            if(ticks%20==0)retired.keySet().removeIf(id->mc.level.getEntity(id)==null);
            text=soonest==Integer.MAX_VALUE?"":"Spawn ~"+soonest/20+"."+(soonest%20)/2+"s";
        });
        HudLayout.register("dungeon.bloodSpawn","Blood spawn",.5f,.40f,(g,font,x,y,sample)->{
            String shown=sample?"Spawn ~0.8s":text;
            if(g!=null)g.text(font,shown,x,y,Theme.text(),true);
            return new int[]{font.width(shown),shown.isEmpty()?0:9};
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight","blood_spawn"),(g,delta)->{
            var mc=net.minecraft.client.Minecraft.getInstance();
            if(enabled.getAsBoolean() && !text.isEmpty() && !mc.options.hideGui && DungeonContext.active())HudLayout.draw("dungeon.bloodSpawn",g,mc.font,false);
        });
    }
    private static boolean head(ItemStack item) {
        return item.is(Items.PLAYER_HEAD)||item.is(Items.SKELETON_SKULL)||item.is(Items.WITHER_SKELETON_SKULL)
                ||item.is(Items.ZOMBIE_HEAD)||item.is(Items.CREEPER_HEAD)||item.is(Items.PIGLIN_HEAD);
    }
    private static boolean carrier(Display.ItemDisplay display){
        if(!display.isAlive() || display.getVehicle()!=null || !head(display.getItemStack()) || watcher(display))return false;
        for(Entity passenger:display.getPassengers())if(watcher(passenger))return false;
        return true;
    }
    private static boolean watcher(Entity entity){
        var label=entity instanceof Display.TextDisplay display?display.getText():entity.getCustomName();
        return label!=null && BloodRoomLogic.plain(label.getString()).equalsIgnoreCase("The Watcher");
    }
}
