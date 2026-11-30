package com.endsight.profile;

import com.google.gson.*;
import net.minecraft.network.chat.Component;
import java.util.*;
import static com.endsight.profile.ProfileData.*;

/**
 * The value lines under an item's tooltip on /pv.
 *
 * This used to also price whatever you hovered in any inventory, one request per item
 * to the price service. Hover prices belong to the separate market mod, so that part was
 * taken out; /pv already has every item's value in its own answer and only needs these lines.
 */
public final class TooltipPrices {
    private TooltipPrices() { }

    /** Tooltip lines for one answer from the price service: what the item is worth and where
     *  that number came from. "From craft cost" is a different claim from "from 20 matching
     *  sales", so the source is always shown. Empty when there is no price. An answer from
     *  the earlier price server, which had no "value", still reads through its median and
     *  craft fields. */
    public static List<Component> lines(JsonObject value,int count) {
        List<Component> out=new ArrayList<>();
        double unit=number(value,"value",Double.NaN);
        if(Double.isFinite(unit)) {
            out.add(Component.literal("Value: "+ProfileFormat.compact(unit)+" coins").withColor(0xB5A6FF));
            String method=text(value,"method","");
            if(!method.isEmpty()) out.add(Component.literal("From "+method).withColor(0x9699A7));
            // A skin, dye or pet skin on the item is part of its value; say which and how much.
            for(JsonElement applied:array(value,"applied")) if(applied.isJsonObject()) {
                JsonObject a=applied.getAsJsonObject(); double v=number(a,"value",Double.NaN);
                out.add(Component.literal("Includes "+text(a,"name","applied skin")+(Double.isFinite(v) ? " · "+ProfileFormat.compact(v) : " · no price")).withColor(0x9699A7));
            }
            if(bool(value,"cosmetic")) out.add(Component.literal("Skin or dye · cosmetic value").withColor(0x9699A7));
            if(count>1) out.add(Component.literal("Stack: "+ProfileFormat.compact(unit*count)+" coins").withColor(0x9699A7));
            return out;
        }
        double median=number(object(value,"matching_variant"),"median",Double.NaN);
        double craft=number(object(value,"craft_cost"),"value",Double.NaN);
        double base=number(object(object(value,"craft_cost"),"base"),"value",Double.NaN);
        if(Double.isFinite(median)) out.add(Component.literal("Median: "+ProfileFormat.compact(median)+" coins").withColor(0xB5A6FF));
        if(Double.isFinite(craft)) out.add(Component.literal("Craft: "+ProfileFormat.compact(craft)+" coins").withColor(0x71CBCD));
        else if(Double.isFinite(base)) {
            out.add(Component.literal("Base craft: "+ProfileFormat.compact(base)+" coins").withColor(0x71CBCD));
            out.add(Component.literal("Upgrades unpriced").withColor(0x9699A7));
        }
        return out;
    }
}
