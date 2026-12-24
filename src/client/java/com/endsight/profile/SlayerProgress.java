package com.endsight.profile;

import com.google.gson.JsonObject;
import java.util.List;

/** Slayer levels, and Voidbound Dragon Slayer worked out from its boss kills.
 *
 *  Dragsim's profile has Revenant and Voidgloom XP and levels but nothing for Voidbound
 *  (2026-12-06), only each tier's kills in the bestiary. Slayer XP per completed quest is fixed
 *  (wiki: voidbound-progression) and nothing boosts it, so kills x reward is the real XP: it
 *  reproduced every "Next LVL in" line in Fear's log for levels 1-4. */
public final class SlayerProgress {
    private SlayerProgress() { }

    /** Voidbound bestiary keys in tier order: tiers 4 and 5 are named bosses, not VOIDBOUND_IV/_V. */
    static final List<String> VOIDBOUND=List.of("VOIDBOUND_I","VOIDBOUND_II","VOIDBOUND_III","ENDERMAULER","NIHIL");
    private static final long[] REWARD={10,100,250,750,1500};
    /** Dragsim uses one level table for every slayer. Checked against 59 real Revenant and
     *  Voidgloom profiles (no mismatch) and Voidbound 2-5 from the log. Hypixel's Voidgloom
     *  table differs (10, 30, 250, 1500 ...), so it is not simply copied from there. */
    private static final long[] LEVELS={5,15,200,1_000,5_000,20_000,100_000,400_000,1_000_000};

    /** 1-5 for a Voidbound boss's bestiary key, 0 for anything else. */
    public static int voidboundTier(String key) { return VOIDBOUND.indexOf(key)+1; }

    /** Voidbound kills per tier, index 0 = tier 1. */
    public static long[] voidboundKills(JsonObject bestiary) {
        long[] kills=new long[5];
        for(int i=0;i<5;i++) kills[i]=Math.max(0,ProfileData.integer(ProfileData.object(bestiary,VOIDBOUND.get(i)),"kills",0));
        return kills;
    }

    public static long voidboundXp(long[] kills) {
        long xp=0;
        for(int i=0;i<5;i++) xp+=kills[i]*REWARD[i];
        return xp;
    }

    public static int level(long xp) {
        int level=0;
        while(level<LEVELS.length && xp>=LEVELS[level]) level++;
        return level;
    }

    /** XP still needed for the next level, or 0 at the cap. */
    public static long toNext(long xp) {
        int level=level(xp);
        return level>=LEVELS.length ? 0 : LEVELS[level]-xp;
    }
}
