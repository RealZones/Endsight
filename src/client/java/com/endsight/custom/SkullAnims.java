package com.endsight.custom;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Skyblock's animated head skins and their colour variants (Sorrow Samurai comes in
 * eighteen), from meowdding's skull list (MIT, the same data SkyOcean animates with).
 *
 * A head is animated by what it shows, not by its name: any skin whose texture is one of
 * an animated skin's frames plays that skin's frames. Dragsim copied many of Skyblock's
 * skins texture for texture (its Sorrowful Samurai is Sorrow Samurai Black), so its heads
 * animate without a list of which is which. Textures are compared by the skin file they
 * point at, since the same skin is encoded with different timestamps.
 *
 * Variants are skins whose ids share a stem: SORROW_SAMURAI_BLACK and _BLACK_ICE.
 */
public final class SkullAnims {

    private static final String URL = "https://raw.githubusercontent.com/meowdding/meowdding-repo/master/repo/skyocean/skulls.json";
    private static final long WEEK = 7L * 24 * 3600_000;

    record Anim(String key, int ticks, List<String> textures) {
    }

    private static volatile Map<String, Anim> byKey = Map.of();
    /** Skin file hash -> the animated skin it is a frame of. */
    private static volatile Map<String, Anim> byTexture = Map.of();
    /** Skin key -> its family's keys, in file order, for the ones with more than one. */
    private static volatile Map<String, List<String>> families = Map.of();
    private static volatile Map<String, String> stems = Map.of();
    private static boolean asked;
    private static volatile List<Looks.Look> skins = List.of();

    private static volatile List<Looks.Look> otherSkins = List.of();

    /** Skyblock's skins for things you do not wear (power orbs and the like), for Other heads. */
    static List<Looks.Look> otherSkins() {
        return otherSkins;
    }

    /** Every Skyblock helmet skin, a family once, for the Skins tab. */
    static List<Looks.Look> skins() {
        return skins;
    }

