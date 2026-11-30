package com.endsight.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Your saved dyes: a name and a {@link Flow}. One stop is a plain colour, more is animated.
 *
 * Items point at a dye by id rather than holding a copy, so editing a dye restyles every
 * item that wears it. That is the whole reason this exists: the old customizer kept a flow
 * per item, and changing a set's colours meant editing each piece again.
 *
 * Saved inside customize.json by Customize, which owns the file.
 */
public final class Dyes {

    public static final class Dye {
        public final String id;
        public String name;
        public final Flow flow;
        /** One of Dragsim's own dyes: kept in step with its catalog, not renamed or edited. */
        public final boolean official;

        Dye(String id, String name, Flow flow) {
            this(id, name, flow, false);
        }

        Dye(String id, String name, Flow flow, boolean official) {
            this.id = id;
            this.name = name;
            this.flow = flow;
            this.official = official;
        }

        /** "Custom" for yours, "Dragsim" or "Skyblock" for the game's own, by the id's prefix. */
        public String source() {
            return id.startsWith("ds:") ? "Dragsim" : id.startsWith("sb:") ? "Skyblock" : "Custom";
        }

        public boolean animated() {
            return flow.stops.size() > 1;
        }
    }

    private static final List<Dye> LIST = new ArrayList<>();
    private static int next = 1;

    private Dyes() {
    }

    public static List<Dye> all() {
        return Collections.unmodifiableList(LIST);
    }

    public static Dye get(String id) {
        if (id == null) return null;
        for (Dye d : LIST) if (d.id.equals(id)) return d;
        return null;
    }

    /** The flow a style's dye id points at, or null when it points at nothing (deleted). */
    static Flow flow(String id) {
        Dye d = get(id);
        return d == null ? null : d.flow;
    }

    public static Dye add(String name, Flow flow) {
        Dye d = new Dye("d" + next++, name, flow);
        LIST.add(d);
        Customize.changed();
        return d;
    }

    public static Dye duplicate(Dye d) {
        Flow f = d.flow.copy();
        Dye copy = new Dye("d" + next++, freeName(d.name + " copy"), f);
        // A copy of Dragsim's dye joins your own, above Dragsim's list.
        int at = d.official ? (int) LIST.stream().filter(x -> !x.official).count() : LIST.indexOf(d) + 1;
        LIST.add(at, copy);
        Customize.changed();
        return copy;
    }

    /** Your own dyes, then Dragsim's. */
    public static List<Dye> mine() {
        return LIST.stream().filter(d -> !d.official).toList();
    }

    public static List<Dye> dragsim() {
        return LIST.stream().filter(d -> d.official).toList();
    }

    /**
     * Dragsim's dye from its catalog: the exact frames it cycles through and the ticks per
     * frame, so it moves as it does in game. Kept under "ds:<id>", so an item wearing it
     * keeps it across catalog updates, and saved, so it still draws before the catalog loads.
     */
    static void official(String id, String name, com.google.gson.JsonObject cosmetic) {
        if (cosmetic == null || !cosmetic.has("colors")) return;
        StringBuilder all = new StringBuilder();
        for (JsonElement c : cosmetic.getAsJsonArray("colors")) all.append(c.getAsString()).append(' ');
        java.util.List<Integer> frames = Flow.parseAll(all.toString());
        if (frames.isEmpty()) return;
        int tick = cosmetic.has("tick_interval") ? Math.max(1, cosmetic.get("tick_interval").getAsInt()) : 1;
        Flow f = new Flow();
        f.stops.addAll(Flow.thin(frames));
        f.bounce = false;
        // The catalog says one frame a tick, but the server steps a dye every other tick
        // (SkyOcean steps Skyblock's the same way, ticks / 2); at one a tick they ran twice
        // as fast as in game. Slower dyes give their own tick count, which is used as is.
        f.seconds = frames.size() < 2 ? 0 : Math.min(Flow.MAX_SECONDS, frames.size() * Math.max(2, tick) / 20f);
        String key = "ds:" + id;
        String label = name.endsWith(" Dye") ? name.substring(0, name.length() - 4) : name;
        Dye was = get(key);
        if (was != null) LIST.remove(was);
        Dye d = new Dye(key, label, f, true);
        if (was != null) d.flow.spread = was.flow.spread;
        LIST.add(d);
        LIST.sort((a, b) -> a.official == b.official ? 0 : a.official ? 1 : -1);
        Customize.changed();
    }

