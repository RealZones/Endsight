package com.endsight.profile;

import com.google.gson.*;
import java.lang.management.ManagementFactory;
import java.text.NumberFormat;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/** Presentation caches must preserve ordering/search, and refresh with the owning snapshot. */
public final class ProfileViewChecks {
    private static int checks;
    private static volatile Object consumed;
    private static void yes(boolean result,String why) { checks++;if(!result) throw new AssertionError(why); }
    private static JsonObject item(String id,String name,String rarity) {
        JsonObject item=new JsonObject(),details=new JsonObject();item.addProperty("entry",id);item.addProperty("count",3);
        details.addProperty("item_name",name);details.addProperty("rarity",rarity);item.add("item_data",details);return item;
    }
    private static ProfileData data() {
        JsonObject root=JsonParser.parseString("{\"player\":{\"player\":\"Tester\"},\"profile\":{\"inventory\":{},\"storage\":{\"0\":{},\"1\":{}},\"bestiary\":{},\"rng_meters\":{\"REVENANT\":{\"kills\":7}},\"hotd\":{\"nodes\":{\"NEW_NODE\":3}}}}").getAsJsonObject();
        JsonObject p=object(root,"profile");object(p,"inventory").add("0",item("frozen_scythe","§5Frozen Scythe","EPIC"));
        object(object(p,"storage"),"0").add("0",item("null_atom","Null Atom","DIVINE"));
        object(object(p,"storage"),"1").add("1",item("frozen_fragment","Frozen Fragment","LEGENDARY"));
        for(String key:List.of("GOLDEN_DRAGON","REVENANT","mine_end_stone","ZEALOT","other","zero")) {
            JsonObject value=new JsonObject();value.addProperty("kills",key.equals("zero") ? 0 : 12);object(p,"bestiary").add(key,value);
        }
        return new ProfileData(root);
    }
    private static List<String> referenceMetrics(JsonObject values) {
        return values.entrySet().stream().filter(e -> e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber())
                .sorted(Comparator.comparingDouble((Map.Entry<String,JsonElement> e) -> -e.getValue().getAsDouble()).thenComparing(Map.Entry::getKey,String.CASE_INSENSITIVE_ORDER))
                .map(Map.Entry::getKey).toList();
    }
    private static List<ProfileViewData.Group> referenceGroups(JsonObject values) {
        Map<String,JsonObject> groups=new LinkedHashMap<>();
        for(String name:List.of("Dragons","Slayer","Mining","End island","Other")) groups.put(name,new JsonObject());
        for(var entry:values.entrySet()) {
            String key=entry.getKey().toLowerCase(Locale.ROOT),group;
            if(key.contains("dragon")) group="Dragons";
            else if(key.contains("revenant") || key.contains("voidgloom") || key.contains("ghoul") || key.contains("zombie")) group="Slayer";
            else if(key.startsWith("mine_") || key.contains("amethyst")) group="Mining";
            else if(key.contains("nest") || key.contains("zealot") || key.contains("enderman") || key.contains("voidling") || key.contains("protector")) group="End island";
            else group="Other";
            groups.get(group).add(entry.getKey(),entry.getValue());
        }
        return groups.entrySet().stream().filter(e -> !e.getValue().isEmpty())
                .sorted(Comparator.comparingDouble((Map.Entry<String,JsonObject> e) -> -e.getValue().entrySet().stream().mapToDouble(v -> v.getValue().getAsDouble()).sum()))
                .map(e -> new ProfileViewData.Group(e.getKey(),e.getValue())).toList();
    }
    private static String originalFormat(double value,boolean compact) {
        if(!Double.isFinite(value)) return "—";
        String suffix=compact ? Math.abs(value)>=1e12 ? "T" : Math.abs(value)>=1e9 ? "B" : Math.abs(value)>=1e6 ? "M" : Math.abs(value)>=1e3 ? "K" : "" : "";
        double divisor=switch(suffix){case "T" -> 1e12;case "B" -> 1e9;case "M" -> 1e6;case "K" -> 1e3;default -> 1;};
        NumberFormat format=NumberFormat.getNumberInstance(Locale.US);format.setMaximumFractionDigits(compact ? 2 : value==Math.rint(value) ? 0 : 1);
        return format.format(value/divisor)+suffix;
    }
    public static void main(String[] args) throws Exception {
        bestiaryCompletion();
        bestiaryFamilies();
        dungeonLevels();
        petSuggestions();
        petLore();
        ProfileData data=data();var prepared=new ProfileViewData(data,new JsonObject());
        yes(prepared.pages("storage").size()==2,"All storage pages remain available");
        yes(prepared.pages("storage")==prepared.pages("storage"),"Unchanged pages reuse their plan");
        for(String type:List.of("inventory","storage","wardrobe","ender_chest")) for(String query:List.of("f","SCYTHE","legendary","null","does not exist"," ")) {
            String needle=query.toLowerCase(Locale.ROOT);
            var expected=data.containers.stream().filter(c -> type.equals("storage") || type.equals("wardrobe") ? c.id().startsWith(type+"/") : c.id().equals(type))
                    .flatMap(c -> c.slots().values().stream()).filter(it -> query.isBlank() || (it.name()+" "+it.entry()+" "+it.rarity()).toLowerCase(Locale.ROOT).contains(needle)).toList();
            yes(prepared.search(type,query).equals(expected),"Search semantics unchanged: "+type+" / "+query);
        }
        yes(prepared.search("storage","frozen")==prepared.search("storage","frozen"),"Unchanged search reuses its result");
        yes(prepared.dragons==12 && !prepared.bestiary.has("zero"),"Dragon total and nonzero bestiary values preserved");
        yes(prepared.meters.get("REVENANT").getAsDouble()==7,"RNG data retained");
        yes(prepared.unknownNodes.has("NEW_NODE"),"Future mining nodes stay visible");
        JsonObject values=new JsonObject();Random random=new Random(91);
        for(int i=0;i<240;i++) values.addProperty(List.of("dragon_","mine_","revenant_","zealot_","misc_").get(i%5)+i,random.nextInt(100));
        values.addProperty("not_a_number","x");
        yes(prepared.metrics(values).stream().map(ProfileViewData.Metric::key).toList().equals(referenceMetrics(values)),"Descending order and name ties match the previous renderer");
        values.remove("not_a_number");
        var original=referenceGroups(values);
        var cached=prepared.groups(values);
        yes(original.equals(cached),"Group categories and descending total order are identical");
        yes(prepared.groups(values)==cached,"Groups are not rebuilt each frame");
        yes(prepared.metrics(values)==prepared.metrics(values),"Metric sorting is not repeated each frame");
        var next=new ProfileViewData(data(),new JsonObject());
        yes(next.groups(values)!=cached,"A new profile snapshot gets a separate presentation cache");
        for(double value:new double[]{0,-0.0,1,-1,12.25,999.999,1000,1500000,-1234567.89,6_036_639_049L,1e12,Double.NaN,Double.POSITIVE_INFINITY}) {
            yes(ProfileFormat.number(value).equals(originalFormat(value,false)),"Full number formatting unchanged: "+value);
            yes(ProfileFormat.compact(value).equals(originalFormat(value,true)),"Compact formatting unchanged: "+value);
        }
        for(String name:List.of("plain","§5Frozen §lScythe","§zliteral","§AUpper","a§rb"))
            yes(plain(name).equals(name.replaceAll("§[0-9A-FK-ORa-fk-or]","")),"Formatting stripping unchanged");
        yes(ProfileData.number(new JsonObject(),"missing",8)==8 && !ProfileData.bool(new JsonObject(),"missing"),"Missing fields retain their fallbacks");
        // Exercise the same content cache used by the screen without a client/window.
        var tooltips=new ProfileTooltipCache();var icons=new ProfileItems(new JsonObject());var absent=new JsonObject();
        var shown=data.assets.getFirst();
        var firstTip=tooltips.get(icons,shown,absent,false,0xAAAAAA,0x777777);
        yes(firstTip==tooltips.get(icons,shown,absent,false,0xAAAAAA,0x777777),"Hovering the same item reuses the real tooltip list");
        JsonObject estimate=new JsonObject();estimate.addProperty("value",800000000);estimate.addProperty("method","manual");
        long now=System.currentTimeMillis();
        var fresh=new ProfileClient.Prices(now,now,Map.of(ProfileItems.key(shown),estimate));
        var pricedTip=tooltips.get(icons,shown,fresh.values().get(ProfileItems.key(shown)),false,0xAAAAAA,0x777777);
        yes(firstTip!=pricedTip && pricedTip.stream().anyMatch(line -> line.getString().contains("800M")),"A fresh estimate immediately rebuilds tooltip pricing");
        yes(pricedTip==tooltips.get(icons,shown,estimate,false,0xAAAAAA,0x777777),"Fresh unchanged price lines reuse their tooltip");
        var expired=new ProfileClient.Prices(now-121000,now-121000,Map.of(ProfileItems.key(shown),estimate));
        var expiredTip=tooltips.get(icons,shown,expired.fresh() ? estimate : absent,false,0xAAAAAA,0x777777);
        yes(expiredTip!=pricedTip && expiredTip.stream().anyMatch(line -> line.getString().equals("No reliable price")),"Expired estimates cannot remain in cached hover text");
        yes(expiredTip!=tooltips.get(new ProfileItems(new JsonObject()),shown,absent,false,0xAAAAAA,0x777777),"A new catalogue/item renderer invalidates cached hover content");
        // This is an allocation comparison of list preparation, not Minecraft FPS.
        if(Boolean.getBoolean("endsight.profileBenchmark")) {
            var threads=(com.sun.management.ThreadMXBean)ManagementFactory.getThreadMXBean();long id=Thread.currentThread().threadId();
            for(int i=0;i<50;i++) { consumed=referenceGroups(values);consumed=prepared.groups(values); }
            long before=threads.getThreadAllocatedBytes(id),start=System.nanoTime();
            for(int i=0;i<200;i++) { var groups=referenceGroups(values);for(var group:groups) consumed=referenceMetrics(group.values()); }
            long oldNanos=System.nanoTime()-start,oldBytes=threads.getThreadAllocatedBytes(id)-before;
            for(var group:cached) prepared.metrics(group.values());
            before=threads.getThreadAllocatedBytes(id);start=System.nanoTime();
            for(int i=0;i<200;i++) for(var group:prepared.groups(values)) consumed=prepared.metrics(group.values());
            long newNanos=System.nanoTime()-start,newBytes=threads.getThreadAllocatedBytes(id)-before;
            System.out.println("PROFILE_PREPARATION_BENCHMARK old_ns="+oldNanos+" new_ns="+newNanos+" old_bytes="+oldBytes+" new_bytes="+newBytes+" iterations=200 rows=240");
        }
        System.out.println(checks+" profile presentation, search, ordering and formatting checks passed");
    }

