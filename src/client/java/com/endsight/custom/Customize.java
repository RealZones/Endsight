package com.endsight.custom;

import com.endsight.Servers;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.google.common.collect.MapMaker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.Equippable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-item cosmetics only this client sees: a name, a leather colour, the enchant glint
 * and its colour, and which item it looks like. Animated colours live in Dyes and items
 * point at them.
 *
 * Nothing here touches the real stack. The server's item is what inventories, prices and
 * every parser in the mod read; a styled copy is swapped in only where an item is drawn
 * (see ItemCustomizeMixin), and the name only where a name is shown (getStyledHoverName,
 * which is the tooltip's first line and the hotbar popup, never getHoverName, which half
 * the mod matches drop names against).
 *
 * Edits are keyed by Dragsim's per-item uuid, so recolouring one Sorrow chestplate leaves
 * your other one alone. It sits in {@code item_data.uuid}; {@code extra.item_uuid.uuid} is
 * where older items carry it, and reading only that one made every item "every copy".
 * An item without one (vanilla blocks, menu icons) falls back to its catalog name, so it
 * applies to every copy; the screen says which it is.
 */
public final class Customize {

    public static final String ID = "item_customize";
    /**
     * In the game's Controls, not the Endsight menu, so it can be any key or mouse button
     * and sits with the binds people already know. Unbound by default: every free key is
     * someone's, and this one is only wanted by people who go looking for it.
     */
    private static final KeyMapping KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.endsight.customize", InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(),
            com.endsight.EndsightClient.KEYS));

    /** Glint: leave the server's choice, force it on, or force it off. */
    public enum Glint { DEFAULT, ON, OFF }

    /**
     * One item's edits. Every field null (or DEFAULT) means "as the server sent it".
     * Colours are 0xFFRRGGBB, or {@link Setting.Color#CHROMA} for the moving rainbow.
     */
    public static final class Style {
        public String name;
        public Integer dye;
        public Glint glint = Glint.DEFAULT;
        public Integer glintColour;
        /**
         * A saved dye (see Dyes) for the leather and the glint; when set and still in the
         * library it wins over the single colour above. Set one, clear the other.
         */
        public String dyeId, glintId;
        /** What the item looks like instead (see Looks), or null for its own look. */
        public Looks.Look look;
        /** An armour trim, both ids or neither, e.g. "minecraft:silence" and "minecraft:amethyst". */
        public String trimPattern, trimMaterial;
        /** A repainted texture (see Paint), by file name, or null. */
        public String paint;

        public boolean trimmed() {
            return trimPattern != null && trimMaterial != null;
        }

        public Flow dyeFlow() {
            return Dyes.flow(dyeId);
        }

        public Flow glintFlow() {
            return Dyes.flow(glintId);
        }

        boolean empty() {
            return (name == null || name.isBlank()) && !dyed() && glint == Glint.DEFAULT
                    && !glintTinted() && look == null && !trimmed() && paint == null;
        }

        boolean dyed() {
            return dye != null || dyeFlow() != null;
        }

        boolean glintTinted() {
            return glintColour != null || glintFlow() != null;
        }

        int dyeAt(long now, float height) {
            Flow f = dyeFlow();
            return f != null ? f.at(now, height) : 0xFF000000 | Setting.Color.live(dye);
        }

        int glintAt(long now) {
            Flow f = glintFlow();
            return f != null ? f.at(now, 0) : 0xFF000000 | Setting.Color.live(glintColour);
        }

        boolean moving() {
            Flow d = dyeFlow(), g = glintFlow();
            if (look != null && look.skin() != null && SkullAnims.animated(look.skin())) return true;
            return d != null && d.moving() || g != null && g.moving()
                    || d == null && Integer.valueOf(Setting.Color.CHROMA).equals(dye)
                    || g == null && Integer.valueOf(Setting.Color.CHROMA).equals(glintColour);
        }
    }

    private static boolean enabled = true;
    private static final Map<String, Style> STYLES = new LinkedHashMap<>();
    private static boolean loaded;

    /** Bumped on every edit, so cached copies know to rebuild. */
    private static int version;

    private Customize() {
    }

    // ── module ───────────────────────────────────────────────────────────────

    public static Module module() {
        load();
        return new Module(ID, "Item Customizer",
                "Restyle an item: hold it and type /customize.", "Visual",
                () -> enabled, v -> { enabled = v; save(); },
                List.of());
    }

    public static boolean on() {
        return enabled && Servers.active();
    }

    public static void init() {
        load();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> GlintTint.trim());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> BlockSwaps.tick());
        SkullAnims.load();
        // In the world the key styles the held item.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (KEY.consumeClick()) if (on() && mc.screen == null && mc.player != null) openHeld();
        });
        // Over a slot it styles that item, so armour you wear or anything in a chest needs
        // no trip to your hand. A KeyMapping's click counter is dead while a screen is open,
        // so screens check the raw event against it. The press is swallowed when it opens
        // the customizer: a mouse bind must not also pick the item up, nor a key bound to
        // something the inventory listens for (E, Q) also close it or drop the item.
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
                    !(KEY.matches(event) && openHovered(mc, container)));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                    !(KEY.matchesMouse(event) && openHovered(mc, container)));
        });
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
                dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("customize").executes(c -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.schedule(Customize::openHeld);
                    return 1;
                })));
    }

    private static boolean openHovered(Minecraft mc, AbstractContainerScreen<?> container) {
        if (!on()) return false;
        Slot slot = container.hoveredSlot;
        if (slot == null || slot.getItem().isEmpty()) return false;
        ItemStack item = slot.getItem();
        mc.schedule(() -> mc.setScreen(new CustomizeScreen(container, item)));
        return true;
    }

    public static void openHeld() {
        Minecraft mc = Minecraft.getInstance();
        ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        mc.setScreen(new CustomizeScreen(mc.screen, held));
    }

    // ── keys ─────────────────────────────────────────────────────────────────

    private record Keyed(Identifier item, String key, String shared, boolean unique) {
    }

    /**
     * By the custom data object, compared by identity: the renderer draws a fresh copy of
     * each worn stack every frame, and those copies share this object, so a map by stack
     * would decode the whole payload again per piece per frame.
     */
    private static final Map<CustomData, Keyed> KEYS = new MapMaker().weakKeys().makeMap();
    private static final Map<Identifier, Keyed> PLAIN = new HashMap<>();

    /** What this stack's edits are saved under, or null for an empty stack. */
    public static String key(ItemStack stack) {
        Keyed k = keyed(stack);
        return k == null ? null : k.key();
    }

    /** True when the key is this one item rather than every copy of it. */
    public static boolean unique(ItemStack stack) {
        Keyed k = keyed(stack);
        return k != null && k.unique();
    }

    private static Keyed keyed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (data == null) return PLAIN.computeIfAbsent(item, i -> new Keyed(i, "item:" + i, null, false));
        Keyed k = KEYS.get(data);
        if (k != null && k.item().equals(item)) return k;
        CompoundTag tag = data.copyTag();
        if (tag.contains(PREVIEW_TAG)) {
            k = new Keyed(item, PREVIEW_KEY, null, true);
            KEYS.put(data, k);
            return k;
        }
        CompoundTag info = tag.getCompoundOrEmpty("item_data");
        String name = info.getStringOr("item_name", "");
        String shared = name.isEmpty() ? "item:" + item : "name:" + name;
        String uuid = info.getStringOr("uuid", "");
        if (uuid.isEmpty()) uuid = tag.getCompoundOrEmpty("extra").getCompoundOrEmpty("item_uuid").getStringOr("uuid", "");
        k = uuid.isEmpty() ? new Keyed(item, shared, null, false) : new Keyed(item, "uuid:" + uuid, shared, true);
        KEYS.put(data, k);
        return k;
    }

    // ── dye preview ──────────────────────────────────────────────────────────

    /**
     * The Dyes tab's preview set wears whichever dye is open. Its pieces carry this tag and
     * are styled from {@link #previewDye} instead of the saved edits, so the preview goes
     * through the same render hooks as real armour (the flow up the body included) without
     * ever being written to disk.
     */
    private static final String PREVIEW_TAG = "endsight_preview", PREVIEW_KEY = "preview";
    private static final Style PREVIEW = new Style();
    static String previewDye;

    /** A plain leather piece that wears the open dye. */
    static ItemStack previewPiece(net.minecraft.world.item.Item item) {
        ItemStack s = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean(PREVIEW_TAG, true);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    // ── edits ────────────────────────────────────────────────────────────────

    /** The edits for this stack, or null when it has none. */
    public static Style style(ItemStack stack) {
        if (STYLES.isEmpty() && previewDye == null) return null;
        Keyed k = keyed(stack);
        if (k == null) return null;
        if (k.key().equals(PREVIEW_KEY)) {
            PREVIEW.dyeId = previewDye;
            return previewDye == null ? null : PREVIEW;
        }
        Style s = STYLES.get(k.key());
        // Edits saved while the uuid was being missed are under the name; they still show.
        return s != null || k.shared() == null ? s : STYLES.get(k.shared());
    }

    /** The edits for this stack, created empty if it had none, for the screen to write into. */
    public static Style edit(ItemStack stack) {
        Keyed k = keyed(stack);
        if (k == null) return new Style();
        Style s = STYLES.get(k.key());
        if (s != null) return s;
        // A by-name edit becomes this one item's the first time it is edited again.
        Style shared = k.shared() == null ? null : STYLES.remove(k.shared());
        s = shared == null ? new Style() : shared;
        STYLES.put(k.key(), s);
        return s;
    }

    public static int version() {
        return version;
    }

    /** Call after changing a Style from {@link #edit}: drops the cached copies, saves on close. */
    public static void changed() {
        version++;
        STYLES.values().removeIf(Style::empty);
    }

    private static final Map<String, Boolean> PAINTS = new HashMap<>();

    private static boolean paintLoaded(String paint) {
        return PAINTS.computeIfAbsent(paint, Paint::loaded);
    }

    /** After a resource reload: a saved repaint may now be in the atlas, or gone from it. */
    public static void paintsReloaded() {
        PAINTS.clear();
        version++;
    }

    /** A dye left the library: every item wearing it goes back to its own colour. */
    static void forget(String dyeId) {
        for (Style s : STYLES.values()) {
            if (dyeId.equals(s.dyeId)) s.dyeId = null;
            if (dyeId.equals(s.glintId)) s.glintId = null;
        }
        changed();
    }

    /** How many saved items wear this dye, on the leather or the glint. */
    public static int uses(String dyeId) {
        int n = 0;
        for (Style s : STYLES.values()) if (dyeId.equals(s.dyeId) || dyeId.equals(s.glintId)) n++;
        return n;
    }

    // Keep both lookups. Editing a shared style moves it to the concrete item key.
    static Runnable checkpoint(ItemStack stack) {
        Keyed k = keyed(stack);
        if (k == null) return () -> {};
        Style single = copyStyle(STYLES.get(k.key()));
        Style shared = k.shared()==null ? null : copyStyle(STYLES.get(k.shared()));
        return () -> {
            reset(stack);
            if (single!=null) STYLES.put(k.key(),single);
            if (shared!=null) STYLES.put(k.shared(),shared);
            changed();
        };
    }

    private static Style copyStyle(Style from) {
        if (from==null) return null;
        Style s=new Style();
        s.name=from.name;
        s.dye=from.dye;
        s.glint=from.glint;
        s.glintColour=from.glintColour;
        s.dyeId=from.dyeId;
        s.glintId=from.glintId;
        s.look=from.look;
        s.trimPattern=from.trimPattern;
        s.trimMaterial=from.trimMaterial;
        s.paint=from.paint;
        return s;
    }

    public static void reset(ItemStack stack) {
        Keyed k = keyed(stack);
        if (k != null) {
            STYLES.remove(k.key());
            if (k.shared() != null) STYLES.remove(k.shared());
        }
        version++;
    }

    public static boolean dyeable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.has(DataComponents.DYED_COLOR)) return true;
        // 26.1 has no "dyeable" tag any more; the leather pieces and wolf armour are the
        // items whose models take a dye tint.
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.startsWith("leather_") || path.equals("wolf_armor");
    }

    // ── styled copies, for drawing ───────────────────────────────────────────

    /** What of the stack decides its copy; a change in any of it makes a new one. */
    private record Look(Object item, Object dye, Object model, Object foil, int damage, int version, long frame, boolean painted) {
        static Look of(ItemStack s, long frame) {
            return new Look(s.getItem(), s.get(DataComponents.DYED_COLOR), s.get(DataComponents.ITEM_MODEL),
                    s.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE), s.getDamageValue(), Customize.version, frame, !Paint.unpainted);
        }
    }

    private record Styled(Look look, ItemStack copy) {
    }

    /** Keyed by the custom data object when there is one, for the reason KEYS is. */
    private static final Map<Object, Styled> STYLED = new MapMaker().weakKeys().makeMap();

    private record Colours(int glint, int worn, Flow flow) {
    }

    /** The colours of each styled copy, read back by the glint and armour hooks. */
    private static final Map<ItemStack, Colours> COLOURS = new MapMaker().weakKeys().makeMap();

    /**
     * The stack to draw in place of this one. The same object when it has no edits, which
     * is nearly every stack, so the hook costs a map miss.
     */
    public static ItemStack forRender(ItemStack stack) {
        if (bypass || STYLES.isEmpty() && previewDye == null || stack == null || stack.isEmpty()) return stack;
        // The screen's own preview shows the edits even with the module off or off-server:
        // you are looking at what it will look like, not at what is live.
        boolean editing = Minecraft.getInstance().screen instanceof CustomizeScreen;
        if (!editing && !on()) return stack;
        Style s = style(stack);
        if (s == null) return stack;
        return styled(stack, s);
    }

    /**
     * Set while the screen draws the untouched item for "hold to compare". Safe as a plain
     * flag because a GUI item resolves its model at the g.item call, on this thread, not
     * later when the batch is drawn.
     */
    public static boolean bypass;

    private static ItemStack styled(ItemStack stack, Style s) {
        long now = System.currentTimeMillis();
        // A moving item rebuilds its copy every 44 ms rather than every frame: smooth to the
        // eye, and bounded. Worn armour blends per frame on top of that (FlowPaint).
        Look look = Look.of(stack, s.moving() ? now / 44 : 0);
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        Object by = data != null ? data : stack;
        Styled c = STYLED.get(by);
        if (c != null && c.look().equals(look)) return c.copy();
        ItemStack copy = stack.copy();
        // The look goes on first, so a dye goes over it: a Skyblock leather piece in your colour.
        if (s.look != null) copy = Looks.apply(copy, s.look);
        // A dye on armour that takes none (Sorrow is chainmail) means "make it leather": the
        // Leather target used to stay greyed out on it unless a leather look was picked first.
        if (s.dyed() && !dyeable(copy)) copy = asLeather(copy);
        if (s.trimmed()) trim(copy, s);
        // The repaint, once a reload has put it in the atlas; until then the item keeps its own look.
        if (s.paint != null && !Paint.unpainted && paintLoaded(s.paint)) copy.set(DataComponents.ITEM_MODEL, Paint.model(s.paint));
        boolean dyed = s.dyed() && dyeable(copy);
        if (dyed) copy.set(DataComponents.DYED_COLOR, new DyedItemColor(s.dyeAt(now, middle(stack)) & 0xFFFFFF));
        if (s.glint == Glint.ON || (s.glint == Glint.DEFAULT && s.glintTinted()))
            copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        else if (s.glint == Glint.OFF) copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
        // 0 is "no tint" to the glint hooks, so a live colour always carries its alpha.
        int glint = !s.glintTinted() || s.glint == Glint.OFF ? 0 : s.glintAt(now);
        int worn = glint != 0 ? glint : s.glint == Glint.ON ? VANILLA_GLINT : 0;
        Flow df = s.dyeFlow();
        Flow flow = dyed && df != null && df.spread != 0 ? df : null;
        COLOURS.put(copy, new Colours(glint, worn, flow));
        STYLED.put(by, new Styled(look, copy));
        return copy;
    }

    /**
     * Trims are registry entries the server sends; an id this world does not have (or no
     * world yet) leaves the piece untrimmed rather than failing the draw.
     */
    private static void trim(ItemStack copy, Style s) {
        var level = Minecraft.getInstance().level;
        if (level == null || slot(copy) == null) return;
        try {
            var patterns = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN);
            var materials = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL);
            var p = patterns.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.TRIM_PATTERN, Identifier.parse(s.trimPattern)));
            var m = materials.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.TRIM_MATERIAL, Identifier.parse(s.trimMaterial)));
            if (p.isPresent() && m.isPresent())
                copy.set(DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(m.get(), p.get()));
        } catch (RuntimeException ignored) {
        }
    }

    /** Vanilla's glint, as the one flat colour that looks like it. */
    static final int VANILLA_GLINT = 0xFF8F5CE6;

    /** Where on the body the middle of a piece sits, 0 soles to 1 crown: its icon's colour in a spread. */
    static float middle(ItemStack stack) {
        EquipmentSlot slot = slot(stack);
        if (slot == null) return .5f;
        return switch (slot) {
            case FEET -> .1f;
            case LEGS -> .28f;
            case CHEST -> .57f;
            case HEAD -> .87f;
            default -> .5f;
        };
    }

    /** Dyeable as it is drawn: a Skyblock leather look makes any item take a dye. */
    public static boolean dyeableAsStyled(ItemStack stack) {
        Style s = style(stack);
        ItemStack drawn = s == null || s.look == null ? stack : Looks.apply(stack.copy(), s.look);
        return dyeable(drawn) || leatherPiece(slot(drawn)) != null;
    }

    /** The leather piece worn in this slot, or null off the body. */
    static Item leatherPiece(EquipmentSlot slot) {
        if (slot == null) return null;
        return switch (slot) {
            case HEAD -> Items.LEATHER_HELMET;
            case CHEST -> Items.LEATHER_CHESTPLATE;
            case LEGS -> Items.LEATHER_LEGGINGS;
            case FEET -> Items.LEATHER_BOOTS;
            default -> null;
        };
    }

    /**
     * The same piece as its leather counterpart, keeping its data, or the stack itself when
     * it is not armour. The server's item_model has to go too, or the copy keeps drawing as
     * chainmail with a tint nothing reads.
     */
    public static ItemStack asLeather(ItemStack stack) {
        Item leather = leatherPiece(slot(stack));
        if (leather == null || stack.is(leather)) return stack;
        ItemStack out = stack.transmuteCopy(leather);
        Identifier own = leather.components().get(DataComponents.ITEM_MODEL);
        if (own != null) out.set(DataComponents.ITEM_MODEL, own);
        return out;
    }

    /** The armour slot this item is worn in, or null. */
    static EquipmentSlot slot(ItemStack stack) {
        Equippable e = stack.get(DataComponents.EQUIPPABLE);
        return e == null || !e.slot().isArmor() ? null : e.slot();
    }

    /**
     * The player head to wear in place of this helmet when its look is a head, or null.
     * Skulls go through here too: the head layer reads a skull's skin straight off the
     * worn stack, so a Dragsim head with a Skyblock head look would otherwise keep its own.
     */
    public static ItemStack wornHead(ItemStack stack) {
        if (stack == null || stack.isEmpty() || STYLES.isEmpty()) return null;
        Style s = style(stack);
        if (s == null || s.look == null || s.look.skin() == null) return null;
        ItemStack shown = forRender(stack);
        return shown == stack ? null : shown;
    }

    /** The glint colour for a stack that came out of {@link #forRender}, or 0. */
    public static int glintOf(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? 0 : c.glint();
    }

    /** The glint colour to draw a worn copy with, or 0 for vanilla's. */
    public static int wornGlintOf(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? 0 : c.worn();
    }

    /** The flow to spread up a worn copy, or null when it is one colour all over. */
    public static Flow wornFlow(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? null : c.flow();
    }

    /** The custom name, or null to keep the server's. */
    public static Component name(ItemStack stack) {
        if (!on()) return null;
        Style s = style(stack);
        return s == null || s.name == null || s.name.isBlank() ? null : FormatCodes.parse(s.name);
    }

    /** The hue a chroma value is at right now, the same clock the item copies use. */
    public static int chromaNow() {
        return 0xFF000000 | (Mth.hsvToRgb((System.currentTimeMillis() % 4000) / 4000f, 0.8f, 1f) & 0xFFFFFF);
    }

    // ── disk ─────────────────────────────────────────────────────────────────

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight").resolve("customize.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        Path f = file();
        if (!Files.exists(f)) {
            Dyes.seed();
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            enabled = !root.has("enabled") || root.get("enabled").getAsBoolean();
            Dyes.read(root);
            BlockSwaps.read(root);
            if (root.has("items")) for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Style s = new Style();
                if (o.has("name")) s.name = o.get("name").getAsString();
                if (o.has("dye")) s.dye = o.get("dye").getAsInt();
                if (o.has("glint")) try { s.glint = Glint.valueOf(o.get("glint").getAsString()); } catch (IllegalArgumentException ignored) { }
                if (o.has("glint_colour")) s.glintColour = o.get("glint_colour").getAsInt();
                if (o.has("dye_id")) s.dyeId = o.get("dye_id").getAsString();
                if (o.has("glint_id")) s.glintId = o.get("glint_id").getAsString();
                // Saves from before the dye library kept a flow on each item; each becomes
                // a named dye, one per distinct flow, so a matched set stays one dye.
                if (o.has("dye_flow")) s.dyeId = adopt(o.getAsJsonObject("dye_flow"));
                if (o.has("glint_flow")) s.glintId = adopt(o.getAsJsonObject("glint_flow"));
                if (o.has("paint")) s.paint = o.get("paint").getAsString();
                if (o.has("trim_pattern") && o.has("trim_material")) {
                    s.trimPattern = o.get("trim_pattern").getAsString();
                    s.trimMaterial = o.get("trim_material").getAsString();
                }
                if (o.has("look")) s.look = Looks.Look.read(o.getAsJsonObject("look"));
                // Before Skins, a look was only ever a vanilla item's id.
                else if (o.has("model")) s.look = vanillaLook(o.get("model").getAsString());
                if (!s.empty()) STYLES.put(e.getKey(), s);
            }
        } catch (Exception e) {
            // A hand-edited file that no longer parses should cost its edits, not the game.
            System.err.println("[Endsight] customize.json unreadable: " + e);
        }
        version++;
    }

    static Looks.Look vanillaLook(String itemId) {
        Identifier id = Identifier.tryParse(itemId);
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return null;
        var item = BuiltInRegistries.ITEM.getValue(id);
        Identifier model = item.components().get(DataComponents.ITEM_MODEL);
        return model == null ? null : new Looks.Look("vanilla:" + id, new ItemStack(item).getHoverName().getString(),
                Looks.Source.VANILLA, null, model.toString(), null, null);
    }

    private static String adopt(JsonObject flow) {
        Flow f = Flow.read(flow);
        return f == null ? null : Dyes.adopt(f).id;
    }

    public static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("enabled", enabled);
        JsonObject items = new JsonObject();
        for (Map.Entry<String, Style> e : STYLES.entrySet()) {
            Style s = e.getValue();
            if (s.empty()) continue;
            JsonObject o = new JsonObject();
            if (s.name != null && !s.name.isBlank()) o.addProperty("name", s.name);
            if (s.dye != null) o.addProperty("dye", s.dye);
            if (s.glint != Glint.DEFAULT) o.addProperty("glint", s.glint.name());
            if (s.glintColour != null) o.addProperty("glint_colour", s.glintColour);
            if (s.dyeId != null) o.addProperty("dye_id", s.dyeId);
            if (s.glintId != null) o.addProperty("glint_id", s.glintId);
            if (s.look != null) o.add("look", s.look.write());
            if (s.paint != null) o.addProperty("paint", s.paint);
            if (s.trimmed()) {
                o.addProperty("trim_pattern", s.trimPattern);
                o.addProperty("trim_material", s.trimMaterial);
            }
            items.add(e.getKey(), o);
        }
        root.add("items", items);
        Dyes.write(root);
        BlockSwaps.write(root);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(root));
        } catch (Exception e) {
            System.err.println("[Endsight] customize.json not saved: " + e);
        }
    }
}
