package com.endsight.profile;

import com.google.gson.*;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/** Catalog suggestions never enter the owned-asset list or valuation requests. */
public final class ProfileCollection {
    public final ProfileData data;
    public final JsonObject catalog;
    public final List<ProfileData.Item> accessories, missingAccessories, pets, missingPets;
    private static final List<String> TIERS=List.of("COMMON","UNCOMMON","RARE","EPIC","LEGENDARY","MYTHIC","DIVINE","SPECIAL","VERY_SPECIAL");
    // The public catalog lists accessories nobody can get yet, and suggesting them makes every
    // profile look incomplete. Only Floors 1 and 2 are out (2026-11-26), so this is the Floor 3-5
    // chest drops and what is crafted from them, plus retired ones. Checked against the 232
    // saved top profiles: no regular player owns any of them. The wiki's own
    // status lags (it still marks Floor 2 drops unreleased), so it is not read here.
    // Auto Recombobulator used to be listed but is out now; 59 of those players own one.
    private static final Set<String> UNRELEASED_ACCESSORIES=Set.of(
            "blood_lust_talisman","blood_lust_artifact",        // Floor 3
            "boneguard_emblem","boneguard_crest","colossus_sigil", // Floor 4
            "heart_of_the_abyss","starward_signet",             // Floor 5
            "treasure_talisman","treasure_ring","treasure_artifact", // Floor 4+ secrets
            "scarf_thesis","scarf_grimoire",                    // Scarf tiers past Floor 2's Studies
            "dragon_slayer_talisman");                          // retired
    private static final Set<String> UNRELEASED_PETS=Set.of("blaze","blue_whale");
    // Players own Phoenixes but the public catalog does not list the
    // pet or its head texture yet, so it is added here with a vanilla icon standing in.
    // A catalog entry of the same name wins once Dragsim publishes one. The catalog's
    // ability list does carry pet_immortal_phoenix, so its tooltip can show that.
    private static final Map<String,JsonElement> EXTRA_PETS=Map.of("phoenix",JsonParser.parseString(
            "{\"display\":\"Phoenix\",\"rarities\":[\"LEGENDARY\"],\"material\":\"minecraft:fire_charge\",\"abilities\":[\"pet_immortal_phoenix\"]}"));
    public static int rank(String rarity) { return TIERS.indexOf(rarity.toUpperCase(Locale.ROOT)); }
    /** A pet's catalog entry, or the stand-in above for one the catalog does not list yet. */
    public static JsonObject petDefinition(JsonObject catalog,String type) {
        JsonObject listed=object(object(catalog,"pets"),type);
        JsonElement extra=EXTRA_PETS.get(type);
        return listed.isEmpty() && extra!=null ? extra.getAsJsonObject() : listed;
    }
    public ProfileCollection(ProfileData data,JsonObject catalog) {
        this.data=data; this.catalog=catalog;
        JsonObject definitions=object(catalog,"items");
        Map<String,ProfileData.Item> owned=new TreeMap<>(); Map<String,Integer> families=new HashMap<>();
        for(ProfileData.Item item:data.assets) {
            JsonObject definition=object(definitions,item.entry());
            if(!accessory(definition)) continue;
            owned.putIfAbsent(item.entry(),item);
            families.merge(family(item.entry(),definition),rank(text(definition,"tier",item.rarity())),Math::max);
        }
        Comparator<ProfileData.Item> byName=Comparator.comparing(ProfileData.Item::name,String.CASE_INSENSITIVE_ORDER).thenComparing(ProfileData.Item::entry);
        accessories=owned.values().stream().sorted(byName).toList();
        Map<String,String> targets=new TreeMap<>();
        for(var entry:definitions.entrySet()) if(entry.getValue().isJsonObject() && accessory(entry.getValue().getAsJsonObject())) {
            String id=entry.getKey(),family=family(id,entry.getValue().getAsJsonObject()),old=targets.get(family);
            if(UNRELEASED_ACCESSORIES.contains(id) || bool(entry.getValue().getAsJsonObject(),"not_offered")) continue;
            if(old==null || rank(text(entry.getValue().getAsJsonObject(),"tier","COMMON"))>rank(text(object(definitions,old),"tier","COMMON"))) targets.put(family,id);
        }
        List<ProfileData.Item> missing=new ArrayList<>();
        for(var target:targets.entrySet()) {
            JsonObject definition=object(definitions,target.getValue());
            if(families.getOrDefault(target.getKey(),-2)<rank(text(definition,"tier","COMMON"))) missing.add(suggestion("accessories",target.getValue(),definition,missing.size()));
        }
        missingAccessories=missing.stream().sorted(byName).toList();
        pets=data.pets.stream().sorted(Comparator.<ProfileData.Item>comparingInt(p -> bool(object(object(p.raw(),"extra"),"pet_data"),"active") ? 0 : 1).thenComparing(byName)).toList();
        Set<String> species=new HashSet<>();
        for(ProfileData.Item pet:pets) species.add(text(object(object(pet.raw(),"extra"),"pet_data"),"type","").toLowerCase(Locale.ROOT));
        List<ProfileData.Item> absent=new ArrayList<>();
        Map<String,JsonElement> known=new LinkedHashMap<>();
        for(var entry:object(catalog,"pets").entrySet()) known.put(entry.getKey(),entry.getValue());
        EXTRA_PETS.forEach(known::putIfAbsent);
        for(var entry:known.entrySet()) if(entry.getValue().isJsonObject() && !species.contains(entry.getKey().toLowerCase(Locale.ROOT))) {
            if(UNRELEASED_PETS.contains(entry.getKey().toLowerCase(Locale.ROOT))) continue;
            JsonObject pet=entry.getValue().getAsJsonObject(),def=new JsonObject();
            def.addProperty("name",text(pet,"display",title(entry.getKey())));
            String rarity="COMMON";
            for(JsonElement tier:array(pet,"rarities")) if(tier.isJsonPrimitive() && rank(tier.getAsString())>rank(rarity)) rarity=tier.getAsString();
            def.addProperty("tier",rarity); def.addProperty("category","PET");
            def.addProperty("material",text(pet,"material","minecraft:player_head"));
            ProfileData.Item item=suggestion("pets",entry.getKey()+"_pet_"+rarity.toLowerCase(Locale.ROOT),def,absent.size());
            JsonObject extra=new JsonObject(),petData=new JsonObject(); petData.addProperty("type",entry.getKey());
            extra.add("pet_data",petData); item.raw().add("extra",extra);
            if(pet.has("skin")) item.raw().add("item_skin",pet.get("skin"));
            absent.add(item);
        }
        missingPets=absent.stream().sorted(byName).toList();
    }
    private static boolean accessory(JsonObject definition) {
        // CLOAK: the Syndicate Coat is catalogued as a cloak but lives in the accessory bag
        // (10 of 252 saved profiles keep it there), so it is an MP target like any talisman.
        return Set.of("ACCESSORY","TALISMAN","RING","ARTIFACT","RELIC","CLOAK").contains(text(definition,"category",""));
    }
    private static String family(String id,JsonObject definition) { return text(definition,"accessory_family",id); }
    private static ProfileData.Item suggestion(String section,String id,JsonObject definition,int slot) {
        JsonObject raw=new JsonObject(),data=new JsonObject(); raw.addProperty("entry",id); raw.addProperty("count",1);
        raw.addProperty("material",text(definition,"material","paper"));
        data.addProperty("item_name",text(definition,"name",title(id))); data.addProperty("rarity",text(definition,"tier","COMMON"));
        data.addProperty("item_type",text(definition,"category","ITEM")); raw.add("item_data",data);
        return new ProfileData.Item("catalog/"+section,slot,raw);
    }
}