    private static void bestiaryFamilies() {
        JsonObject values=new JsonObject();
        for(String id:List.of("NEST_ZEALOT_BRUISER","NEST_ZEALOT","SPECIAL_ZEALOT","WARDEN","ENDSTONE_PROTECTOR","GOOP","THE_DISTURBED",
                "DUNGEON_ZOMBIE_SOLDIER","DUNGEON_WITHERMANCER","VOIDCRAZED_MANIAC","RIFTBORN_SERAPH","VOIDLING_DEVOTEE","RIFT_SLIMELING")) values.addProperty(id,1);
        values.addProperty("NEST_ZEALOT",1_000_000);
        var groups=ProfileBestiary.groups(values);
        var end=groups.stream().filter(g -> g.name().equals("End island")).findFirst().orElseThrow();
        yes(ProfileBestiary.metrics(end.name(),end.values()).stream().map(ProfileViewData.Metric::key).toList()
                .equals(List.of("ENDSTONE_PROTECTOR","WARDEN","SPECIAL_ZEALOT","NEST_ZEALOT","NEST_ZEALOT_BRUISER")),"End priority survives unequal kill totals");
        yes(ProfileBestiary.group("DUNGEON_ZOMBIE_SOLDIER").equals("Dungeons") && ProfileBestiary.group("DUNGEON_WITHERMANCER").equals("Dungeons"),"All dungeon families share their own category");
        for(String id:List.of("VOIDGLOOM_SERAPH_MOB","RIFTBORN_SERAPH","VOIDCRAZED_MANIAC","VOIDLING_DEVOTEE","RIFT_SLIMELING","REVENANT_HORROR_MOB"))
            yes(ProfileBestiary.group(id).equals("Slayer"),"Slayer family: "+id);
        JsonObject voidbound=new JsonObject();
        voidbound.addProperty("NIHIL",1); voidbound.addProperty("VOIDBOUND_III",1); voidbound.addProperty("ENDERMAULER",5); voidbound.addProperty("VOIDBOUND_I",4);
        var voidboundRows=ProfileBestiary.metrics("Slayer",voidbound);
        yes(ProfileBestiary.group("ENDERMAULER").equals("Slayer") && ProfileBestiary.group("NIHIL").equals("Slayer")
                && ProfileBestiary.voidboundTier("ENDERMAULER")==4 && ProfileBestiary.voidboundTier("NIHIL")==5 && ProfileBestiary.voidboundTier("ENDERLING")==0
                && SlayerProgress.voidboundXp(SlayerProgress.voidboundKills(JsonParser.parseString("{\"VOIDBOUND_I\":{\"kills\":1},\"VOIDBOUND_II\":{\"kills\":1},\"VOIDBOUND_III\":{\"kills\":1},\"ENDERMAULER\":{\"kills\":5},\"NIHIL\":{\"kills\":0}}").getAsJsonObject()))==4110
                && SlayerProgress.level(4110)==4 && SlayerProgress.toNext(4110)==890 && SlayerProgress.level(10)==1 && SlayerProgress.toNext(10)==5
                && SlayerProgress.level(5000)==5 && SlayerProgress.level(5_000_000)==9 && SlayerProgress.toNext(5_000_000)==0
                && voidboundRows.stream().map(ProfileViewData.Metric::label).toList().equals(List.of("Voidbound I","Voidbound III","Endermauler","Nihil")),"Voidbound tiers 1-5 file as Slayer, in tier order");
        var other=groups.stream().filter(g -> g.name().equals("Other")).findFirst().orElseThrow();
        yes(ProfileBestiary.metrics(other.name(),other.values()).stream().map(ProfileViewData.Metric::key).toList().equals(List.of("THE_DISTURBED","GOOP")),"Other starts with Disturbed and Goop");
        yes(groups.stream().mapToInt(g -> g.values().size()).sum()==values.size(),"Grouping never hides a recorded mob");
    }
    private static void dungeonLevels() {
        JsonObject root=JsonParser.parseString("{\"player\":{},\"profile\":{\"skills\":{\"catacombs\":130},\"dungeons\":{\"class_xp\":{\"MAGE\":75,\"HEALER\":30,\"NECROMANCER\":60},\"completions\":{\"F7\":4,\"F5\":2}}}}").getAsJsonObject();
        JsonObject catalog=JsonParser.parseString("{\"progression\":{\"catacombs\":[50,125,235]}}").getAsJsonObject();
        var prepared=new ProfileViewData(new ProfileData(root),catalog);
        var cata=prepared.dungeonLevels.getFirst();
        yes(cata.level().level()==2 && cata.earned()==5 && cata.needed()==110,"Dungeon cards show XP within the current level");
        var mage=prepared.dungeonLevels.stream().filter(v -> v.key().equals("MAGE")).findFirst().orElseThrow();
        yes(mage.level().level()==1 && mage.earned()==25 && mage.needed()==75,"Class XP uses Catacombs thresholds");
        var necro=prepared.dungeonLevels.stream().filter(v -> v.key().equals("NECROMANCER")).findFirst().orElseThrow();
        yes(necro.level().xp()==60 && prepared.dungeonLevels.size()==6,"Legacy Healer does not duplicate Necromancer");
        yes(prepared.floorCompletions.get("F1").getAsInt()==4 && prepared.floorCompletions.get("F2").getAsInt()==2,"Dungeon completions keep Dragsim floor names");
        yes(new ProfileViewData(new ProfileData(root),new JsonObject()).dungeonLevels.getFirst().level().level()==-1,"Missing curve does not invent a dungeon level");
    }
    private static void bestiaryCompletion() {
        for(String dragon:List.of("PROTECTOR_DRAGON","GOLDEN_DRAGON","ARCANE_DRAGON","CHAOTIC_DRAGON","BERSERK_DRAGON")) {
            yes(!BestiaryProgress.maxed(dragon,199),"A dragon below 200 is incomplete: "+dragon);
            yes(BestiaryProgress.maxed(dragon,200) && BestiaryProgress.maxed(dragon,1000),"A dragon at or above 200 is maxed: "+dragon);
        }
        yes(!BestiaryProgress.maxed("ENDSTONE_PROTECTOR",500) && !BestiaryProgress.maxed("ENDSTONE_PROTECTOR",2499)
                && BestiaryProgress.maxed("ENDSTONE_PROTECTOR",2500),"Earlier Protector tiers do not imply its final tier is complete");
        yes(!BestiaryProgress.maxed("VOIDLING_FANATIC",200) && BestiaryProgress.maxed("VOIDLING_FANATIC",250),"Fanatic and dragon caps remain distinct");
        yes(BestiaryProgress.maxed("revenant_horror_mob",50),"API mob suffix and case normalize to the confirmed requirement");
        yes(!BestiaryProgress.maxed("UNCONFIRMED_MOB",1_000_000) && BestiaryProgress.cap(null)==0,"Unknown mobs never acquire a guessed cap");
        yes(!BestiaryProgress.maxed("GOLDEN_DRAGON",Double.NaN) && !BestiaryProgress.maxed("GOLDEN_DRAGON",Double.POSITIVE_INFINITY)
                && !BestiaryProgress.maxed("GOLDEN_DRAGON",-1),"Malformed kill counts cannot become completed bestiary entries");
        yes(BestiaryProgress.collectionCap("ender_stone")==50_000 && BestiaryProgress.collectionCap("rough_amethyst")==50_000
                && BestiaryProgress.collectionCap("crying_obsidian")==5_000,"Collection keys map to their final tiers");
        yes(BestiaryProgress.collectionCap("summoning_eye")==0 && BestiaryProgress.collectionCap(null)==0,"Unseen collection tiers stay unconfirmed");
        yes(!BestiaryProgress.reached(50_000,49_999) && BestiaryProgress.reached(5_000,733_677),"A collection is maxed at its final tier");
        JsonObject root=JsonParser.parseString("{\"player\":{\"player\":\"Tester\"},\"profile\":{\"collections\":"
                +"{\"obsidian\":2747774,\"summoning_eye\":7698,\"null_ovoid\":583}}}").getAsJsonObject();
        JsonObject shown=new ProfileViewData(new ProfileData(root),new JsonObject()).collections;
        yes(shown.has("obsidian") && !shown.has("summoning_eye") && !shown.has("null_ovoid"),"Only real collections are shown: "+shown);
    }

