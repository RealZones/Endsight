package com.endsight.custom;

import com.endsight.profile.ProfileClient;
import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ResolvableProfile;

import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * What an item can be made to look like, and only what fits it: a drill gets drills, a
 * helmet gets helmets. Turning a drill into a fish was the first version's mistake.
 *
 * Made for this item: Dragsim's skins for this very item, from its catalog (head skins)
 * and its server pack (weapon skins; the pack also holds thousands of ability frames and
 * menu icons, so only the skin folders are read). Colours: the Furfsim colourways of this
 * item, shipped with the mod (endsight_skins, built by a tool from the packs). Heads, for a
 * helmet: Dragsim's and Skyblock's, sorted into helmets, hats, accessories and the rest.
 * Dyed leather, for armour. Vanilla: items of the same type.
 *
 * A look is plain data (a base item, a model, a head texture, a colour), and an item's
 * style keeps a copy of it, so an item drawn before the lists have loaded still looks right.
 */
public final class Looks {

    /**
     * The kinds of look, in the order the grid shows them under their headings. The last
     * three are off unless asked for (see {@link #onByDefault}): they are heads people only
     * occasionally want on a helmet, and together they are most of the 2,500.
     */
    public enum Source {
        OFFICIAL("Made for this item"), COLOURS("Colours"), SKINS("Skyblock skins"), HELMETS("Helmets"), HATS("Hats and cosmetics"),
        LEATHER("Dyed leather"), ACCESSORIES("Accessory heads"), OTHER("Other heads"), VANILLA("Vanilla");

        public final String label;

        Source(String label) {
            this.label = label;
        }

        public boolean onByDefault() {
            return this != ACCESSORIES && this != OTHER && this != VANILLA;
        }
    }

    /**
     * @param base   the item to draw it as, or null to keep the item's own
     * @param model  an item model id, or null for the base's own
     * @param skin   a head texture (the base64 "textures" value), or null
     * @param colour a leather colour, 0xRRGGBB, or null
     */
    public record Look(String key, String name, Source source, String base, String model, String skin, Integer colour) {

        JsonObject write() {
            JsonObject o = new JsonObject();
            o.addProperty("key", key);
            o.addProperty("name", name);
            o.addProperty("source", source.name());
            if (base != null) o.addProperty("base", base);
            if (model != null) o.addProperty("model", model);
            if (skin != null) o.addProperty("skin", skin);
            if (colour != null) o.addProperty("colour", colour);
            return o;
        }

        static Look read(JsonObject o) {
            Source s;
            // Saves from the first Skins tab used DRAGSIM and SKYBLOCK; only the label depends on it.
            String name = o.has("source") ? o.get("source").getAsString() : "";
            try { s = Source.valueOf(name); } catch (RuntimeException e) { s = name.equals("DRAGSIM") ? Source.OFFICIAL : Source.HELMETS; }
            return new Look(o.get("key").getAsString(), o.has("name") ? o.get("name").getAsString() : "",
                    s, str(o, "base"), str(o, "model"), str(o, "skin"), o.has("colour") ? o.get("colour").getAsInt() : null);
        }
    }

