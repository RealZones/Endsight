package com.endsight.profile;

import com.google.gson.JsonObject;
import java.util.*;

/** Stable families keep related mobs together even as their kill counts change. */
public final class ProfileBestiary {
    private ProfileBestiary() { }
    private static final List<String> GROUPS=List.of("End island","Slayer","Dragons","Dungeons","Mining","Other");
    private static final List<String> END=List.of("ENDSTONE_PROTECTOR","WARDEN","SPECIAL_ZEALOT","NEST_ZEALOT","NEST_ZEALOT_BRUISER",
            "NEST_WATCHER","NEST_DEFENDER","NEST_ENDERMITE","NEST_ENDERMAN_42","NEST_ENDERMAN_50","VOIDLING_FANATIC","VOIDLING_EXTREMIST");
    private static final List<String> SLAYER=List.of("CRYPT_GHOUL","GOLDEN_GHOUL","REVENANT_SYCOPHANT","REVENANT_CHAMPION",
            "DEFORMED_REVENANT","REVENANT_HORROR","CORRUPTED_REVENANT","VOIDLING_DEVOTEE","VOIDLING_RADICAL","VOIDCRAZED_MANIAC","VOIDGLOOM_SERAPH","RIFT_SLIMELING","RIFTBORN_SERAPH",
            "VOIDBOUND_I","VOIDBOUND_II","VOIDBOUND_III","ENDERMAULER","NIHIL");
    private static final List<String> OTHER=List.of("THE_DISTURBED","GOOP");
    private static String key(String id) { return id.toUpperCase(Locale.ROOT).replaceFirst("_MOB$",""); }
    public static String group(String id) {
        String key=key(id);
        // Dungeon zombies are dungeon mobs; a generic zombie substring used to file
        // them with Revenants and leave most of their floor-mates in Other.
        if(key.startsWith("DUNGEON_")) return "Dungeons";
        if(key.endsWith("_DRAGON")) return "Dragons";
        if(SLAYER.contains(key) || key.startsWith("REVENANT") || key.startsWith("VOIDGLOOM") || voidboundTier(key)>0) return "Slayer";
        if(END.contains(key) || key.startsWith("NEST_") || key.contains("ZEALOT") || key.contains("ENDERMAN")) return "End island";
        if(key.startsWith("MINE_") || key.contains("AMETHYST")) return "Mining";
        return "Other";
    }
    /** 1-5 for a Voidbound boss's bestiary key, 0 for anything else. */
    public static int voidboundTier(String id) {
        return SlayerProgress.voidboundTier(key(id));
    }
    private static String label(String key) {
        // title() would read VOIDBOUND_III as "Voidbound Iii".
        if(key.startsWith("VOIDBOUND_")) return "Voidbound "+key.substring(10);
        return ProfileData.title(key.replaceFirst("^(DUNGEON_|MINE_)",""));
    }
    public static List<ProfileViewData.Group> groups(JsonObject values) {
        Map<String,JsonObject> groups=new LinkedHashMap<>();
        GROUPS.forEach(name -> groups.put(name,new JsonObject()));
        values.entrySet().forEach(entry -> groups.get(group(entry.getKey())).add(entry.getKey(),entry.getValue()));
        return groups.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
                .map(entry -> new ProfileViewData.Group(entry.getKey(),entry.getValue())).toList();
    }
    public static List<ProfileViewData.Metric> metrics(String group,JsonObject values) {
        List<String> order=switch(group) { case "End island" -> END; case "Slayer" -> SLAYER; case "Other" -> OTHER; default -> List.of(); };
        Comparator<Map.Entry<String,com.google.gson.JsonElement>> comparator=group.equals("Dragons")
                ? Comparator.comparingDouble(entry -> -entry.getValue().getAsDouble())
                : Comparator.comparingInt(entry -> { int index=order.indexOf(key(entry.getKey())); return index<0 ? Integer.MAX_VALUE : index; });
        return values.entrySet().stream().sorted(comparator.thenComparing(Map.Entry::getKey,String.CASE_INSENSITIVE_ORDER))
                .map(entry -> new ProfileViewData.Metric(entry.getKey(),label(key(entry.getKey())),entry.getValue().getAsDouble())).toList();
    }
}