    private static void petSuggestions() {
        JsonObject catalog=JsonParser.parseString("{\"items\":{},\"pets\":{\"blaze\":{\"display\":\"Blaze\"},"
                +"\"blue_whale\":{\"display\":\"Blue Whale\",\"rarities\":[\"LEGENDARY\"]},\"wolf\":{\"display\":\"Wolf\",\"rarities\":[\"LEGENDARY\"]}}}").getAsJsonObject();
        List<String> missing=new ProfileCollection(data(),catalog).missingPets.stream().map(ProfileData.Item::name).toList();
        yes(missing.contains("Phoenix") && missing.contains("Wolf"),"Phoenix is suggested beside catalog pets: "+missing);
        yes(!missing.contains("Blue Whale") && !missing.contains("Blaze"),"Unreleased pets are never suggested: "+missing);
    }

    /** Pet tooltips follow dragsim.co: level 100 lore, its stat perks, and the Golden Dragon's own XP table. */
    private static void petLore() {
        JsonObject catalog=JsonParser.parseString("{\"items\":{},\"stats\":[{\"id\":\"health\",\"color\":\"c\",\"name\":\"Health\"}],"
                +"\"pets\":{\"goop\":{\"display\":\"Goop\",\"category\":\"combat\",\"perks\":[{\"stat\":\"health\",\"per_level\":2.0}],\"abilities\":[\"pet_slime_trail\"]},"
                +"\"golden_dragon\":{\"display\":\"Golden Dragon\",\"max_level\":200}},"
                +"\"petAbilities\":{\"pet_slime_trail\":{\"minRarity\":\"COMMON\",\"levels\":{\"1\":[\"§6Slime Trail\",\"§7Gain §b+0\"],\"100\":[\"§6Slime Trail\",\"§7Gain §b+20 ✯ Magic Find\"]}},"
                +"\"pet_immortal_phoenix\":{\"minRarity\":\"MYTHIC\",\"levels\":{\"100\":[\"§6Immortal Phoenix\",\"§7On death, reincarnate\"]}}}}").getAsJsonObject();
        JsonObject root=JsonParser.parseString("{\"player\":{\"player\":\"Tester\"},\"profile\":{\"pets\":["
                +"{\"type\":\"GOOP\",\"rarity\":\"LEGENDARY\",\"totalXp\":0,\"xpCurve\":2,\"active\":true},"
                +"{\"type\":\"PHOENIX\",\"rarity\":\"LEGENDARY\",\"totalXp\":0,\"xpCurve\":2},"
                +"{\"type\":\"GOLDEN_DRAGON\",\"rarity\":\"LEGENDARY\",\"totalXp\":"+(650+2*204075+100)+",\"xpCurve\":2}]}}").getAsJsonObject();
        var pets=new ProfileData(root).pets;var items=new ProfileItems(catalog);
        java.util.function.Function<Integer,List<String>> lore=i -> items.lore(pets.get(i)).stream().map(net.minecraft.network.chat.Component::getString).toList();
        yes(items.displayName(pets.get(0)).equals("[Lvl 100] Goop"),"Owned pets carry their level: "+items.displayName(pets.get(0)));
        yes(lore.apply(0).containsAll(List.of("Combat Pet","Health: +200","Slime Trail","Gain +20 ✯ Magic Find","MAX LEVEL","Currently summoned","LEGENDARY PET")),"Goop shows level 100 lore: "+lore.apply(0));
        yes(lore.apply(1).contains("Immortal Phoenix  Mythic") && lore.apply(1).contains("On death, reincarnate"),"A Legendary Phoenix still lists its Mythic ability: "+lore.apply(1));
        yes(items.displayName(pets.get(2)).equals("[Lvl 104] Golden Dragon") && lore.apply(2).contains("Level 104 → 105: 100 / 204,075 XP"),"Golden Dragon levels on its own table: "+lore.apply(2));
    }
}