    private Looks() {
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    /**
     * The stack to draw with this look on. The base swap keeps every component (name,
     * enchants, the uuid that keys the style), and the model is reset to the new base's,
     * since a server-set model on the original would otherwise win over the new base.
     */
    static ItemStack apply(ItemStack stack, Look look) {
        ItemStack out = stack;
        Item base = item(look.base);
        if (base != null && base != stack.getItem()) {
            out = stack.transmuteCopy(base);
            Identifier own = base.components().get(DataComponents.ITEM_MODEL);
            if (own != null) out.set(DataComponents.ITEM_MODEL, own);
        }
        Identifier model = look.model == null ? null : Identifier.tryParse(look.model);
        if (model != null) out.set(DataComponents.ITEM_MODEL, model);
        // An animated skin shows the frame for now; Customize rebuilds moving copies as time passes.
        if (look.skin != null) out.set(DataComponents.PROFILE, profile(SkullAnims.now(look.skin)));
        if (look.colour != null) out.set(DataComponents.DYED_COLOR, new DyedItemColor(look.colour & 0xFFFFFF));
        return out;
    }

    private static final Map<String, ResolvableProfile> PROFILES = new HashMap<>();

    /** A head profile for a texture; the same texture always gets the same uuid, so its skin is fetched once. */
    static ResolvableProfile profile(String texture) {
        return PROFILES.computeIfAbsent(texture, t -> {
            PropertyMap properties = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", t)));
            return ResolvableProfile.createResolved(new GameProfile(UUID.nameUUIDFromBytes(t.getBytes(StandardCharsets.UTF_8)), "Endsight", properties));
        });
    }

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    /** The look on its own, for the grid. */
    static ItemStack icon(Look look) {
        return ICONS.computeIfAbsent(look.key, k -> {
            Item base = item(look.base);
            return apply(new ItemStack(base != null ? base : Items.PAPER), look);
        });
    }

    static Item item(String id) {
        if (id == null) return null;
        Identifier key = Identifier.tryParse(id);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return null;
        Item i = BuiltInRegistries.ITEM.getValue(key);
        return i == Items.AIR ? null : i;
    }

    // ── what an item is ──────────────────────────────────────────────────────

    /** Dragsim's id for a stack ("void_drill"), or "". */
    static String itemId(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? "" : data.copyTag().getCompoundOrEmpty("item_data").getStringOr("item_id", "");
    }

    /** Dragsim's category for an item id ("DRILL", "SWORD"), or null. */
    static String categoryOf(String id) {
        JsonObject def = dragsimItem(id);
        return def == null ? null : str(def, "category");
    }

    /** Worn on the head: a head item, or anything whose slot is the head. */
    static boolean onHead(ItemStack stack, String category) {
        if (stack.is(Items.PLAYER_HEAD) || "HELMET".equals(category)) return true;
        return Customize.slot(stack) == EquipmentSlot.HEAD;
    }

    // ── the lists, per item ──────────────────────────────────────────────────

    /** Every source's looks for one item, made once when the screen opens and refilled as lists arrive. */
    public static final class ForItem {
        private final ItemStack stack;
        private final String id, category;
        private final boolean head;
        private final EquipmentSlot slot;
        private final Map<Source, List<Look>> lists = new HashMap<>();
        private int madeAt = -1;

        private final JsonObject def;

        ForItem(ItemStack stack) {
            this.stack = stack;
            this.id = itemId(stack);
            this.def = dragsimItem(id);
            this.category = def == null ? "" : str(def, "category") == null ? "" : str(def, "category");
            this.head = onHead(stack, category);
            this.slot = Customize.slot(stack);
        }

        /** One kind's looks, or every kind's in heading order for null. */
        public List<Look> list(Source source) {
            int now = loads;
            if (now != madeAt) {
                madeAt = now;
                for (Source s : Source.values()) lists.put(s, make(s));
            }
            if (source != null) return lists.get(source);
            List<Look> all = new ArrayList<>();
            for (Source s : Source.values()) all.addAll(lists.get(s));
            return all;
        }

        /** The kinds that have something for this item, in heading order. */
        public List<Source> kinds() {
            List<Source> out = new ArrayList<>();
            for (Source s : Source.values()) if (!list(s).isEmpty()) out.add(s);
            return out;
        }

        /**
         * Filters earn their place only on a long list made of several kinds: a drill's nine
         * colours are one short list, a helmet's heads run to thousands.
         */
        public boolean needsFilters() {
            return kinds().size() >= 2 && list(null).size() > 48;
        }

        /** Remembered filters are kept per kind of item: a drill's choices are not a helmet's. */
        public String family() {
            return head ? "head" : slot != null ? "armour" : "item";
        }

        public boolean head() {
            return head;
        }

        public boolean loading() {
            return (head || slot != null) && !skyblockState.isEmpty();
        }

        private List<Look> make(Source s) {
            List<Look> out = new ArrayList<>();
            switch (s) {
                case OFFICIAL -> {
                    for (CatalogSkin c : catalogSkins)
                        // A flat picture of a head item cannot sit on a head; heads only, there.
                        if (c.target.equals(id) && (!head || c.look.skin() != null)) out.add(c.look);
                    // Skyblock skins whose "applies to" names this item.
                    String mine = def == null ? null : plain(str(def, "name"));
                    if (head && mine != null && !mine.isBlank()) {
                        Set<String> seen = new HashSet<>();
                        for (Look l : out) seen.add(l.key());
                        for (NeuSkin n : neuSkins())
                            if (plain(n.applies()).contains(mine)) {
                                Look l = neuLook(n, Source.OFFICIAL);
                                if (seen.add(l.key())) out.add(l);
                            }
                    }
                }
                case COLOURS -> out.addAll(colours());
                case SKINS -> {
                    if (!head) break;
                    // Every item skin worn on the head, once: a skin with colour sets is one
                    // entry (its variants are in the picker), under the skin's own name.
                    Map<String, Look> byKey = new java.util.LinkedHashMap<>();
                    for (NeuSkin n : neuSkins()) if (n.worn()) { Look l = neuLook(n, Source.SKINS); byKey.putIfAbsent(l.key(), l); }
                    for (Look l : SkullAnims.skins()) byKey.putIfAbsent(l.key(), l);
                    out.addAll(byKey.values());
                    out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
                }
                case HELMETS, HATS, ACCESSORIES, OTHER -> {
                    if (!head) break;
                    for (Look l : heads.getOrDefault(s, List.of())) if (!l.key().equals("dragsim:" + id)) out.add(l);
                    if (s == Source.OTHER) {
                        out.addAll(SkullAnims.otherSkins());
                        for (NeuSkin n : neuSkins()) if (!n.worn()) out.add(neuLook(n, Source.OTHER));
                    }
                }
                case LEATHER -> {
                    String piece = slot == null ? "" : switch (slot) {
                        case HEAD -> "minecraft:leather_helmet";
                        case CHEST -> "minecraft:leather_chestplate";
                        case LEGS -> "minecraft:leather_leggings";
                        case FEET -> "minecraft:leather_boots";
                        default -> "";
                    };
                    if (!head || slot == EquipmentSlot.HEAD && stack.is(Items.LEATHER_HELMET))
                        for (Look l : leather) if (piece.equals(l.base())) out.add(l);
                }
                case VANILLA -> out.addAll(vanilla());
            }
            return out;
        }

        private List<Look> colours() {
            List<Look> out = new ArrayList<>();
            ColourItem c = colourIndex().get(id);
            if (c == null) return out;
            for (String colour : c.colours) {
                Colourway w = colourways.get(colour);
                out.add(new Look("colour:" + colour + ":" + id, w == null ? Looks.pretty(colour) : w.name, Source.COLOURS,
                        c.base, "endsight_skins:" + colour + "/" + id, null, null));
            }
            return out;
        }

        private List<Look> vanilla() {
            List<Look> out = new ArrayList<>();
            for (Item i : BuiltInRegistries.ITEM) {
                if (i == Items.AIR || !sameType(i)) continue;
                Identifier model = i.components().get(DataComponents.ITEM_MODEL);
                if (model == null) continue;
                out.add(new Look("vanilla:" + BuiltInRegistries.ITEM.getKey(i), new ItemStack(i).getHoverName().getString(),
                        Source.VANILLA, null, model.toString(), null, null));
            }
            return out;
        }

        /** Same armour slot, or the same kind of tool or weapon. */
        private boolean sameType(Item i) {
            ItemStack other = new ItemStack(i);
            if (slot != null || head) {
                EquipmentSlot s = head ? EquipmentSlot.HEAD : slot;
                var e = other.get(DataComponents.EQUIPPABLE);
                return e != null && e.slot() == s || head && (i == Items.PLAYER_HEAD || i == Items.CARVED_PUMPKIN);
            }
            if (category.toUpperCase(Locale.ROOT).contains("BOW") || stack.is(Items.BOW) || stack.is(Items.CROSSBOW))
                return i == Items.BOW || i == Items.CROSSBOW;
            TagKey<Item> kind = kind();
            if (kind != null) return other.is(kind);
            return false;
        }

        /** The tag a drill, sword or bow belongs with; drills are pickaxes whatever their base. */
        private TagKey<Item> kind() {
            String c = category.toUpperCase(Locale.ROOT);
            if (c.contains("DRILL") || c.contains("PICKAXE") || c.contains("GAUNTLET")) return ItemTags.PICKAXES;
            if (c.contains("SWORD") || c.contains("LONGSWORD") || c.contains("DAGGER")) return ItemTags.SWORDS;
            if (c.contains("AXE")) return ItemTags.AXES;
            if (c.contains("HOE") || c.contains("SCYTHE")) return ItemTags.HOES;
            if (c.contains("SHOVEL")) return ItemTags.SHOVELS;
            for (TagKey<Item> t : List.of(ItemTags.PICKAXES, ItemTags.SWORDS, ItemTags.AXES, ItemTags.HOES, ItemTags.SHOVELS))
                if (stack.is(t)) return t;
            return null;
        }

    }

    /** Starts the catalog and Skyblock lists loading; the Dyes tab needs Dragsim's dyes without an item. */
    public static void warm() {
        ensureLoaded();
    }

    public static ForItem forItem(ItemStack stack) {
        ensureLoaded();
        return new ForItem(stack);
    }

    /** Bumped whenever a list finishes loading, so a ForItem knows to rebuild. */
    private static volatile int loads;

    static void listsChanged() {
        loads++;
    }

    // ── dragsim ──────────────────────────────────────────────────────────────

    /** A Dragsim skin and the item it is for. */
    private record CatalogSkin(String target, Look look) {
    }

    private static List<CatalogSkin> catalogSkins = List.of();
    private static final Map<Source, List<Look>> heads = new HashMap<>();
    private static List<Look> leather = List.of();
    private static List<Look> skyLeather = List.of(), dsLeather = List.of();

    /** Called when the screen opens: the server pack may have arrived or changed. */
    public static void packsChanged() {
        ICONS.clear();
        if (catalogLoaded) buildCatalog();
        loads++;
    }

    /**
     * Skin models in Dragsim's pack by file name: furfsky/, cosmetics/ and awakened/weapons/.
     * The rest of its 3,557 item files are ability frames, boss parts and menu icons.
     */
    private static Map<String, String> packModels() {
        Map<String, String> out = new HashMap<>();
        try {
            var found = Minecraft.getInstance().getResourceManager().listResources("items",
                    f -> f.getNamespace().equals("dragsim") && f.getPath().endsWith(".json")
                            && (f.getPath().startsWith("items/furfsky/") || f.getPath().startsWith("items/cosmetics/")
                            || f.getPath().startsWith("items/awakened/weapons/")));
            for (Identifier file : found.keySet()) {
                String path = file.getPath().substring("items/".length(), file.getPath().length() - ".json".length());
                String leaf = path.substring(path.lastIndexOf('/') + 1);
                out.put(path.startsWith("furfsky/") ? "furfsky_" + leaf : leaf, "dragsim:" + path);
            }
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private static JsonObject catalogItems = new JsonObject();
    private static boolean catalogAsked, catalogLoaded;

    private static JsonObject dragsimItem(String id) {
        if (id == null || id.isEmpty() || !catalogItems.has(id) || !catalogItems.get(id).isJsonObject()) return null;
        return catalogItems.getAsJsonObject(id);
    }

    private static void loadCatalog() {
        if (catalogAsked) return;
        catalogAsked = true;
        ProfileClient.catalog().thenAccept(c -> Minecraft.getInstance().execute(() -> {
            catalogItems = c != null && c.has("items") ? c.getAsJsonObject("items") : new JsonObject();
            catalogLoaded = true;
            buildCatalog();
            loads++;
        }));
    }

    /** "Storm's Helmet" and "Storm Helmet" are the same item to a description. */
    private static String plain(String s) {
        return strip(s).replace("'s ", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * Dragsim's skins and heads from its catalog. A skin says what it is for in its
     * description ("Changes the appearance of: Warden Helmet", "for your Gravebinder"), so
     * it goes to the item whose name is the longest one in that text. "Anvil" is taken out
     * first: every description says to apply it in one.
     */
    private static void buildCatalog() {
        Map<String, String> byName = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : catalogItems.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            if ("COSMETIC".equals(str(o, "category")) || str(o, "name") == null) continue;
            byName.putIfAbsent(plain(str(o, "name")), e.getKey());
        }
        Map<String, String> models = packModels();
        List<CatalogSkin> skins = new ArrayList<>();
        List<Look> helmetHeads = new ArrayList<>(), accessoryHeads = new ArrayList<>(), ds = new ArrayList<>();
        for (Map.Entry<String, JsonElement> e : catalogItems.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            JsonObject o = e.getValue().getAsJsonObject();
            String id = e.getKey(), name = strip(str(o, "name")), cat = str(o, "category");
            JsonObject cosmetic = o.has("cosmetic") && o.get("cosmetic").isJsonObject() ? o.getAsJsonObject("cosmetic") : null;
            String type = cosmetic == null ? null : str(cosmetic, "type");
            String skin = texture(o.get("skin"));
            if (skin == null && cosmetic != null) skin = str(cosmetic, "skin_value");
            if ("armor_dye".equals(type)) {
                Dyes.official(id, name, cosmetic);
                continue;
            }
            if ("item_skin".equals(type)) {
                String text = " " + plain(String.join(" ", lines(o))).replace("anvil", "") + " ";
                String target = null;
                int best = 0;
                for (Map.Entry<String, String> n : byName.entrySet())
                    if (n.getKey().length() > best && text.contains(n.getKey())) { best = n.getKey().length(); target = n.getValue(); }
                if (target == null) continue;
                Look look;
                if (skin != null) look = new Look("dragsim:" + id, name, Source.OFFICIAL, "minecraft:player_head", null, skin, null);
                else {
                    String model = models.get(id.endsWith("_skin") ? id.substring(0, id.length() - 5) : id);
                    if (model == null) continue;
                    look = new Look("pack:" + model, name, Source.OFFICIAL, null, model, null, null);
                }
                skins.add(new CatalogSkin(target, look));
                if (skin != null) helmetHeads.add(new Look(look.key(), name, Source.HELMETS, look.base(), null, skin, null));
                continue;
            }
            if (cosmetic != null || "PET".equals(cat) || "PET_ITEM".equals(cat)) continue;
            if (skin != null && "HELMET".equals(cat))
                helmetHeads.add(new Look("dragsim:" + id, name, Source.HELMETS, "minecraft:player_head", null, skin, null));
            else if (skin != null && "ACCESSORY".equals(cat))
                accessoryHeads.add(new Look("dragsim:" + id, name, Source.ACCESSORIES, "minecraft:player_head", null, skin, null));
            Integer c = colour(str(o, "color"));
            Item base = item(material(str(o, "material")));
            if (c != null && base != null && BuiltInRegistries.ITEM.getKey(base).getPath().startsWith("leather_"))
                ds.add(new Look("dragsim:" + id, name, Source.LEATHER, BuiltInRegistries.ITEM.getKey(base).toString(), null, null, c));
        }
        catalogSkins = skins;
        dsHelmets = sorted(helmetHeads);
        dsAccessories = sorted(accessoryHeads);
        dsLeather = sorted(ds);
        mergeHeads();
    }

    private static List<String> lines(JsonObject o) {
        List<String> out = new ArrayList<>();
        if (o.has("description") && o.get("description").isJsonArray())
            for (JsonElement l : o.getAsJsonArray("description")) out.add(l.getAsString());
        return out;
    }

    private static List<Look> dsHelmets = List.of(), dsAccessories = List.of();
    private static final Map<Source, List<Look>> skyHeads = new HashMap<>();

    /** Dragsim's heads first, then Skyblock's, under each heading. */
    private static void mergeHeads() {
        heads.clear();
        for (Source s : List.of(Source.HELMETS, Source.HATS, Source.ACCESSORIES, Source.OTHER)) {
            List<Look> l = new ArrayList<>();
            if (s == Source.HELMETS) l.addAll(dsHelmets);
            if (s == Source.ACCESSORIES) l.addAll(dsAccessories);
            l.addAll(skyHeads.getOrDefault(s, List.of()));
            heads.put(s, l);
        }
        List<Look> lt = new ArrayList<>(dsLeather);
        lt.addAll(skyLeather);
        leather = lt;
    }

    private static List<Look> sorted(List<Look> l) {
        l.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return l;
    }

    // ── skyblock item skins ──────────────────────────────────────────────────

    /** A Skyblock item skin: its head texture and the gear it says it applies to. */
    record NeuSkin(String id, String name, String texture, String applies, boolean worn) {
    }

    private static List<NeuSkin> neuSkins;

    /**
     * Every Skyblock item skin, shipped as endsight_skins/skyblock_skins.json (from the
     * NotEnoughUpdates item repo, MIT; built by tools/skyblock_skins). Neither Hypixel's
     * item list nor the animated-skull list has the single ones, like Chaos Terror.
     */
    static List<NeuSkin> neuSkins() {
        if (neuSkins != null) return neuSkins;
        List<NeuSkin> out = new ArrayList<>();
        try {
            var res = Minecraft.getInstance().getResourceManager()
                    .getResource(Identifier.fromNamespaceAndPath("endsight_skins", "skyblock_skins.json"));
            if (res.isPresent()) try (var in = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
                for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("skins")) {
                    JsonObject o = e.getAsJsonObject();
                    out.add(new NeuSkin(str(o, "id"), strip(str(o, "name")), str(o, "texture"), str(o, "applies"),
                            o.has("worn") && o.get("worn").getAsBoolean()));
                }
            }
        } catch (Exception ignored) {
        }
        return neuSkins = out;
    }

    /** A skin as a look: its colour-set family when it has one, so the variants come with it. */
    private static Look neuLook(NeuSkin n, Source source) {
        String leader = SkullAnims.leaderFor(n.id());
        String tex = leader == null ? null : SkullAnims.firstTexture(leader);
        if (tex != null) return new Look("skull:" + leader, n.name(), source, "minecraft:player_head", null, tex, null);
        return new Look("neu:" + n.id(), n.name(), source, "minecraft:player_head", null, n.texture(), null);
    }

    // ── colours ──────────────────────────────────────────────────────────────

    private record Colourway(String id, String name, int swatch) {
    }

    private record ColourItem(String base, List<String> colours) {
    }

    private static Map<String, ColourItem> colourIndex;
    private static final Map<String, Colourway> colourways = new HashMap<>();

    /** The colourway index the build tool writes next to the assets. */
    private static Map<String, ColourItem> colourIndex() {
        if (colourIndex != null) return colourIndex;
        colourIndex = new HashMap<>();
        try {
            var res = Minecraft.getInstance().getResourceManager()
                    .getResource(Identifier.fromNamespaceAndPath("endsight_skins", "colours.json"));
            if (res.isPresent()) try (var in = new InputStreamReader(res.get().open(), StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(in).getAsJsonObject();
                for (JsonElement e : root.getAsJsonArray("colours")) {
                    JsonObject o = e.getAsJsonObject();
                    Integer sw = colour(str(o, "swatch"));
                    colourways.put(str(o, "id"), new Colourway(str(o, "id"), str(o, "name"), sw == null ? 0x888888 : sw));
                }
                for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    List<String> cs = new ArrayList<>();
                    for (JsonElement c : o.getAsJsonArray("colours")) cs.add(c.getAsString());
                    colourIndex.put(e.getKey(), new ColourItem(str(o, "base"), cs));
                }
            }
        } catch (Exception ignored) {
        }
        return colourIndex;
    }

    // ── skyblock ─────────────────────────────────────────────────────────────

    private static final String SKYBLOCK_URL = "https://api.hypixel.net/v2/resources/skyblock/items";
    private static final long WEEK = 7L * 24 * 3600_000;
    private static boolean skyblockAsked;
    private static String skyblockState = "";

    /** v2: the saved list now keeps each item's category, which v1 did not. */
    private static Path skyblockFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight").resolve("skyblock-items-v2.json");
    }

    private static void ensureLoaded() {
        loadCatalog();
        if (skyblockAsked) return;
        skyblockAsked = true;
        skyblockState = "Loading…";
        CompletableFuture.runAsync(() -> {
            JsonArray kept = null;
            Path f = skyblockFile();
            try {
                if (Files.exists(f)) {
                    kept = JsonParser.parseString(Files.readString(f)).getAsJsonArray();
                    if (System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() < WEEK) {
                        publish(kept);
                        return;
                    }
                }
            } catch (Exception ignored) {
                kept = null;
            }
            try {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(SKYBLOCK_URL))
                                .timeout(Duration.ofSeconds(20)).header("User-Agent", "Endsight").GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                JsonArray slim = slim(JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonArray("items"));
                Files.createDirectories(f.getParent());
                Files.writeString(f, slim.toString());
                publish(slim);
            } catch (Exception e) {
                // Offline or refused: a week-old list still beats none.
                if (kept != null) publish(kept);
                else Minecraft.getInstance().execute(() -> skyblockState = "Couldn't load Skyblock items");
            }
        });
    }

    /** Only what a look needs, so the saved copy is a fraction of the 5 MB download. */
    private static JsonArray slim(JsonArray items) {
        JsonArray out = new JsonArray();
        for (JsonElement e : items) {
            JsonObject o = e.getAsJsonObject();
            String skin = texture(o.get("skin"));
            String colour = str(o, "color");
            if (skin == null && colour == null) continue;
            JsonObject s = new JsonObject();
            s.addProperty("id", str(o, "id"));
            s.addProperty("name", str(o, "name"));
            s.addProperty("material", str(o, "material"));
            if (str(o, "category") != null) s.addProperty("category", str(o, "category"));
            if (skin != null) s.addProperty("skin", skin);
            if (colour != null) s.addProperty("color", colour);
            out.add(s);
        }
        return out;
    }

    /**
     * Skyblock's heads by what they are: helmets and helmet skins, hats and cosmetics,
     * accessories, and everything else that happens to be a head. Pet skins are left out,
     * since they fit no item.
     */
    private static void publish(JsonArray slim) {
        Map<Source, List<Look>> byKind = new HashMap<>();
        List<Look> lt = new ArrayList<>();
        for (JsonElement e : slim) {
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id"), name = str(o, "name"), cat = str(o, "category"), skin = str(o, "skin");
            if (id == null || name == null) continue;
            if (skin != null) {
                if (id.startsWith("PET_SKIN") || "PET".equals(cat)) continue;
                Source kind = notWorn(id) ? Source.OTHER
                        : "HELMET".equals(cat) || id.endsWith("_SKIN") ? Source.HELMETS
                        : "CARNIVAL_MASK".equals(cat) || "COSMETIC".equals(cat) && HAT.matcher(id).find() ? Source.HATS
                        : "ACCESSORY".equals(cat) ? Source.ACCESSORIES : Source.OTHER;
                byKind.computeIfAbsent(kind, k -> new ArrayList<>())
                        .add(new Look("skyblock:" + id, strip(name), kind, "minecraft:player_head", null, skin, null));
                continue;
            }
            Integer c = colour(str(o, "color"));
            Item base = item(material(str(o, "material")));
            if (c != null && base != null && BuiltInRegistries.ITEM.getKey(base).getPath().startsWith("leather_"))
                lt.add(new Look("skyblock:" + id, strip(name), Source.LEATHER, BuiltInRegistries.ITEM.getKey(base).toString(), null, null, c));
        }
        for (List<Look> l : byKind.values()) sorted(l);
        sorted(lt);
        Minecraft.getInstance().execute(() -> {
            skyHeads.clear();
            skyHeads.putAll(byKind);
            skyLeather = lt;
            mergeHeads();
            skyblockState = "";
            loads++;
        });
    }

    /**
     * Skins for things you do not wear: barns, greenhouses, minions, power orbs (the Flux
     * skins: phone booths, ice creams, campfires), islands. Skyblock tags most of them
     * COSMETIC like a hat, which put them among the helmets; they belong in Other heads.
     */
    private static final java.util.regex.Pattern NOT_WORN = java.util.regex.Pattern.compile(
            "BARN|GREENHOUSE|MINION|FLUX|_ORB|BOOTH|ICE_CREAM|ISLAND|SPRAYONATOR|BACKPACK|_SACK|RUNE|GAUNTLET|DITTO|ALLIGATOR|WEREWOLF_SKIN");
    /** What reads as worn on the head among cosmetics. */
    private static final java.util.regex.Pattern HAT = java.util.regex.Pattern.compile("HAT|MASK|CROWN|HELMET|GOGGLES|HOOD|CAP|HEAD|HALO|WIG|BEANIE");

    static boolean notWorn(String id) {
        return NOT_WORN.matcher(id).find();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** Hypixel still names items the 1.8 way. Only the dyed pieces matter here. */
    private static String material(String m) {
        if (m == null) return null;
        m = m.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        return "minecraft:" + switch (m) {
            case "skull_item", "skull" -> "player_head";
            default -> m;
        };
    }

    /** "255,0,0" or "#FF0000" to 0xFF0000. */
    static Integer colour(String c) {
        if (c == null || c.isBlank()) return null;
        try {
            if (c.startsWith("#")) return Integer.parseInt(c.substring(1), 16);
            String[] bits = c.split(",");
            return Integer.parseInt(bits[0].trim()) << 16 | Integer.parseInt(bits[1].trim()) << 8 | Integer.parseInt(bits[2].trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String texture(JsonElement v) {
        if (v == null || v.isJsonNull()) return null;
        if (v.isJsonPrimitive()) return v.getAsString().isBlank() ? null : v.getAsString();
        return v.isJsonObject() ? str(v.getAsJsonObject(), "value") : null;
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    /** Names arrive with § colours from some sources. */
    private static String strip(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    static String pretty(String path) {
        StringBuilder b = new StringBuilder();
        for (String w : path.split("[_\\-/]+")) {
            if (w.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }
}