    /**
     * Skyblock's armour dyes, from the list shipped in endsight_skins/skyblock_dyes.json
     * (meowdding's dye data, MIT, notice kept in the file). Animated ones step a frame every
     * other tick, as Skyblock's do. Read-only like Dragsim's, under "sb:<id>".
     */
    static void loadSkyblock() {
        if (skyblockLoaded) return;
        skyblockLoaded = true;
        try {
            var res = net.minecraft.client.Minecraft.getInstance().getResourceManager()
                    .getResource(net.minecraft.resources.Identifier.fromNamespaceAndPath("endsight_skins", "skyblock_dyes.json"));
            if (res.isEmpty()) return;
            com.google.gson.JsonObject root;
            try (var in = new java.io.InputStreamReader(res.get().open(), java.nio.charset.StandardCharsets.UTF_8)) {
                root = com.google.gson.JsonParser.parseReader(in).getAsJsonObject();
            }
            for (var e : root.getAsJsonObject("static").entrySet()) {
                java.util.List<Integer> c = Flow.parseAll(e.getValue().getAsString());
                if (!c.isEmpty()) putSkyblock(e.getKey(), c);
            }
            for (var e : root.getAsJsonObject("animated").entrySet()) {
                StringBuilder all = new StringBuilder();
                for (JsonElement c : e.getValue().getAsJsonArray()) all.append(c.getAsString()).append(' ');
                java.util.List<Integer> c = Flow.parseAll(all.toString());
                if (!c.isEmpty()) putSkyblock(e.getKey(), c);
            }
            Customize.changed();
        } catch (Exception ex) {
            System.err.println("[Endsight] Skyblock dyes unreadable: " + ex);
        }
    }

    private static boolean skyblockLoaded;

    private static void putSkyblock(String id, java.util.List<Integer> frames) {
        Flow f = new Flow();
        f.stops.addAll(Flow.thin(frames));
        f.bounce = false;
        f.seconds = frames.size() < 2 ? 0 : Math.min(Flow.MAX_SECONDS, frames.size() * 2 / 20f);
        String key = "sb:" + id.toLowerCase(java.util.Locale.ROOT);
        String name = Looks.pretty(id.toLowerCase(java.util.Locale.ROOT).replaceFirst("^dye_", ""));
        Dye was = get(key);
        if (was != null) {
            LIST.remove(was);
            f.spread = was.flow.spread;
        }
        LIST.add(new Dye(key, name, f, true));
        LIST.sort((a, b) -> a.official == b.official ? 0 : a.official ? 1 : -1);
    }

    /** Removes the dye; items wearing it go back to their own colour. */
    public static void remove(Dye d) {
        LIST.remove(d);
        Customize.forget(d.id);
    }

    /** "Dye 4", the first number not taken. */
    public static String freeName(String base) {
        if (!taken(base) && !base.equals("Dye")) return base;
        for (int i = base.equals("Dye") ? 1 : 2; ; i++) if (!taken(base + " " + i)) return base + " " + i;
    }

    private static boolean taken(String name) {
        for (Dye d : LIST) if (d.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    /**
     * The dye for a flow loaded from an old per-item save: an existing one with the same
     * colours and motion if there is one, so a matched set becomes one dye, not four.
     */
    static Dye adopt(Flow f) {
        for (Dye d : LIST) if (same(d.flow, f)) return d;
        return add(freeName("Dye"), f);
    }

    private static boolean same(Flow a, Flow b) {
        return a.stops.equals(b.stops) && a.seconds == b.seconds && a.bounce == b.bounce && a.spread == b.spread;
    }

    // ── disk ─────────────────────────────────────────────────────────────────

    /**
     * A file without a "dyes" list is a first run (or one from before the library), which
     * gets the starter dyes, so the Item tab has something to click straight away.
     */
    static void read(JsonObject root) {
        LIST.clear();
        next = 1;
        if (!root.has("dyes")) {
            seed();
            return;
        }
        for (JsonElement e : root.getAsJsonArray("dyes")) {
            JsonObject o = e.getAsJsonObject();
            Flow f = o.has("flow") ? Flow.read(o.getAsJsonObject("flow")) : null;
            if (f == null || !o.has("id")) continue;
            String id = o.get("id").getAsString();
            boolean official = o.has("official") && o.get("official").getAsBoolean();
            LIST.add(new Dye(id, o.has("name") ? o.get("name").getAsString() : "Dye", f, official));
            if (!official) try { next = Math.max(next, Integer.parseInt(id.substring(1)) + 1); } catch (RuntimeException ignored) { }
        }
    }

    static void seed() {
        for (Flow.Preset p : Flow.PRESETS) LIST.add(new Dye("d" + next++, p.name(), p.flow().copy()));
    }

    static void write(JsonObject root) {
        JsonArray a = new JsonArray();
        for (Dye d : LIST) {
            JsonObject o = new JsonObject();
            o.addProperty("id", d.id);
            o.addProperty("name", d.name);
            o.add("flow", d.flow.write());
            if (d.official) o.addProperty("official", true);
            a.add(o);
        }
        root.add("dyes", a);
    }
}
