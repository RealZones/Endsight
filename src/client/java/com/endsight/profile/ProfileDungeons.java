package com.endsight.profile;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/** Catacombs and all five classes use the server catalog's Catacombs curve. */
public final class ProfileDungeons {
    private ProfileDungeons() { }
    public record Progress(String key,String label,String icon,Level level,double earned,double needed) { }
    public static List<Progress> levels(ProfileData data,JsonObject catalog) {
        JsonObject classes=object(object(data.profile,"dungeons"),"class_xp");
        List<Progress> out=new ArrayList<>();
        for(String[] entry:new String[][]{{"catacombs","Catacombs","skeleton_skull"},{"ARCHER","Archer","bow"},
                {"BERSERK","Berserk","iron_sword"},{"NECROMANCER","Necromancer","ghast_tear"},{"MAGE","Mage","blaze_rod"},{"TANK","Tank","iron_chestplate"}}) {
            double xp=entry[0].equals("catacombs") ? number(object(data.profile,"skills"),"catacombs",0) : number(classes,entry[0],0);
            if(entry[0].equals("NECROMANCER")) xp=Math.max(xp,number(classes,"HEALER",0));
            JsonArray curve=array(object(catalog,"progression"),"catacombs");
            Level level=curve.isEmpty() ? new Level(-1,0,xp,false) : ProfileData.level("catacombs",xp,catalog);
            double start=level.level()>0 ? curve.get(level.level()-1).getAsDouble() : 0;
            double end=level.level()<0 || level.maxed() ? start : curve.get(level.level()).getAsDouble();
            out.add(new Progress(entry[0],entry[1],entry[2],level,Math.max(0,xp-start),Math.max(0,end-start)));
        }
        return List.copyOf(out);
    }
}
