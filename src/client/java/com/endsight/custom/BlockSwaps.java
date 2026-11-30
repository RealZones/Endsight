package com.endsight.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Blocks drawn as other blocks: amethyst as quartz, say. Only the model changes; the block
 * is still what the server says, so mining, collision and every parser are untouched.
 *
 * The swap happens where chunk building asks for a block's model (BlockSwapMixin). That
 * runs on the section-compile threads, so the hook reads one map that is replaced whole
 * on every change, never edited in place.
 */
public final class BlockSwaps {

    public static final class Swap {
        public Block from, to;
        public boolean on = true;

        Swap(Block from, Block to) {
            this.from = from;
            this.to = to;
        }
    }

    private static final List<Swap> LIST = new ArrayList<>();
    /** from -> to for the swaps that are on, rebuilt on every change. */
    private static volatile Map<Block, Block> live = Map.of();
    /** Whether swaps apply at all right now; set on the client thread, read by chunk builders. */
    private static volatile boolean active;

    private BlockSwaps() {
    }

    public static List<Swap> all() {
        return Collections.unmodifiableList(LIST);
    }

    public static Swap add() {
        // The one people ask for first.
        Swap s = new Swap(Blocks.AMETHYST_BLOCK, Blocks.QUARTZ_BLOCK);
        LIST.add(s);
        changed();
        return s;
    }

    public static void remove(Swap s) {
        LIST.remove(s);
        changed();
    }

    /** Call after editing a swap: rebuilds the map and redraws the world around you. */
    public static void changed() {
        Map<Block, Block> m = new IdentityHashMap<>();
        for (Swap s : LIST) if (s.on && s.from != s.to) m.putIfAbsent(s.from, s.to);
        live = m;
        Customize.changed();
        redraw();
    }

    /** The world's chunks hold the old models until they are compiled again. */
    static void redraw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer != null && mc.level != null) mc.levelRenderer.allChanged();
    }

    /** Called each tick: the module switch and the server gate, cached for the builder threads. */
    static void tick() {
        boolean now = Customize.on() && !live.isEmpty();
        if (now != active) {
            active = now;
            redraw();
        }
    }

    /** The block to draw instead, or null. Hot: called for every block in every section built. */
    public static Block to(Block from) {
        if (!active) return null;
        return live.get(from);
    }

    /**
     * Blocks that are a plain full cube and have an item to show: the only swaps that look
     * right, since faces next to a block are hidden by the real block's shape, not the
     * drawn one, and a slab drawn as a cube would leave see-through gaps.
     */
    static List<Block> choices() {
        List<Block> out = new ArrayList<>();
        for (Block b : BuiltInRegistries.BLOCK) {
            if (b.asItem() == Items.AIR) continue;
            try {
                if (!b.defaultBlockState().isSolidRender()) continue;
            } catch (RuntimeException e) {
                continue;
            }
            out.add(b);
        }
        out.sort((a, b) -> BuiltInRegistries.BLOCK.getKey(a).getPath().compareTo(BuiltInRegistries.BLOCK.getKey(b).getPath()));
        return out;
    }

    // ── disk, inside customize.json ──────────────────────────────────────────

    static void read(JsonObject root) {
        LIST.clear();
        if (root.has("blocks")) for (JsonElement e : root.getAsJsonArray("blocks")) {
            JsonObject o = e.getAsJsonObject();
            Block from = block(o.get("from").getAsString()), to = block(o.get("to").getAsString());
            if (from == null || to == null) continue;
            Swap s = new Swap(from, to);
            s.on = !o.has("on") || o.get("on").getAsBoolean();
            LIST.add(s);
        }
        Map<Block, Block> m = new IdentityHashMap<>();
        for (Swap s : LIST) if (s.on && s.from != s.to) m.putIfAbsent(s.from, s.to);
        live = m;
    }

    static void write(JsonObject root) {
        JsonArray a = new JsonArray();
        for (Swap s : LIST) {
            JsonObject o = new JsonObject();
            o.addProperty("from", BuiltInRegistries.BLOCK.getKey(s.from).toString());
            o.addProperty("to", BuiltInRegistries.BLOCK.getKey(s.to).toString());
            o.addProperty("on", s.on);
            a.add(o);
        }
        root.add("blocks", a);
    }

    private static Block block(String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null || !BuiltInRegistries.BLOCK.containsKey(key)) return null;
        return BuiltInRegistries.BLOCK.getValue(key);
    }
}