    private SkullAnims() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight").resolve("skyblock-skulls.json");
    }

    static void load() {
        if (asked) return;
        asked = true;
        CompletableFuture.runAsync(() -> {
            String body = null;
            Path f = file();
            try {
                if (Files.exists(f) && System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() < WEEK)
                    body = Files.readString(f);
            } catch (Exception ignored) {
            }
            if (body == null) {
                try {
                    HttpResponse<String> r = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build()
                            .send(HttpRequest.newBuilder(URI.create(URL)).timeout(Duration.ofSeconds(30))
                                    .header("User-Agent", "Endsight").GET().build(), HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) {
                        body = r.body();
                        Files.createDirectories(f.getParent());
                        Files.writeString(f, body);
                    }
                } catch (Exception ignored) {
                }
                // Offline: a stale copy still animates.
                if (body == null) try { if (Files.exists(f)) body = Files.readString(f); } catch (Exception ignored) { }
            }
            // Offline with no saved copy: the variants shipped with the mod still load.
            build(body != null ? body : "{}");
        });
    }

    private static void build(String body) {
        JsonObject root = JsonParser.parseString(body).getAsJsonObject();
        Map<String, Anim> keys = new HashMap<>(), tex = new HashMap<>();
        List<String> order = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            List<String> frames = new ArrayList<>();
            for (JsonElement t : o.getAsJsonArray("textures")) {
                String s = t.getAsString();
                frames.add(s.substring(s.indexOf(':') + 1));
            }
            if (frames.isEmpty()) continue;
            int ticks = o.has("ticks") ? Math.max(1, o.get("ticks").getAsInt()) : 2;
            Anim a = new Anim(e.getKey(), ticks, frames);
            keys.put(e.getKey(), a);
            order.add(e.getKey());
            if (frames.size() > 1) for (String t : frames) {
                String h = hash(t);
                if (h != null) tex.putIfAbsent(h, a);
            }
        }
        Map<String, String> wikiStem = new HashMap<>();
        mergeWiki(keys, tex, order, wikiStem);
        // Families: the shortest stem of two or more words that another skin shares. That
        // keeps one skin's sets together (Warden Spartan's 20 colours of 16, Fermento
        // Ultimate's crops), where dropping only the last word split each set apart.
        Map<String, Integer> counts = new HashMap<>();
        for (String k : order) {
            String[] w = k.split("_");
            for (int n = 2; n < w.length; n++) counts.merge(String.join("_", java.util.Arrays.copyOf(w, n)), 1, Integer::sum);
        }
        Map<String, String> stemOf = new HashMap<>();
        Map<String, List<String>> fam = new java.util.LinkedHashMap<>();
        for (String k : order) {
            String[] w = k.split("_");
            String s = wikiStem.get(k);
            for (int n = 2; n < w.length && s == null; n++) {
                String c = String.join("_", java.util.Arrays.copyOf(w, n));
                if (counts.getOrDefault(c, 0) >= 2) s = c;
            }
            if (s == null) continue;
            stemOf.put(k, s);
            fam.computeIfAbsent(s, x -> new ArrayList<>()).add(k);
        }
        // Named by everything the members share: NECRON_DIAMOND_KNIGHT, not NECRON_DIAMOND.
        for (List<String> members : fam.values()) {
            String[] first = members.get(0).split("_");
            int n = first.length;
            for (String m : members) {
                String[] w = m.split("_");
                int i2 = 0;
                while (i2 < Math.min(n, w.length) && w[i2].equals(first[i2])) i2++;
                n = i2;
            }
            if (members.size() > 1 && n == first.length) n--;
            String name = String.join("_", java.util.Arrays.copyOf(first, Math.max(1, n)));
            for (String m : members) stemOf.put(m, name);
        }
        Map<String, List<String>> byMember = new HashMap<>();
        for (List<String> members : fam.values()) for (String k : members) byMember.put(k, members);
        // The looks: one per skin, a family once (its first), named after the family.
        List<Looks.Look> looks = new ArrayList<>(), other = new ArrayList<>();
        for (String k : order) {
            if (k.startsWith("PET_SKIN")) continue;
            List<String> members = byMember.get(k);
            if (members != null && !members.get(0).equals(k)) continue;
            String stem = stemOf.get(k);
            String name = Looks.pretty((members != null && stem != null ? stem : k).toLowerCase());
            boolean worn = !Looks.notWorn(k);
            (worn ? looks : other).add(new Looks.Look("skull:" + k, name, worn ? Looks.Source.SKINS : Looks.Source.OTHER,
                    "minecraft:player_head", null, keys.get(k).textures().get(0), null));
        }
        looks.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        other.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        Minecraft.getInstance().execute(() -> {
            byKey = keys;
            byTexture = tex;
            families = byMember;
            stems = stemOf;
            skins = looks;
            otherSkins = other;
            Looks.listsChanged();
            Customize.changed();
        });
    }

    private static final Pattern TEXTURE = Pattern.compile("texture/([0-9a-fA-F]+)");
    private static final Map<String, String> HASHES = new java.util.concurrent.ConcurrentHashMap<>();

    /** The skin file a texture value points at, the part that is the same however it was encoded. */
    static String hash(String texture) {
        if (texture == null) return null;
        return HASHES.computeIfAbsent(texture, t -> {
            try {
                String json = new String(Base64.getMimeDecoder().decode(t), StandardCharsets.UTF_8);
                Matcher m = TEXTURE.matcher(json);
                return m.find() ? m.group(1).toLowerCase() : "";
            } catch (IllegalArgumentException e) {
                return "";
            }
        });
    }

    /** The animated skin this texture is a frame of, or null. */
    static Anim of(String texture) {
        if (byTexture.isEmpty() || texture == null) return null;
        String h = hash(texture);
        return h == null || h.isEmpty() ? null : byTexture.get(h);
    }

    /** The frame to show now, or the texture itself when it does not move. */
    static String now(String texture) {
        Anim a = of(texture);
        if (a == null) return texture;
        // Every frame is its own skin download. Until all of them are in, hold the first
        // frame: playing early showed a Steve head on each frame not fetched yet.
        if (!ready(a)) return a.textures().get(0);
        long tick = System.currentTimeMillis() / 50;
        return a.textures().get((int) ((tick / a.ticks()) % a.textures().size()));
    }

    private static final Map<String, java.util.concurrent.atomic.AtomicInteger> LOADING = new java.util.concurrent.ConcurrentHashMap<>();

    /** Starts every frame of an animation downloading the first time it is shown; true once all are in. */
    private static boolean ready(Anim a) {
        var left = LOADING.computeIfAbsent(a.key(), k -> {
            var n = new java.util.concurrent.atomic.AtomicInteger(a.textures().size());
            var skins = Minecraft.getInstance().getSkinManager();
            for (String t : a.textures())
                skins.get(Looks.profile(t).partialProfile()).whenComplete((r, e) -> n.decrementAndGet());
            return n;
        });
        return left.get() <= 0;
    }

    static boolean animated(String texture) {
        return of(texture) != null;
    }

    /** The skin's variants as looks (its own first), or an empty list when it has none. */
    static List<Looks.Look> variants(String texture) {
        String key = keyOf(texture);
        if (key == null) return List.of();
        List<String> members = families.get(key);
        // Pet skins come in families too (Golden Dragon's ages), but none of them is a helmet.
        if (members == null || members.size() < 2 || key.startsWith("PET_SKIN")) return List.of();
        String stem = stems.get(key);
        List<Looks.Look> out = new ArrayList<>();
        for (String k : members) {
            Anim a = byKey.get(k);
            if (a == null) continue;
            String name = Looks.pretty(k.toLowerCase());
            out.add(new Looks.Look("skull:" + k, name, Looks.Source.SKINS, "minecraft:player_head", null, a.textures().get(0), null));
        }
        return out;
    }

    /**
     * The variants shipped in endsight_skins/skin_variants.json (from the Skyblock wiki's
     * image pages; tools/skyblock_skins/variants.py), for the skins no data repo has in
     * full: Chaos Terror, Elven Helix and the rest. Each replaces whatever the skull list had
     * for that skin, since a partial set from there (Harvester's 91 of 117) is the problem
     * being fixed. A frame is a Mojang texture hash, made into the head texture value here.
     */
    private static void mergeWiki(Map<String, Anim> keys, Map<String, Anim> tex, List<String> order, Map<String, String> stem) {
        try {
            // Straight from the mod's own jar: this runs while the game is still starting,
            // before its resource manager exists (reading through it failed silently and every
            // one of these skins came up with no variants).
            var stream = SkullAnims.class.getResourceAsStream("/assets/endsight_skins/skin_variants.json");
            if (stream == null) return;
            JsonObject root;
            try (var in = new java.io.InputStreamReader(stream, StandardCharsets.UTF_8)) {
                root = JsonParser.parseReader(in).getAsJsonObject();
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("skins").entrySet()) {
                String id = e.getKey();
                order.removeIf(k -> k.equals(id) || k.startsWith(id + "_"));
                keys.keySet().removeIf(k -> k.equals(id) || k.startsWith(id + "_"));
                // And the frame lookups pointing at the entries just removed, or a frame shared
                // with the old partial set still finds the old entry (Harvester showed 0 of 117).
                tex.values().removeIf(a -> a.key().equals(id) || a.key().startsWith(id + "_"));
                for (JsonElement ve : e.getValue().getAsJsonObject().getAsJsonArray("variants")) {
                    JsonObject v = ve.getAsJsonObject();
                    String key = id + "_" + v.get("name").getAsString().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]+", "_");
                    List<String> frames = new ArrayList<>();
                    for (JsonElement f : v.getAsJsonArray("frames")) frames.add(texture(f.getAsString()));
                    Anim a = new Anim(key, Math.max(1, v.get("ticks").getAsInt()), frames);
                    keys.put(key, a);
                    order.add(key);
                    // Its family is its skin, by id: the Fox, Penguin and Seal hoodies share
                    // two words and would otherwise be one family.
                    stem.put(key, id);
                    if (frames.size() > 1) for (String t : frames) tex.put(hash(t), a);
                }
            }
        } catch (Exception ex) {
            System.err.println("[Endsight] skin variants unreadable: " + ex);
        }
    }

    /** A head texture value for a Mojang skin hash, the same shape the game's own profiles carry. */
    static String texture(String hash) {
        String json = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/" + hash + "\"}}}";
        return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /** The first frame of the skin this texture belongs to, so any frame matches its variant chip. */
    static String variantFirst(String texture) {
        String key = keyOf(texture);
        Anim a = key == null ? null : byKey.get(key);
        return a == null ? texture : a.textures().get(0);
    }

    /**
     * The skull list's entry for a skin item id, as the key its family is listed under:
     * NECRON_DIAMOND_KNIGHT (the skin item) is NECRON_DIAMOND_KNIGHT_BLACK and its variants.
     */
    static String leaderFor(String id) {
        if (byKey.isEmpty()) return null;
        String hit = byKey.containsKey(id) ? id : null;
        if (hit == null) for (String k : byKey.keySet()) if (k.startsWith(id + "_")) { hit = k; break; }
        if (hit == null) return null;
        List<String> members = families.get(hit);
        return members == null ? hit : members.get(0);
    }

    static String firstTexture(String key) {
        Anim a = byKey.get(key);
        return a == null ? null : a.textures().get(0);
    }

    /** The family's name, "Sorrow Samurai". */
    static String family(String texture) {
        String key = keyOf(texture);
        String stem = key == null ? null : stems.get(key);
        return stem == null ? "" : Looks.pretty(stem.toLowerCase());
    }

    /** Which skull a texture is, animated or not: by its first frame for still ones too. */
    private static String keyOf(String texture) {
        Anim a = of(texture);
        if (a != null) return a.key();
        String h = hash(texture);
        if (h == null || h.isEmpty() || byKey.isEmpty()) return null;
        if (firstFrames == null || firstFramesOf != byKey) {
            Map<String, String> m = new HashMap<>();
            for (Anim s : byKey.values()) m.putIfAbsent(hash(s.textures().get(0)), s.key());
            firstFrames = m;
            firstFramesOf = byKey;
        }
        return firstFrames.get(h);
    }

    private static Map<String, String> firstFrames;
    private static Map<String, Anim> firstFramesOf;
}
