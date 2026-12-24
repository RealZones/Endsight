package com.endsight.profile;

import com.google.gson.*;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/**
 * Accessories Dragsim's wiki lists but its catalog does not, added to a copy of the catalog.
 *
 * The catalog stopped taking new accessories around the Wormhole update. On 2026-12-09 a
 * player holding every catalog accessory was told nothing was missing while the wiki listed
 * 31 more (the Endstone and Obsidian lines, the pickaxe line, the Rift ones, the Divines).
 * Reading the wiki on each catalog refresh is what makes new ones appear without a release.
 *
 * Only rows the catalog lacks are added, and only accessories, so every other reader of the
 * catalog (prices, drop alerts, Looks) sees exactly what it saw before plus a few names.
 */
public final class WikiAccessories {
    private static final Set<String> ACCESSORY=Set.of("ACCESSORY","TALISMAN","RING","ARTIFACT","RELIC","CLOAK");
    private WikiAccessories() {}

    /** The catalog with the wiki's extra accessories in. Never mutates either argument. */
    public static JsonObject merge(JsonObject catalog,JsonObject wiki) {
        JsonObject known=object(catalog,"items"),wikiItems=object(wiki,"items");
        Map<String,JsonObject> rows=new TreeMap<>();
        for(var entry:wikiItems.entrySet()) if(entry.getValue().isJsonObject()) {
            JsonObject item=entry.getValue().getAsJsonObject();
            if(ACCESSORY.contains(text(item,"category","")) && !known.has(entry.getKey())
                    && ProfileCollection.rank(text(item,"tier",""))>=0) rows.put(entry.getKey(),item);
        }
        if(rows.isEmpty()) return catalog;

        // Families: the wiki has none for the new lines, so recipes decide. A recipe that turns
        // one accessory into another (Swallowed Pickaxe -> ... -> Refurbished Pickaxe) joins
        // them, so owning the top tier counts the line once, as in game. Catalog rows keep
        // their own family; a new row that joins one takes that family.
        Map<String,String> parent=new HashMap<>();
        for(JsonElement element:array(wiki,"recipes")) {
            if(!element.isJsonObject()) continue;
            JsonObject recipe=element.getAsJsonObject();
            String out=text(recipe,"out","");
            if(!rows.containsKey(out)) continue;
            for(String input:object(recipe,"inputs").keySet())
                if(rows.containsKey(input) || ACCESSORY.contains(text(object(known,input),"category","")))
                    parent.put(root(parent,input),root(parent,out));
        }
        Map<String,List<String>> groups=new HashMap<>();
        Set<String> members=new TreeSet<>(parent.keySet()); members.addAll(rows.keySet());
        for(String id:members) groups.computeIfAbsent(root(parent,id),k -> new ArrayList<>()).add(id);
        Map<String,String> familyOf=new HashMap<>();
        for(List<String> group:groups.values()) {
            String family=null,base=null;
            for(String id:group) {
                JsonObject definition=known.has(id) ? object(known,id) : rows.get(id);
                if(known.has(id)) {
                    String declared=text(definition,"accessory_family",id);
                    if(family==null || declared.compareTo(family)<0) family=declared;
                }
                // Lowest tier names the line, so a family is named where it starts.
                if(base==null || ProfileCollection.rank(text(definition,"tier",""))<ProfileCollection.rank(text(rows.containsKey(base) ? rows.get(base) : object(known,base),"tier",""))) base=id;
            }
            for(String id:group) familyOf.put(id,family!=null ? family : base);
        }

        JsonObject items=known.deepCopy();
        for(var row:rows.entrySet()) {
            JsonObject item=row.getValue(),definition=new JsonObject();
            definition.addProperty("name",text(item,"name",title(row.getKey())));
            definition.addProperty("tier",text(item,"tier","COMMON").toUpperCase(Locale.ROOT));
            definition.addProperty("category","ACCESSORY");
            definition.addProperty("material",text(item,"material","player_head"));
            definition.addProperty("accessory_family",text(item,"accessory_family",familyOf.getOrDefault(row.getKey(),row.getKey())));
            // The wiki marks long-released items "catalogued" too, but only "available" is
            // sure; anything else still counts when owned and is just never suggested.
            if(!"available".equals(text(item,"status",""))) definition.addProperty("not_offered",true);
            if(item.has("skin")) definition.add("skin",item.get("skin"));
            items.add(row.getKey(),definition);
        }
        JsonObject merged=catalog.deepCopy();
        merged.add("items",items);
        return merged;
    }

    private static String root(Map<String,String> parent,String id) {
        parent.putIfAbsent(id,id);
        while(!parent.get(id).equals(id)) { parent.put(id,parent.get(parent.get(id))); id=parent.get(id); }
        return id;
    }
}
