package com.endsight.storage;

import com.endsight.hud.Toast;
import com.endsight.qol.Rarity;
import com.endsight.ui.Anim;
import com.endsight.ui.Draw;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import com.endsight.zealots.Zealots;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The server's recipes, learned from its own recipe menu and kept: an item panel
 * beside any inventory window - a grid of results in upgrade families,
 * paged and searchable - and a second box on the other side where the one you
 * clicked opens, with what you already hold of each ingredient, counting your bags
 * and every storage page you have ever opened.
 *
 * The recipes are not in any file the client gets - they exist only as the menu the
 * server draws: "Recipes (1/6)", pages of items, and clicking one opens "<Item>
 * Recipe", a 3x3 grid with the result beside it. The mod ships with the list, and a
 * recipe page you open yourself is read as it is drawn, so one added in a patch is
 * learned the first time you look at it. What is learned goes to
 * config/endsight/recipes.txt.
 *
 * Reading, not guessing, the screen's layout: the left column of a list page is the
 * categories (the star is "All Recipes"), the recipes sit in columns 1-8 of rows 1-4,
 * and the last row has another category plus furniture. On a
 * recipe page the grid is rows 1-3 of columns 1-3, the result is slot 25 and the
 * arrow at 45 goes back.
 */
public final class Recipes {

    private Recipes() {
    }

    private static final Pattern LIST = Pattern.compile("^Recipes \\((\\d+)/(\\d+)\\)$");
    private static final Pattern RECIPE = Pattern.compile("^(.+?) Recipe(?: \\(\\d+/\\d+\\))?$");
    private static final int[] GRID = {10, 11, 12, 19, 20, 21, 28, 29, 30};
    private static final int RESULT = 25;
    private static final int CRAFTING_TABLE = 23;

    /** One cell of a grid, or the result: what and how many. */
    record Ingredient(String name, int count) {
    }

    /** A recipe: nine cells (null for empty), the result and its count. */
    record Recipe(String name, int count, Ingredient[] grid) {
        /** Once per recipe: this is asked for every cell on screen, every frame. */
        List<Ingredient> needs() {
            return NEEDS.computeIfAbsent(this, r -> {
                Map<String, Integer> sum = new LinkedHashMap<>();
                for (Ingredient i : r.grid) if (i != null) sum.merge(i.name(), i.count(), Integer::sum);
                List<Ingredient> out = new ArrayList<>();
                sum.forEach((n, c) -> out.add(new Ingredient(n, c)));
                return List.copyOf(out);
            });
        }

        private static final Map<Recipe, List<Ingredient>> NEEDS = new java.util.IdentityHashMap<>();

        boolean uses(String item) {
            for (Ingredient i : grid) if (i != null && i.name().equals(item)) return true;
            return false;
        }
    }

    private static boolean enabled = true;
    private static boolean panel = true;
    /** What "have" counts: what is on you, or that plus every storage page and the ender chest. */
    private static final String INV = "Inventory only";
    private static final String ALL = "Inventory + storage";
    private static String scope = ALL;
    /** The needs list as raw materials, every sub-recipe expanded, instead of the recipe's own cells. */
    private static boolean fullCost = false;
    /** Height of the "Counting:" chip row under a recipe's title. */
    private static final int SCOPE_H = 18;
    private static final Map<String, Recipe> RECIPES = new LinkedHashMap<>();
    private static long recipeRevision;
    private static final Map<String, Recipe> forgeOnly = new HashMap<>();
    private static final Map<String, String> forgeFees = new HashMap<>();

    // The Forge lists inputs, not positions on a crafting table. Project them only into
    // the live book. They must never leak into recipes.txt or replace a learned grid.
    static void refreshForge() {
        forgeOnly.forEach((key, recipe) -> RECIPES.remove(key, recipe));
        forgeOnly.clear();
        forgeFees.clear();
        for (var craft : ForgeRecipes.crafts()) {
            Ingredient[] inputs = new Ingredient[Math.max(9, craft.needs().size())];
            int pos = 0;
            for (var in : craft.needs()) {
                // A quoted coin fee has no item stack. It used to show "0/1" forever.
                if (in.name().matches("[0-9,]+ Coins")) forgeFees.put(craft.name(), in.name());
                else inputs[pos++] = new Ingredient(in.name(), in.count());
            }
            if (RECIPES.containsKey(craft.name()) || pos == 0) continue;
            Recipe recipe = new Recipe(craft.name(), 1, inputs);
            RECIPES.put(recipe.name(), recipe);
            forgeOnly.put(recipe.name(), recipe);
        }
        recipesChanged();
    }

    /** Category name -> the recipe names the server lists under it, in its order. */
    private static final Map<String, LinkedHashSet<String>> CATEGORY = new LinkedHashMap<>();
    /**
     * A stack seen for each name, anywhere, so the panel can draw an icon instead of a
     * word. Kept on disk too - the first relaunch showed a grid of letters, because
     * the icons had only ever lived in memory and the recipes file holds names.
     */
    private static final Map<String, ItemStack> ICONS = new HashMap<>();
    private static boolean iconsLoaded, iconsDirty;
    /** The ender chest, by title, the last time it was open - /ec holds things too. */
    private static final Map<String, List<ItemStack>> CHESTS = new LinkedHashMap<>();
    /**
     * Windows whose contents count as yours. The Accessory Bag was missing: every
     * talisman in it read as not owned, so the list offered to craft the Rose Talisman
     * you were wearing and Upgrades found nothing to upgrade.
     */
    private static final Pattern CHEST = Pattern.compile("^(?:Ender Chest|Accessory Bag)(?: \\(\\d+/\\d+\\))?$");
    /** "Accessory Bag (1/2)" and "Accessory Bag" are the same page one. */
    private static final Pattern CHEST_PAGE = Pattern.compile("^(.*?)(?: \\((\\d+)/\\d+\\))?$");
    /** A title that is already a key, as the file hands it back. */
    private static final Pattern KEYED = Pattern.compile("^(.*?) #(\\d+)(?: #\\d+)*$");

    /**
     * One key per window and page, rather than per raw title.
     *
     * These were keyed by the title as the server wrote it, so the day a window started
     * paginating, the old entry was orphaned: "Accessory Bag" and "Accessory Bag (1/2)"
     * became two chests, the bare one never captured again and so never refreshed - yet
     * still counted. Anything taken out of it stayed "owned" forever and anything in both
     * counted twice, which is how a Warden Core nobody has ever owned reads as two.
     */
    private static String chestKey(String title) {
        // The file saves these keys as the titles, so on load the key comes back in. Run
        // through the pattern below it gained another " #1" every relaunch - the saved
        // file held "Accessory Bag #1 #1 #1" beside a fresh "Accessory Bag #1", the old
        // page never refreshed and still counted: the same double count as before, one
        // launch later. Found reading recipes-items.nbt for the Slayer loan. The first
        // " #n" is the real page; any after it are that bug, and fold away on load.
        Matcher keyed = KEYED.matcher(title);
        if (keyed.matches()) return keyed.group(1) + " #" + keyed.group(2);
        Matcher m = CHEST_PAGE.matcher(title);
        if (!m.matches()) return title;
        String page = m.group(2) == null ? "1" : m.group(2);
        return m.group(1).trim() + " #" + page;
    }

    public static Module module() {
        return new Module("storage.recipes", "Recipes",
                "Recipes and Forge crafts beside your inventory.", "Storage",
                () -> enabled, v -> enabled = v,
                List.of(
                        new Setting.Toggle("Panel",
                                "Click for a recipe, right-click for its uses.",
                                () -> panel, v -> panel = v),
                        new Setting.Toggle("Close to craft",
                                "What you are nearest to making.",
                                () -> closeList, v -> closeList = v),
                        new Setting.Note("Known", () -> RECIPES.size() + " recipes, "
                                + RecipeIndex.CATEGORIES.size() + " categories, " + ForgeRecipes.recipeCount() + " forge crafts")));
    }

    public static void init() {
        load();
        // Wait until both books are loaded, so a recent Forge-only craft survives a restart.
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> loadRecent());
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;
            // The bag gets the accessory list; the grid would sit on top of it, so the
            // grid is tucked while the bag is open (its tab still pulls it out) and put
            // back as it was when the bag closes. A recipe left open from somewhere else
            // is closed too - it was the first thing in the way.
            if (closeList && ACCESSORY_BAG.matcher(Zealots.strip(screen.getTitle().getString()).trim()).matches()) {
                if (bagScreen == null) {
                    shownBeforeBag = shown;
                    closeView = 0;         // every visit opens on Closest Craft
                    closePage = 0;
                }
                bagScreen = screen;
                shown = false;
                openRecipe = null;
                openUses = null;
            }
            ScreenEvents.afterTick(screen).register(s -> tick(container));
            attachPanel(client, screen, container);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // Icons need the level's registries to decode, so they wait for one.
            if (mc.level == null) return;
            if (!iconsLoaded) {
                iconsLoaded = true;
                loadIcons();
                book = null;
            }
            if (iconsDirty && System.currentTimeMillis() - iconsSaved > 15_000) saveIcons(false);
            if (recentDirty) saveRecent();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (iconsDirty) saveIcons(true);
            if (recentDirty) saveRecent();
        });
    }

    // ── reading the screens ───────────────────────────────────────────────────

    private static void tick(AbstractContainerScreen<?> screen) {
        if (!enabled) return;
        String title = Zealots.strip(screen.getTitle().getString()).trim();
        Matcher list = LIST.matcher(title);
        if (list.matches()) {
            List<ItemStack> slots = containerSlots(screen);
            if (slots.size() < 54) return;
            for (ItemStack s : slots) remember(s);
            return;
        }
        // A recipe page is known by its layout, not its title. DragSim's 2026-10-08 rework
        // retitled "<Item> Recipe" to just "<Item>" - cut short with "..." when long - and
        // from then on no page was read: everything viewed that day went unrecorded. The
        // grid, the crafting table at 23 and the result at 25 did not move, and the result
        // slot has the whole name.
        List<ItemStack> page = containerSlots(screen);
        if (page.size() >= 54 && (RECIPE.matcher(title).matches() || name(page.get(CRAFTING_TABLE)).equals("Crafting Table"))) {
            List<ItemStack> slots = page;
            if (slots.get(RESULT).isEmpty()) return;      // not arrived yet
            capture(slots);
            return;
        }
        if (CHEST.matcher(title).matches()) {
            List<ItemStack> slots = containerSlots(screen);
            boolean any = false;
            for (ItemStack s : slots) if (!s.isEmpty()) any = true;
            // Blank for a frame or two after opening; a real empty chest stays whatever
            // it was, which costs nothing.
            String key = chestKey(title);
            if (any && !StoragePreview.sameItems(slots, CHESTS.get(key))) {
                List<ItemStack> copy = new ArrayList<>();
                for (ItemStack s : slots) copy.add(s.copy());
                CHESTS.put(key, copy);
                iconsDirty = true;
                holdingsAt = 0;
            }
        }
    }

    // Every page has the same display name. Keep the original key for the base
    // craft, and use the result rarity for the other pages and their dependencies.
    private static final List<String> TIERS = List.of("Common", "Uncommon", "Rare", "Epic", "Legendary", "Mythic", "Divine");
    private static final Map<String, List<String>> petPages = new HashMap<>();

    static String petFamily(String key) {
        if (key == null || !key.startsWith("[Lvl ")) return key;
        int end = key.indexOf("] ");
        if (end < 0) return key;
        int suffix = key.lastIndexOf(" (");
        if (suffix > end && key.endsWith(")") && TIERS.contains(key.substring(suffix + 2, key.length() - 1)))
            key = key.substring(0, suffix);
        return key.startsWith("[Lvl 1] ") ? key : "[Lvl 1] " + key.substring(end + 2);
    }

    static String petKey(String family, int tier) {
        return tier == 0 ? family : family + " (" + TIERS.get(tier) + ")";
    }

    private static int petTier(String key) {
        int suffix = key.lastIndexOf(" (");
        return suffix < 0 ? 0 : TIERS.indexOf(key.substring(suffix + 2, key.length() - 1));
    }

    private static int stackTier(ItemStack stack) {
        var info = com.endsight.qol.Rarity.read(stack);
        if (info != null) for (int i = 0; i < TIERS.size(); i++)
            if (TIERS.get(i).equalsIgnoreCase(info.rarity())) return i;
        return -1;
    }

    private static String stackKey(ItemStack stack) {
        String name = name(stack);
        if (!name.startsWith("[Lvl ")) return name;
        String family = petFamily(name);
        if (!petPages.containsKey(family)) return name;
        int tier = stackTier(stack);
        return tier < 0 ? name + " (?)" : petKey(family, tier);
    }

    private static ItemStack recipeIcon(String key) {
        ItemStack exact = ICONS.get(key);
        if (exact == null) exact = ICONS.get(petFamily(key));
        return exact != null ? exact : ForgeRecipes.icon(key);
    }

    private static void capture(List<ItemStack> slots) {
        ItemStack result = slots.get(RESULT);
        String name = name(result);
        // A recipe page whose result slot still shows the menu's blank filler pane was
        // once learned as a recipe with no name. Every nameless filler in every menu
        // then matched it, and read "Owned".
        if (name.isBlank()) return;
        Ingredient[] grid = new Ingredient[9];
        for (int i = 0; i < 9; i++) {
            ItemStack s = slots.get(GRID[i]);
            if (!s.isEmpty()) {
                grid[i] = new Ingredient(name(s), s.getCount());
                remember(s);
            }
        }
        if (name.startsWith("[Lvl ")) {
            name = petFamily(name);
            int tier = stackTier(result);
            // The result can arrive before the previous pet in the center slot.
            boolean expectsPet = tier > 0 && RECIPES.containsKey(petKey(name, tier));
            for (int i = 0; i < grid.length; i++) {
                if (grid[i] == null || !name.equals(petFamily(grid[i].name()))) continue;
                if (tier <= 0) return; // A partial page must never replace the base craft.
                int previous = stackTier(slots.get(GRID[i]));
                if (previous < 0 || previous >= tier) return;
                grid[i] = new Ingredient(petKey(name, previous), grid[i].count());
                name = petKey(name, tier);
                expectsPet = false;
                break;
            }
            if (expectsPet) return;
        }
        remember(result);
        Recipe r = new Recipe(name, result.getCount(), grid);
        Recipe old = RECIPES.get(name);
        // The same page is read each tick. Replacing an unchanged record also kept
        // its old identity alive in NEEDS, growing that cache for as long as it stayed open.
        if (forgeOnly.remove(name) != null || old == null || old.count() != r.count() || !Arrays.equals(old.grid(), r.grid())) {
            RECIPES.put(name, r);
            recipesChanged();
            save();
        }
    }

    private static void recipesChanged() {
        petPages.clear();
        for (String key : RECIPES.keySet()) {
            String family = petFamily(key);
            if (family.equals(key) || petPages.containsKey(family)) continue;
            List<String> pages = new ArrayList<>();
            for (int i = 0; i < TIERS.size(); i++) {
                String page = petKey(family, i);
                if (RECIPES.containsKey(page)) pages.add(page);
            }
            if (!pages.isEmpty()) petPages.put(family, List.copyOf(pages));
        }
        recipeRevision++;
        book = null;
        Recipe.NEEDS.clear();
        usesCache.clear();
        fullCostCache.clear();
        baseCache.clear();
        storedHoldings.clear();
        chestHoldings.clear();
        holdingsAt = 0;
        tipFor = null;
    }

    private static void remember(ItemStack s) {
        if (s.isEmpty()) return;
        String n = name(s);
        if (ICONS.containsKey(n)) return;      // the copy is the expensive part; only make it once
        ICONS.put(n, s.copyWithCount(1));
        if (RECIPES.containsKey(n)) book = null;
        iconsDirty = true;
    }

    // ── icons and chests, on disk ─────────────────────────────────────────────

    private static long iconsSaved;

    private static Path iconsFile() {
        return dir().resolve("recipes-items.nbt");
    }

    /** One stack per name, and the ender chest's contents, as the storage snapshots are kept. */
    private static void saveIcons(boolean wait) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        iconsDirty = false;
        iconsSaved = System.currentTimeMillis();
        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, mc.level.registryAccess());
            ListTag icons = new ListTag();
            for (ItemStack s : ICONS.values()) ItemStack.OPTIONAL_CODEC.encodeStart(ops, s).result().ifPresent(icons::add);
            ListTag chests = new ListTag();
            CHESTS.forEach((title, items) -> {
                CompoundTag c = new CompoundTag();
                c.putString("title", title);
                ListTag list = new ListTag();
                for (ItemStack s : items) ItemStack.OPTIONAL_CODEC.encodeStart(ops, s).result().ifPresent(list::add);
                c.put("items", list);
                chests.add(c);
            });
            CompoundTag root = new CompoundTag();
            root.put("icons", icons);
            root.put("chests", chests);
            if (wait) BackgroundNbt.writeAndWait(root, iconsFile(), "recipe items");
            else BackgroundNbt.write(root, iconsFile(), "recipe items");
        } catch (RuntimeException e) {
            System.err.println("[Endsight] could not write recipe items: " + e);
        }
    }

    private static void loadIcons() {
        Minecraft mc = Minecraft.getInstance();
        Path f = iconsFile();
        if (mc.level == null) return;
        boolean hadFile = Files.exists(f);
        if (hadFile) readIconFile(f, true);
        boolean merged = mergeBundledIcons();
        if (!hadFile || merged) saveIcons(false);
    }

    private static boolean readIconFile(Path f, boolean includeChests) {
        Minecraft mc = Minecraft.getInstance();
        try {
            CompoundTag root = NbtIo.readCompressed(f, NbtAccounter.create(16L * 1024 * 1024));
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, mc.level.registryAccess());
            boolean changed = false;
            for (Tag tag : root.getListOrEmpty("icons")) {
                ItemStack s = ItemStack.OPTIONAL_CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY);
                if (!s.isEmpty() && ICONS.putIfAbsent(name(s), s) == null) changed = true;
            }
            if (includeChests) {
                for (CompoundTag c : root.getListOrEmpty("chests").compoundStream().toList()) {
                    List<ItemStack> items = new ArrayList<>();
                    for (Tag tag : c.getListOrEmpty("items")) {
                        items.add(ItemStack.OPTIONAL_CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY));
                    }
                    // Normalised on the way in too, so a file already holding both an
                    // "Accessory Bag" and an "Accessory Bag (1/2)" collapses to one on load.
                    CHESTS.put(chestKey(c.getStringOr("title", "Ender Chest")), items);
                }
            }
            return changed;
        } catch (IOException | RuntimeException e) {
            System.err.println("[Endsight] could not read recipe items: " + e);
            return false;
        }
    }

    private static boolean mergeBundledIcons() {
        try (InputStream in = Recipes.class.getResourceAsStream("/endsight-recipes-items.nbt")) {
            if (in == null) return false;
            Path temp = Files.createTempFile("endsight-recipes-items", ".nbt");
            try {
                Files.copy(in, temp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return readIconFile(temp, false);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[Endsight] could not read bundled recipe items: " + e);
            return false;
        }
    }

    static String name(ItemStack s) {
        return Zealots.strip(s.getHoverName().getString()).trim();
    }

    /** A stack of this name the mod has seen, with its lore intact, or null. */
    public static ItemStack icon(String item) {
        ItemStack s = ICONS.get(item);
        if (s != null) return s;
        String key = recipeFor(item);
        return key == null ? null : ICONS.get(key);
    }

    /** Every page of the Accessory Bag as it was last open: the accessories that are on. */
    public static List<ItemStack> accessoryBag() {
        List<ItemStack> out = new ArrayList<>();
        CHESTS.forEach((key, items) -> {
            if (key.startsWith("Accessory Bag #")) out.addAll(items);
        });
        return out;
    }

    /** A stack of this name you are holding or have in storage, or null. */
    public static ItemStack held(String item) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) {
                if (!s.isEmpty() && name(s).equalsIgnoreCase(item)) return s;
            }
        }
        for (PageSnapshot snap : StoragePreview.snapshots().values()) {
            if (snap.page() == StoragePreview.ENDER_CHEST) continue;     // counted from CHESTS below
            for (ItemStack s : snap.items()) if (!s.isEmpty() && name(s).equalsIgnoreCase(item)) return s;
        }
        for (List<ItemStack> chest : CHESTS.values()) {
            for (ItemStack s : chest) if (!s.isEmpty() && name(s).equalsIgnoreCase(item)) return s;
        }
        return null;
    }

    /**
     * The recipe an item is, whatever the server has hung on its name.
     *
     * A helmet in your inventory reads "Fierce Superior Dragon Helmet ✪✪✪✪"; the recipe
     * is "Superior Dragon Helmet". Reforge in front, stars behind, and the first R that
     * did nothing on a piece of armour was exactly this. So the match is the longest
     * recipe name found inside the item's, on letters and digits alone - an exact hit
     * wins, and nothing shorter than the whole recipe name ever matches by accident.
     */
    private static String recipeFor(String itemName) {
        if (RECIPES.containsKey(itemName)) return itemName;
        if (itemName.startsWith("[Lvl ") && RECIPES.containsKey(petFamily(itemName))) return petFamily(itemName);
        String best = null;
        for (String r : RECIPES.keySet()) {
            if (!matchesRecipeName(itemName, r)) continue;
            String needle = plain(r);
            if (best == null || needle.length() > plain(best).length()) best = r;
        }
        return best;
    }

    static boolean matchesRecipeName(String itemName, String recipeName) {
        String needle = plain(recipeName);
        return !needle.isEmpty() && (" " + plain(itemName) + " ").contains(" " + needle + " ");
    }

    /** Letters, digits and single spaces; everything the server decorates with, gone. */
    private static String plain(String s) {
        return s.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static List<ItemStack> containerSlots(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        Container playerInv = mc.player == null ? null : mc.player.getInventory();
        List<ItemStack> out = new ArrayList<>();
        try {
            for (Slot slot : screen.getMenu().slots) {
                if (slot.container != playerInv) out.add(slot.getItem());
            }
        } catch (RuntimeException e) {
            return List.of();
        }
        return out;
    }

    // ── the file ──────────────────────────────────────────────────────────────

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("endsight");
    }

    /**
     * One line per recipe: result, its count, then the nine cells as "count*name",
     * tab-separated; then the categories, one line each: "category: name, name, ...".
     */
    private static void save() {
        List<String> lines = new ArrayList<>();
        lines.add("# result\tcount\tcell0..cell8 as count*name (blank for empty). Rewritten by the mod on every scan.");
        for (Recipe r : RECIPES.values()) {
            if (forgeOnly.get(r.name()) == r) continue;
            StringBuilder sb = new StringBuilder(r.name()).append('\t').append(r.count());
            for (Ingredient i : r.grid()) sb.append('\t').append(i == null ? "" : i.count() + "*" + i.name());
            lines.add(sb.toString());
        }
        lines.add("");
        lines.add("# categories, as the server's menu lists them");
        CATEGORY.forEach((c, names) -> lines.add("@" + c + "\t" + String.join("\t", names)));
        try {
            Files.createDirectories(dir());
            Files.write(dir().resolve("recipes.txt"), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[Endsight] could not write recipes: " + e);
        }
    }

    private static void load() {
        Path f = dir().resolve("recipes.txt");
        boolean hadFile = Files.exists(f);
        try {
            if (hadFile) readRecipes(Files.readAllLines(f, StandardCharsets.UTF_8), false);
            boolean merged = mergeBundledRecipes();
            if (!hadFile || merged) save();
        } catch (IOException | NumberFormatException e) {
            System.err.println("[Endsight] could not read recipes: " + e);
        }
    }

    private static Path recentFile() {
        return dir().resolve("recipe-recent.txt");
    }

    private static void saveRecent() {
        recentDirty = false;
        List<String> lines = new ArrayList<>();
        lines.add("# most recent first");
        lines.addAll(recentRows());
        try {
            Files.createDirectories(dir());
            Files.write(recentFile(), lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[Endsight] could not write recent recipes: " + e);
        }
    }

    private static void loadRecent() {
        Path f = recentFile();
        if (!Files.exists(f)) return;
        try {
            for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#") || !RECIPES.containsKey(line)) continue;
                RECENT.add(line);
                if (RECENT.size() >= RECENT_MAX) break;
            }
        } catch (IOException e) {
            System.err.println("[Endsight] could not read recent recipes: " + e);
        }
    }

    private static boolean mergeBundledRecipes() throws IOException {
        boolean changed = false;
        try (InputStream upgrades = Recipes.class.getResourceAsStream("/endsight-pet-upgrades.txt")) {
            if (upgrades != null) changed = readRecipes(new String(upgrades.readAllBytes(), StandardCharsets.UTF_8).lines().toList(), true);
        }
        // Older versions saved the last viewed upgrade under the base name.
        // Retire only a matching grid, preserving unrelated local recipes.
        for (var entry : petPages.entrySet()) {
            Recipe base = RECIPES.get(entry.getKey());
            if (base == null || !base.uses(base.name())) continue;
            for (String page : entry.getValue()) {
                if (page.equals(base.name())) continue;
                Ingredient[] grid = RECIPES.get(page).grid().clone();
                for (int i = 0; i < grid.length; i++)
                    if (grid[i] != null && base.name().equals(petFamily(grid[i].name())))
                        grid[i] = new Ingredient(base.name(), grid[i].count());
                if (Arrays.equals(grid, base.grid())) {
                    RECIPES.remove(base.name());
                    changed = true;
                    break;
                }
            }
        }
        try (InputStream in = Recipes.class.getResourceAsStream("/endsight-recipes.txt")) {
            if (in == null) return false;
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return readRecipes(text.lines().toList(), true) || changed;
        }
    }

    private static boolean readRecipes(List<String> lines, boolean missingOnly) {
        boolean changed = false;
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t", -1);
            if (line.startsWith("@")) {
                LinkedHashSet<String> in = CATEGORY.computeIfAbsent(p[0].substring(1), k -> new LinkedHashSet<>());
                for (int i = 1; i < p.length; i++) if (!p[i].isBlank() && in.add(p[i])) changed = true;
                continue;
            }
            if (p.length < 11 || p[0].isBlank()) continue;
            Ingredient[] grid = new Ingredient[9];
            for (int i = 0; i < 9; i++) {
                String cell = p[2 + i];
                int star = cell.indexOf('*');
                if (star > 0) grid[i] = new Ingredient(cell.substring(star + 1), Integer.parseInt(cell.substring(0, star)));
            }
            // "-": a grid the bundle used to ship. Only the bundle fills in what is missing,
            // so a wrong shipped recipe - the amethyst armour at one Fine Amethyst a cell -
            // stayed in every recipes.txt it had been written to. A copy identical to the
            // retired one came from the bundle and makes way for the new line; a copy read
            // off your own game differs, and is left alone.
            if (line.startsWith("-")) {
                Recipe mine = RECIPES.get(p[0].substring(1));
                if (missingOnly && mine != null && mine.count() == Integer.parseInt(p[1]) && Arrays.equals(mine.grid(), grid)) {
                    RECIPES.remove(mine.name());
                    changed = true;
                }
                continue;
            }
            Recipe r = new Recipe(p[0], Integer.parseInt(p[1]), grid);
            if (missingOnly && RECIPES.containsKey(r.name())) continue;
            Recipe old = RECIPES.get(r.name());
            if (old == null || !Arrays.equals(old.grid(), r.grid()) || old.count() != r.count()) {
                RECIPES.put(r.name(), r);
                changed = true;
            }
        }
        if (changed) recipesChanged();
        return changed;
    }

    // ── what you have ─────────────────────────────────────────────────────────

    private static Map<String, Integer> holdingsCache;
    private static long holdingsAt;
    private static String holdingsScope;
    private record StoredHoldings(List<ItemStack> items, Map<String, Integer> counts) { }
    private static final Map<Integer, StoredHoldings> storedHoldings = new HashMap<>();
    private static final Map<String, StoredHoldings> chestHoldings = new HashMap<>();

    /**
     * Everything you hold, by name: your inventory, every storage page ever snapshotted,
     * and the ender chest.
     *
     * Counted ten times a second, not every frame. The panel and every tooltip on the
     * screen asked for this fresh, and each count walks every stack in every snapshot
     * and reads its name twice - at a few hundred frames a second that was most of the
     * frame, and the forge menu ran at a tenth of the speed the world did.
     */
    private static Map<String, Integer> holdings() {
        long now = System.currentTimeMillis();
        if (holdingsCache != null && now - holdingsAt < 100 && scope.equals(holdingsScope)) return holdingsCache;
        holdingsAt = now;
        holdingsScope = scope;
        Map<String, Integer> counted = countHoldings();
        // Keep the identity when counts did not change: closest-craft ordering and
        // recipe tooltips should survive the ten-per-second inventory refresh.
        if (holdingsCache == null || !holdingsCache.equals(counted)) holdingsCache = counted;
        return holdingsCache;
    }

    private static Map<String, Integer> countHoldings() {
        Map<String, Integer> have = new HashMap<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) count(have, s);
        }
        if (INV.equals(scope)) return have;
        storedHoldings.keySet().retainAll(StoragePreview.snapshots().keySet());
        for (PageSnapshot snap : StoragePreview.snapshots().values()) {
            // The storage overview keeps its own copy of the ender chest; this list has
            // one already, and counting both read every ender chest item as two.
            if (snap.page() == StoragePreview.ENDER_CHEST) continue;
            StoredHoldings cached = storedCounts(snap.items(), storedHoldings.get(snap.page()));
            storedHoldings.put(snap.page(), cached);
            cached.counts().forEach((name, count) -> have.merge(name, count, Integer::sum));
        }
        chestHoldings.keySet().retainAll(CHESTS.keySet());
        for (Map.Entry<String, List<ItemStack>> chest : CHESTS.entrySet()) {
            StoredHoldings cached = storedCounts(chest.getValue(), chestHoldings.get(chest.getKey()));
            chestHoldings.put(chest.getKey(), cached);
            cached.counts().forEach((name, count) -> have.merge(name, count, Integer::sum));
        }
        return have;
    }

    private static StoredHoldings storedCounts(List<ItemStack> items, StoredHoldings old) {
        if (old != null && old.items() == items) return old;
        Map<String, Integer> counts = new HashMap<>();
        for (ItemStack stack : items) count(counts, stack);
        return new StoredHoldings(items, Map.copyOf(counts));
    }

    private static void count(Map<String, Integer> have, ItemStack s) {
        if (s.isEmpty()) return;
        String n = name(s);
        if (n.isBlank()) return;      // menu filler, not a thing you own
        if (n.startsWith("[Lvl ") && petPages.containsKey(petFamily(n))) {
            have.merge(stackKey(s), s.getCount(), Integer::sum);
            remember(s);
            return;
        }
        have.merge(n, s.getCount(), Integer::sum);
        // A reforge renames the item - "Stellar Obsidian Drill OD-555" - and it is still
        // an OD-555 to every recipe that asks for one, so it counts as both.
        String base = base(n);
        if (base != null) have.merge(base, s.getCount(), Integer::sum);
        remember(s);
    }

    /** The recipe this item is, with a reforge taken off the front, or null. Longest match wins. */
    private static final Map<String, String> baseCache = new HashMap<>();

    private static String base(String name) {
        if (baseCache.containsKey(name)) return baseCache.get(name);
        String best = null;
        for (String key : RECIPES.keySet()) {
            if (!name.endsWith(" " + key)) continue;
            if (best == null || key.length() > best.length()) best = key;
        }
        if (baseCache.size() >= 4096) baseCache.clear();
        baseCache.put(name, best);
        return best;
    }

    /** Ingredients you have enough of, out of the ingredients there are. */
    private static int[] ready(Recipe r, Map<String, Integer> have) {
        int ok = 0;
        List<Ingredient> needs = r.needs();
        for (Ingredient i : needs) if (have.getOrDefault(i.name(), 0) >= i.count()) ok++;
        return new int[]{ok, needs.size()};
    }

    private static boolean complete(int[] ready) {
        return ready[1] > 0 && ready[0] == ready[1];
    }

    /**
     * What a recipe comes down to in raw materials, every sub-recipe expanded, less
     * what you already hold of the intermediates: a Zombie Heart on you is one you do
     * not need the viscera for. Eight Zombie Hearts and a Crystallized Heart is a
     * shopping list of two lines that says nothing about the two thousand viscera
     * under it; this is the two thousand, against what you have.
     */
    private static final Map<Recipe, List<Ingredient>> fullCostCache = new java.util.IdentityHashMap<>();

    static List<Ingredient> fullCost(Recipe r, Map<String, Integer> have) {
        List<Ingredient> cached = fullCostCache.get(r);
        if (cached != null) return cached;
        Map<String, Integer> raw = new LinkedHashMap<>();
        Set<String> path = new HashSet<>();
        path.add(r.name());
        for (Ingredient i : r.needs()) expand(i.name(), i.count(), raw, path);
        List<Ingredient> out = new ArrayList<>();
        raw.forEach((n, c) -> out.add(new Ingredient(n, c)));
        if (fullCostCache.size() >= 512) fullCostCache.clear();
        List<Ingredient> result = List.copyOf(out);
        fullCostCache.put(r, result);
        return result;
    }

    /**
     * Names Dragsim gives to two different items, one of them craftable. Golden Fleece is
     * the material 20 Laurel Leaf trade for, and also a Starfall accessory; recipes know
     * items by name alone, so a Fleece Spool's sixteen fleeces came to 128 Fallen Stars.
     * As an ingredient the name always means the material, which has no recipe.
     */
    private static final Set<String> SAME_NAME = Set.of("Golden Fleece");

    /** The recipe that makes an ingredient, or null for a raw material. */
    private static Recipe making(String ingredient) {
        return SAME_NAME.contains(ingredient) ? null : RECIPES.get(ingredient);
    }

    private static void expand(String item, int count, Map<String, Integer> raw, Set<String> path) {
        Recipe sub = making(item);
        // Tier materials are the useful shopping-list unit. Expand nested forge parts
        // like Fuel Tank, but keep Refined/Fine/Flawed rows readable and exact.
        if (exactTierItem(item) || sub == null || path.contains(item)) {
            raw.merge(item, count, Integer::sum);
            return;
        }
        int crafts = (count + sub.count() - 1) / sub.count();
        path.add(item);
        for (Ingredient i : sub.needs()) expand(i.name(), i.count() * crafts, raw, path);
        path.remove(item);
    }

    // ── the panel ─────────────────────────────────────────────────────────────

    /**
     * Two boxes, not one. The item grid sits on the right of the screen - pages of
     * icons, the categories down its left edge as the server's own menu has them,
     * prev / page / next above, a search box below. A recipe opens in a SEPARATE box
     * on the left, so the grid stays where it is: a craft-up needs three recipes read
     * one after another, and a viewer that replaced the grid meant back, find, click,
     * back, find, click. Now the grid never moves and the left box just changes.
     */
    private static final int CELL = RecipeGrid.CELL;
    private static final int PAD = 6;
    private static final int GAP = 6;
    private static final int HEAD = 22;
    private static final int FOOT = 34;
    private static final int CATS = 22;
    private static final int RECENT_W = 84;
    private static final int RECENT_MAX = 6;          // the recipes you are working through; the pane is only as tall as its rows
    private static final int RECENT_ROW = 18;

    private static String query = "";
    private static String cat = null;           // null = All
    /** Tucked away by the tab on its edge; the tab stays so it can come back. */
    private static boolean shown = true;
    private static final int TAB_W = 9, TAB_H = 28;
    private static int page;
    /** What the left box shows: a recipe, or an item whose uses are listed; null for closed. */
    private static String openRecipe, openUses;

    // ── motion ─────────────────────────────────────────────────────────────────
    // Reset by attachPanel, so a window opens with everything already where it is:
    // the panel is up on every inventory you open, and sliding it in each time would be
    // a wait put in front of the most frequent thing the mod draws.

    /** The grid sliding out from the right edge it lives on (1 out, 0 tucked), and the viewer from the left. */
    private static final Anim panelIn = new Anim(), viewerIn = new Anim();
    /** The selected category's bar, travelling to the new one. */
    private static final Anim catBar = new Anim();
    private static boolean catBarPlaced;
    /** A short push of the cells in the direction you paged (X) or moved category (Y), settling to 0. */
    private static final Anim nudgeX = new Anim(), nudgeY = new Anim();
    private static final int NUDGE = 8;
    private static int drawnPage = -1;
    private static String drawnCat, drawnQuery;
    /** What the viewer showed last, so it can be drawn sliding out after it was closed. */
    private static String leavingRecipe, leavingUses;
    /**
     * Hover glow per cell: on at once, fading over ~120 ms when the mouse moves on. A hover
     * that only snaps reads as flicker when the mouse crosses a grid; one that eases in
     * as well would lag a pointer people sweep fast. Arrays, not Anims: two hundred cells.
     */
    private static final float[] cellGlow = new float[512], catGlow = new float[64], recentGlow = new float[32];
    private static float tabGlow, glowDecay;
    private static long glowNs;

    private static void stepGlow() {
        long now = System.nanoTime();
        float dt = glowNs == 0 ? 0 : Math.min(0.1f, (now - glowNs) / 1e9f);
        glowNs = now;
        glowDecay = (float) Math.exp(-dt * 25);
    }

    private static float glow(float[] glow, int i, boolean hover) {
        if (i < 0 || i >= glow.length) return hover ? 1 : 0;
        float v = hover ? 1 : glow[i] * glowDecay;
        return glow[i] = v < 0.01f ? 0 : v;
    }

    private static void resetMotion() {
        panelIn.set(shown ? 1 : 0);
        boolean open = openRecipe != null || openUses != null;
        viewerIn.set(open ? 1 : 0);
        leavingRecipe = openRecipe;
        leavingUses = openUses;
        catBarPlaced = false;
        drawnPage = -1;
        nudgeX.set(0);
        nudgeY.set(0);
        java.util.Arrays.fill(cellGlow, 0);
        java.util.Arrays.fill(catGlow, 0);
        java.util.Arrays.fill(recentGlow, 0);
        tabGlow = 0;
    }

    /**
     * Whether a recipe is fully in hand, kept per holdings map. The grid asked this of
     * every cell every frame, each time walking the recipe and allocating an int[2];
     * holdings() keeps its map's identity until a count really changes, so the answer
     * can be kept until then.
     */
    private static final Map<Recipe, Boolean> DONE = new java.util.IdentityHashMap<>();
    private static Map<String, Integer> doneHave;

    private static boolean done(Recipe r, Map<String, Integer> have) {
        if (have != doneHave) {
            DONE.clear();
            doneHave = have;
        }
        Boolean d = DONE.get(r);
        if (d == null) DONE.put(r, d = complete(ready(r, have)));
        return d;
    }

    /** A full recipe viewer is distinct from the small item grid on the right. */
    public static boolean overlayOpen() {
        Minecraft mc = Minecraft.getInstance();
        return enabled && panel && !RECIPES.isEmpty() && owner == mc.screen
                && (openRecipe != null || openUses != null);
    }

    /** HUD controls must never draw or receive clicks through a recipe pane. */
    public static boolean overlayOccludes(int x, int y, int w, int h) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof AbstractContainerScreen<?> s) || owner != s
                || !enabled || RECIPES.isEmpty() || StorageOverview.active(s)) return false;
        if (panel) {
            if (shown) {
                Frame f = frame(s);
                if (overlaps(x, y, w, h, f.x, f.y, f.w, f.h)) return true;
            }
            int[] tab = tab(s);
            if (overlaps(x, y, w, h, tab[0], tab[1], tab[2], tab[3])) return true;
            if (openRecipe != null || openUses != null) {
                Viewer v = viewer(s);
                if (overlaps(x, y, w, h, v.x, v.y, v.w, v.h)) return true;
            }
        }
        CloseBox close = closeBox(s);
        return close != null && overlaps(x, y, w, h, close.x, close.y, close.w, close.h);
    }

    private static boolean overlaps(int x, int y, int w, int h, int bx, int by, int bw, int bh) {
        return w > 0 && h > 0 && x < bx + bw && x + w > bx && y < by + bh && y + h > by;
    }
    private static final List<String> trail = new ArrayList<>();
    private static final List<String> RECENT = new ArrayList<>();
    private static boolean recentDirty;

    private static EditBox box;
    private static Screen owner;

    // ── close to craft ───────────────────────────────────────────────────────
    /** The list beside the window: everything, nearest to craftable first. */
    private static boolean closeList = true;
    private static int closePage;
    private static final int CLOSE_W = 172, CLOSE_ROW = 15, CLOSE_HEAD = 22;
    /** The window it belongs beside, and the category it lists. */
    private static final java.util.regex.Pattern ACCESSORY_BAG = java.util.regex.Pattern.compile("^Accessory Bag(?: \\(\\d+/\\d+\\))?$");
    private static final String ACCESSORIES = "Accessories";
    /** Two views: what you have never had, nearest first; and the next tier of what you have. */
    private static final List<String> CLOSE_VIEWS = List.of("Closest Craft", "Upgrades");
    private static int closeView;
    private static final int VIEW_BTN_H = 12;
    /** The grid is tucked while the bag is open, so the list has its room; this is what it was before. */
    private static boolean shownBeforeBag;
    private static Screen bagScreen;

    private record Close(String name, double have, int missing, String shortfall, boolean upgrade) {
    }

    /**
     * One row per family: the next accessory you do not already own.
     *
     * An upgrade eats the tier below it - a Rose Ring's recipe consumes the Rose
     * Talisman - so the data already says which order they go in, and the list can
     * walk it. Showing every tier at once listed the Talisman you are wearing beside
     * the Ring it turns into, three rows for one decision. With the Talisman in hand
     * the row becomes the Ring; when that is made it becomes whatever eats the Ring.
     */
    private static Map<String, Boolean> nextSteps(Map<String, Integer> have) {
        Set<String> accessories = CATEGORY.getOrDefault(ACCESSORIES, new LinkedHashSet<>());
        Map<String, String> upgrade = new HashMap<>();
        for (String name : accessories) {
            Recipe r = RECIPES.get(name);
            if (r == null) continue;
            for (Ingredient i : r.needs()) {
                if (accessories.contains(i.name()) && !i.name().equals(name)) upgrade.put(i.name(), name);
            }
        }
        Set<String> upgrades = new HashSet<>(upgrade.values());
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (String name : accessories) {
            if (upgrades.contains(name)) continue;            // reached by walking, not a start
            List<String> line = new ArrayList<>();            // bottom tier first
            Set<String> seen = new HashSet<>();
            for (String cur = name; cur != null && seen.add(cur); cur = upgrade.get(cur)) line.add(cur);
            // The row is the tier above the HIGHEST one you own. It used to walk up only
            // through tiers still in hand, and an upgrade eats the tier below it: with the
            // Rose Ring made the Talisman is gone, so the walk stopped at the Talisman and
            // offered to craft it again - and a Compactor 6000 put the 4000 back on the
            // list. Owning the top of a line (or a one-tier accessory) means it is done.
            int top = -1;
            for (int i = 0; i < line.size(); i++) if (have.getOrDefault(line.get(i), 0) > 0) top = i;
            if (top == line.size() - 1) continue;
            String next = line.get(top + 1);
            // Owning a tier below makes this row an upgrade, not a thing you have never had.
            if (RECIPES.containsKey(next)) out.put(next, top >= 0);
        }
        return out;
    }

    /**
     * Every recipe, ordered by how near you are to making it.
     *
     * Near means units, not ingredients: a plate wanting 5 Refined Obsidian when you
     * hold 4 is nearer than one wanting 1 Void Plate you have none of, though both are
     * "one ingredient short". Things you can make right now sort to the top, and
     * nothing is filtered out - the list pages through the lot.
     */
    private static Map<String, Integer> closestHave;
    private static long closestRevision = -1;
    private static int closestView = -1;
    private static List<Close> closestCache = List.of();

    private static List<Close> closest(Map<String, Integer> have) {
        if (have == closestHave && closestRevision == recipeRevision && closestView == closeView)
            return closestCache;
        List<Close> out = new ArrayList<>();
        for (Map.Entry<String, Boolean> step : nextSteps(have).entrySet()) {
            String name = step.getKey();
            boolean isUpgrade = step.getValue();
            // Closest Craft is everything you are missing, nearest first - upgrades
            // included, they are missing too. Upgrades narrows it to the next tier of
            // families you already own a piece of.
            if (closeView == 1 && !isUpgrade) continue;
            Recipe r = RECIPES.get(name);
            if (r == null) continue;
            List<Ingredient> needs = r.needs();
            if (needs.isEmpty()) continue;
            long want = 0, got = 0;
            int missing = 0;
            StringBuilder shortfall = new StringBuilder();
            for (Ingredient i : needs) {
                int h = Math.min(have.getOrDefault(i.name(), 0), i.count());
                want += i.count();
                got += h;
                if (h < i.count()) {
                    missing++;
                    if (shortfall.length() > 0) shortfall.append(", ");
                    shortfall.append(i.count() - h).append("x ").append(ingredientName(i.name()));
                }
            }
            out.add(new Close(r.name(), want == 0 ? 1 : got / (double) want, missing, shortfall.toString(), isUpgrade));
        }
        out.sort((a, b) -> {
            if (a.missing == 0 != (b.missing == 0)) return a.missing == 0 ? -1 : 1;
            int c = Double.compare(b.have, a.have);
            if (c != 0) return c;
            c = Integer.compare(a.missing, b.missing);
            return c != 0 ? c : a.name.compareToIgnoreCase(b.name);
        });
        closestHave = have;
        closestRevision = recipeRevision;
        closestView = closeView;
        return closestCache = List.copyOf(out);
    }

    private record CloseBox(int x, int y, int w, int h, int rows) {
    }

    /** Off the window's right edge, as tall as the window; null when it does not fit. */
    private static CloseBox closeBox(AbstractContainerScreen<?> s) {
        if (!enabled || !closeList || RECIPES.isEmpty()) return null;
        // Only beside the Accessory Bag. It was every window, and a list of talismans
        // next to a storage page is just something else covering the screen.
        if (!ACCESSORY_BAG.matcher(Zealots.strip(s.getTitle().getString()).trim()).matches()) return null;
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int x = s.leftPos + s.imageWidth + 6;
        int h = Math.max(CLOSE_HEAD + CLOSE_ROW * 3, s.imageHeight);
        int rows = (h - CLOSE_HEAD - 4) / CLOSE_ROW;
        // The recipe grid lives at the screen's right edge; do not climb into it.
        Frame f = panel && shown ? frame(s) : null;
        int limit = f != null ? f.x - 6 : sw - 4;
        if (x + CLOSE_W > limit) return null;
        return new CloseBox(x, s.topPos, CLOSE_W, h, Math.max(1, rows));
    }

    private static void drawClose(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, Font font,
                                  Map<String, Integer> have, int mx, int my) {
        CloseBox b = closeBox(s);
        if (b == null) return;
        List<Close> list = closest(have);
        int pages = Math.max(1, (list.size() + b.rows - 1) / b.rows);
        closePage = Math.max(0, Math.min(closePage, pages - 1));

        Draw.glass(g, b.x, b.y, b.w, b.h, Theme.RADIUS);
        Draw.text(g, font, CLOSE_VIEWS.get(closeView), b.x + 8, b.y + 6, Theme.muted());
        int[] btn = viewButton(b, font);
        boolean btnHover = mx >= btn[0] && mx < btn[0] + btn[2] && my >= btn[1] && my < btn[1] + btn[3];
        String other = CLOSE_VIEWS.get(1 - closeView);
        Draw.roundedRect(g, btn[0], btn[1], btn[2], btn[3], 4, Draw.alpha(Theme.accent(), btnHover ? 0.9f : 0.2f));
        Draw.textCentered(g, font, other, btn[0] + btn[2] / 2, btn[1] + 2, btnHover ? Theme.bg() : Theme.accent());
        if (pages > 1) Draw.textRight(g, font, (closePage + 1) + "/" + pages, b.x + b.w - 8, b.y + b.h - 12, Theme.dim());
        Draw.rect(g, b.x + 8, b.y + CLOSE_HEAD - 5, b.w - 16, 1, Draw.alpha(Theme.text(), 0.08f));

        int y = b.y + CLOSE_HEAD;
        for (int i = closePage * b.rows; i < list.size() && y + CLOSE_ROW <= b.y + b.h - 4; i++, y += CLOSE_ROW) {
            Close c = list.get(i);
            boolean hover = mx >= b.x + 4 && mx < b.x + b.w - 4 && my >= y && my < y + CLOSE_ROW;
            // Only the row under the cursor gets a background; a list where every line
            // was filled green read as one green block and said nothing.
            if (hover) Draw.roundedRect(g, b.x + 4, y, b.w - 8, CLOSE_ROW - 1, 3, Draw.alpha(Theme.text(), 0.07f));
            ItemStack icon = still(ICONS.get(c.name), hover);
            if (icon != null) g.fakeItem(icon, b.x + 6, y - 1);
            String status = c.missing == 0 ? "\u2713" : String.valueOf(c.missing);
            int statusW = font.width(status);
            Draw.text(g, font, middle(font, c.name, b.w - 32 - statusW), b.x + 24, y + 3,
                    c.missing == 0 ? Theme.pos() : hover ? Theme.text() : Theme.muted());
            Draw.textRight(g, font, status, b.x + b.w - 8, y + 3, c.missing == 0 ? Theme.pos() : Theme.dim());
            if (hover) tooltip(g, font, RECIPES.get(c.name), have, mx, my);
        }
        if (list.isEmpty()) Draw.text(g, font, closeView == 1 ? "nothing to upgrade" : "all owned",
                b.x + 8, b.y + CLOSE_HEAD + 2, Theme.dim());
    }

    /** The switch in the header: x, y, w, h, labelled with the view it goes to. */
    private static int[] viewButton(CloseBox b, Font font) {
        int w = font.width(CLOSE_VIEWS.get(1 - closeView)) + 10;
        return new int[]{b.x + b.w - 6 - w, b.y + 4, w, VIEW_BTN_H};
    }

    /** A click in the list opens that recipe; the header pages. */
    private static boolean clickClose(AbstractContainerScreen<?> s, double mx, double my, int button) {
        CloseBox b = closeBox(s);
        if (b == null || mx < b.x || mx >= b.x + b.w || my < b.y || my >= b.y + b.h) return false;
        List<Close> list = closest(holdings());
        int pages = Math.max(1, (list.size() + b.rows - 1) / b.rows);
        if (my < b.y + CLOSE_HEAD) {
            int[] btn = viewButton(b, Minecraft.getInstance().font);
            if (mx >= btn[0] && mx < btn[0] + btn[2] && my >= btn[1] && my < btn[1] + btn[3]) {
                closeView = 1 - closeView;
                closePage = 0;
            }
            return true;
        }
        int row = (int) ((my - b.y - CLOSE_HEAD) / CLOSE_ROW) + closePage * b.rows;
        if (row >= 0 && row < list.size()) {
            if (button == 1) openUses(list.get(row).name());
            else openRecipe(list.get(row).name());
        }
        return true;
    }

    /** The list scrolls a page at a time, like the grid. */
    private static boolean scrollClose(AbstractContainerScreen<?> s, double mx, double my, double dy) {
        CloseBox b = closeBox(s);
        if (b == null || mx < b.x || mx >= b.x + b.w || my < b.y || my >= b.y + b.h) return false;
        int pages = Math.max(1, (closest(holdings()).size() + b.rows - 1) / b.rows);
        closePage = Math.floorMod(closePage + (dy > 0 ? -1 : 1), pages);
        return true;
    }

    private record Frame(int x, int y, int w, int h, int cols, int rows, int recentW) {
        int catX() { return x + PAD; }
        int recentX() { return x + PAD + CATS; }
        int gridX() { return x + PAD + CATS + (recentW > 0 ? recentW + GAP : 0); }
        int gridY() { return y + HEAD; }
        int gridW() { return cols * CELL; }
        int gridH() { return rows * CELL; }
    }

    private static Frame frame(AbstractContainerScreen<?> s) {
        Minecraft mc = Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        int left = s.leftPos + s.imageWidth + GAP;
        // The storage window hangs its own preview off its right side; leave that room.
        if (StoragePreview.isStorageWindow(s)) left += 9 * 18 + 16;
        int avail = sw - 4 - left;
        int recent = avail >= PAD * 2 + CATS + RECENT_W + GAP + 4 * CELL ? RECENT_W : 0;
        int cols = Math.max(4, Math.min(9, (avail - PAD * 2 - CATS - (recent > 0 ? recent + GAP : 0)) / CELL));
        int w = cols * CELL + PAD * 2 + CATS + (recent > 0 ? recent + GAP : 0);
        int x = sw - 4 - w;
        int y = 4, h = sh - 8;
        int rows = Math.max(2, (h - HEAD - FOOT) / CELL);
        return new Frame(x, y, w, h, cols, rows, recent);
    }

    /** The left box: as wide as the room beside the window allows, up to a comfortable width. */
    private record Viewer(int x, int y, int w, int h) {
    }

    private static Viewer viewer(AbstractContainerScreen<?> s) {
        Minecraft mc = Minecraft.getInstance();
        int sh = mc.getWindow().getGuiScaledHeight();
        int w = Math.min(9 * CELL + PAD * 2, s.leftPos - GAP - 4);
        return new Viewer(4, 4, Math.max(120, w), sh - 8);
    }

    private static void attachPanel(Minecraft client, Screen screen, AbstractContainerScreen<?> container) {
        Frame f = frame(container);
        Font font = client.font;
        int bx = f.gridX() + 3, by = f.y + f.h - FOOT + 16;
        box = new EditBox(font, bx, by, f.gridW() - 6, 11, Component.literal("Search"));
        box.setBordered(false);
        box.setMaxLength(40);
        box.setTextColor(Theme.text());
        box.setHint(Component.literal("Search recipes…"));
        box.setValue(query);
        box.setResponder(v -> {
            query = v;
            expanded = null;
            page = 0;
        });
        owner = screen;
        resetMotion();
        Screens.getWidgets(screen).add(box);
        if (LiveStorageView.active(screen)) {
            box.visible = false;
            box.active = false;
        }

        // As Item Search does: the box first, and the inventory key hidden from the
        // screen while it is focused, so typing "e" types an "e". Escape still closes.
        ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> {
            if (com.endsight.dungeon.TerminalSolver.compactActive(s)) return true;
            if (StorageOverview.active(s)) return true;
            if (!enabled || !panel) return true;
            if (box != null && box.isFocused() && e.key() != 256) {
                box.keyPressed(e);
                String typed = typedText(e);
                if (typed != null) box.insertText(typed);
                return false;
            }
            // R and U over any item, in any window: its recipe, or what it goes into.
            if (e.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_R || e.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_U) {
                return !lookup(container, e.key() == org.lwjgl.glfw.GLFW.GLFW_KEY_U);
            }
            return true;
        });
        ScreenEvents.afterExtract(screen).register((s, g, mx, my, d) -> draw(container, g, mx, my));
        ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> !click(container, click.x(), click.y(), click.button()));
        ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, hx, vy) -> !scroll(container, mx, my, vy));
        ScreenEvents.remove(screen).register(s -> {
            if (bagScreen == s) {
                bagScreen = null;
                shown = shownBeforeBag;
            }
            if (owner == s) {
                owner = null;
                box = null;
            }
        });
    }

    private static String typedText(net.minecraft.client.input.KeyEvent e) {
        int mods = e.modifiers();
        if ((mods & (org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL
                | org.lwjgl.glfw.GLFW.GLFW_MOD_ALT
                | org.lwjgl.glfw.GLFW.GLFW_MOD_SUPER)) != 0) return null;
        boolean shift = (mods & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) != 0;
        int key = e.key();
        if (key >= org.lwjgl.glfw.GLFW.GLFW_KEY_A && key <= org.lwjgl.glfw.GLFW.GLFW_KEY_Z) {
            char c = (char) ('a' + key - org.lwjgl.glfw.GLFW.GLFW_KEY_A);
            return String.valueOf(shift ? Character.toUpperCase(c) : c);
        }
        if (key >= org.lwjgl.glfw.GLFW.GLFW_KEY_0 && key <= org.lwjgl.glfw.GLFW.GLFW_KEY_9) {
            String plain = "0123456789";
            String shifted = ")!@#$%^&*(";
            int i = key - org.lwjgl.glfw.GLFW.GLFW_KEY_0;
            return String.valueOf((shift ? shifted : plain).charAt(i));
        }
        return switch (key) {
            case org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE -> " ";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_MINUS -> shift ? "_" : "-";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_EQUAL -> shift ? "+" : "=";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT_BRACKET -> shift ? "{" : "[";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_BRACKET -> shift ? "}" : "]";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSLASH -> shift ? "|" : "\\";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_SEMICOLON -> shift ? ":" : ";";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_APOSTROPHE -> shift ? "\"" : "'";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_COMMA -> shift ? "<" : ",";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_PERIOD -> shift ? ">" : ".";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_SLASH -> shift ? "?" : "/";
            case org.lwjgl.glfw.GLFW.GLFW_KEY_GRAVE_ACCENT -> shift ? "~" : "`";
            default -> null;
        };
    }

    /**
     * The item under the mouse - a slot of the window, or a cell of our grid - opened
     * as its recipe (R) or its uses (U). The one habit everyone brings from the other
     * item lists, so it works here too, and it works on things in your own inventory
     * that the grid never shows, which is where "what is this even for" gets asked.
     */
    private static boolean lookup(AbstractContainerScreen<?> s, boolean uses) {
        if (com.endsight.dungeon.TerminalSolver.compactActive(s)) return false;
        if (StorageOverview.active(s)) return false;
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow());
        double my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        String name = null;
        for (Slot slot : s.getMenu().slots) {
            int x = s.leftPos + slot.x, y = s.topPos + slot.y;
            if (slot.hasItem() && mx >= x && mx < x + 16 && my >= y && my < y + 16) {
                name = stackKey(slot.getItem());
                break;
            }
        }
        if (name == null && shown) {
            Frame f = frame(s);
            RecipeGrid.Cell hit = hitCell(f, mx, my);
            if (hit != null) name = displayed(hit);
        }
        if (name == null) return false;
        String known = recipeFor(name);
        if (uses) {
            String item = known != null ? known : name;
            if (usesOf(item).isEmpty()) return false;
            openUses(item);
        } else {
            if (known == null) return false;
            String root = index().root(known);
            if (book.tiers(root).size() > 1 && !root.equals(expanded)) focusRecipeInGrid(known, frame(s));
            openRecipe(known);
        }
        shown = true;
        // A key, so no slide: keyboard lookups answer in the same frame.
        panelIn.set(1);
        viewerIn.set(1);
        return true;
    }

    private static RecipeIndex book, visibleBook;
    private static RecipeGrid grid;
    private static String visibleQuery, visibleCategory, expanded;
    private static final Anim unfold = new Anim(0);
    private static boolean folding;
    private static List<String> visibleCache = List.of();
    private static final Map<String, String> faces = new HashMap<>();

    private static RecipeIndex index() {
        if (book == null) {
            book = new RecipeIndex(RECIPES, CATEGORY, key -> {
                ItemStack icon = recipeIcon(key);
                Rarity.Info info = icon == null ? null : Rarity.read(icon);
                return info == null || info.type() == null ? "" : info.type();
            });
        }
        return book;
    }

    private static List<String> visible() {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (index() == visibleBook && q.equals(visibleQuery)
                && java.util.Objects.equals(cat, visibleCategory)) return visibleCache;
        visibleQuery = q;
        visibleCategory = cat;
        visibleBook = book;
        visibleCache = book.browse(cat, q);
        faces.clear();
        for (String start : visibleCache) faces.put(start, book.face(start, cat, q));
        if (expanded != null && !visibleCache.contains(expanded)) expanded = null;
        return visibleCache;
    }

    private static RecipeGrid layout(Frame f) {
        List<String> list = visible();
        if (grid == null || grid.index != book || grid.names != list || grid.cols != f.cols
                || grid.height != f.gridH() || !java.util.Objects.equals(grid.expanded, expanded)) {
            grid = new RecipeGrid(book, list, cat, expanded, f.cols, f.gridH());
            if (expanded != null) page = grid.pageOf(expanded);
            Arrays.fill(cellGlow, 0);
        }
        page = Math.clamp(page, 0, grid.pages.size() - 1);
        return grid;
    }

    private static String displayed(RecipeGrid.Cell cell) {
        return cell.tier() ? cell.key() : faces.getOrDefault(cell.key(), cell.key());
    }

    private static RecipeGrid.Cell hitCell(Frame f, double x, double y) {
        RecipeGrid.Page p = layout(f).pages.get(page);
        if (p.trayY >= 0 && unfold.value() < 1 && y >= f.gridY() + p.trayY) return null;
        return p.hit(x - f.gridX(), y - f.gridY());
    }

    private static void toggleFamily(String key, Frame f) {
        if (key.equals(expanded)) {
            folding = !folding;
        } else {
            folding = false;
            expanded = key;
            unfold.set(0);
            layout(f);
        }
    }

    private static final List<String> SIDEBAR = new ArrayList<>(RecipeIndex.CATEGORIES);
    static { SIDEBAR.addFirst(null); } // All is the star above the activity icons.

    private static List<String> categories() { return SIDEBAR; }

    /**
     * The height of one category button. A cell, unless the window is too short for all of
     * them: at high GUI scales a full column ran off the bottom of the screen and took
     * the last categories with them. The 22 is the tuck-away tab under the column.
     */
    private static int catStep(Frame f) {
        return Math.max(12, Math.min(CELL, (f.h() - HEAD - 4 - 22) / categories().size()));
    }

    private static List<String> recentRows() {
        return RECENT.stream()
                .filter(RECIPES::containsKey)
                .distinct()
                .limit(RECENT_MAX)
                .toList();
    }

    private static void touchRecent(String name) {
        if (!RECIPES.containsKey(name)) return;
        RECENT.remove(name);
        RECENT.add(0, name);
        while (RECENT.size() > RECENT_MAX) RECENT.remove(RECENT.size() - 1);
        // Saved with the icons on the tick, not here: a disk write inside the click
        // handler stalled the panel's open animation for that frame.
        recentDirty = true;
    }

    private static void focusRecipeInGrid(String name, Frame f) {
        String start = index().root(name);
        if (!index().browse(cat, "").contains(start)) cat = book.category(name);
        if (!query.isEmpty()) {
            query = "";
            if (box != null) box.setValue("");
        }
        expanded = book.tiers(start).size() > 1 ? start : null;
        folding = false;
        unfold.set(1);
        page = layout(f).pageOf(start);
    }

    private static final Map<String, ItemStack> OWN_FACES = new HashMap<>();

    private static ItemStack categoryIcon(String c) {
        if (c != null) {
            ItemStack own = ICONS.get(c);
            if (own != null) return own;
            // The mod's own categories are not buttons in the server's menu, so they have no
            // face to copy: a vanilla item each, with the enchant glint. A first item, such
            // as Dungeons' Nightfall Helmet, would make the button look like one more
            // armour set rather than a group.
            ItemStack face = OWN_FACES.get(c);
            if (face == null) {
                net.minecraft.world.item.Item item = switch (c) {
                    case "Rift" -> net.minecraft.world.item.Items.DEAD_BUSH;
                    case "Dungeons" -> net.minecraft.world.item.Items.WITHER_SKELETON_SKULL;
                    case "Fishing" -> net.minecraft.world.item.Items.FISHING_ROD;
                    case "Mayors" -> net.minecraft.world.item.Items.SPYGLASS;
                    case "Pets & Utility" -> net.minecraft.world.item.Items.CHEST;
                    default -> null;
                };
                if (item != null) OWN_FACES.put(c, face = glinting(item));
            }
            if (face != null) return face;
            // Any other category with no button wears its first item's face, not a letter.
            for (String n : CATEGORY.getOrDefault(c, new LinkedHashSet<>())) {
                ItemStack s = ICONS.get(n);
                if (s != null) return s;
            }
            return null;
        }
        for (Map.Entry<String, ItemStack> e : ICONS.entrySet()) {
            if (e.getKey().startsWith("All Recipes")) return e.getValue();
        }
        return null;
    }

    /**
     * The icon as the grid draws it: without its enchant glint unless the mouse is on it.
     *
     * The game keeps every GUI item it has drawn in an atlas and reuses the picture, except
     * for items it calls animated, and a glint makes an item animated. Those are drawn again
     * into the atlas every frame, each in a render pass of its own. A quarter of Dragsim's
     * recipe items glint, so a page of the grid redrew dozens of items every frame, and a
     * player's menus ran at under half the frame rate with the panel out (a JFR profile of
     * the recipes game test put GuiItemAtlas.drawToSlot under nearly all of the panel's
     * cost; a player reported it with a clip of the forge going from 41 to 99 fps when the
     * panel was put away). The copy without the glint is cached by the icon's identity, so
     * it is drawn once and then reused like any other item.
     */
    private static final Map<ItemStack, ItemStack> STILL = new java.util.IdentityHashMap<>();

    private static ItemStack still(ItemStack icon, boolean hover) {
        if (icon == null || hover) return icon;
        // Icons without a glint are kept as themselves, so hasFoil (an enchantment lookup)
        // is asked once per icon rather than once per cell per frame.
        ItemStack s = STILL.get(icon);
        if (s == null) {
            if (STILL.size() >= 4096) STILL.clear();
            if (icon.hasFoil()) {
                s = icon.copy();
                s.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
            } else {
                s = icon;
            }
            STILL.put(icon, s);
        }
        return s;
    }

    private static ItemStack glinting(net.minecraft.world.item.Item item) {
        ItemStack s = new ItemStack(item);
        s.set(net.minecraft.core.component.DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    private static void draw(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my) {
        if (com.endsight.dungeon.TerminalSolver.compactActive(s)) return;
        if (StorageOverview.active(s)) {
            if (box != null) { box.visible = false; box.active = false; box.setFocused(false); }
            return;
        }
        if (!enabled || RECIPES.isEmpty()) {
            if (box != null) box.visible = false;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        // This overlay is painted after the inventory. Starting its own stratum
        // prevents every grid rim from searching the inventory's GUI layer tree.
        g.nextStratum();
        // The close list stands on its own: it is beside the window, not part of the
        // grid, and it is still worth having with the grid tucked away.
        // closeBox first: Java evaluates holdings() before drawClose can refuse, and a
        // non-Accessory screen was paying for a full inventory + storage merge for nothing.
        if (closeList && closeBox(s) != null) drawClose(s, g, font, holdings(), mx, my);
        if (panel) {
            stepGlow();
            float in = panelIn.glide(shown ? 1 : 0, Theme.GLIDE_MS);
            // The widget draws at its resting place, under us; hidden until the panel
            // arrives there, or its text shows through beside a panel still sliding.
            if (box != null) { box.visible = shown && in >= 1f; box.active = true; }
            drawTab(s, g, font, mx, my);
            // Only counted when something will draw with it; a tucked-away panel used to
            // rescan inventory and every snapshot regardless.
            boolean viewerUp = openRecipe != null || openUses != null || viewerIn.value() > 0.001f;
            Map<String, Integer> have = in > 0.001f || viewerUp ? holdings() : Map.of();
            if (in > 0.001f) {
                // Slides from and back to the screen edge it lives against, so the tab
                // reads as what pulls it out. No hover while moving: the cells are not
                // where the mouse thinks they are yet.
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate((1 - in) * (frame(s).w() + 8), 0);
                try { drawGrid(s, g, font, have, in >= 1f ? mx : -10_000, in >= 1f ? my : -10_000); }
                finally { pose.popMatrix(); }
            }
            // The viewer is not part of the grid: a recipe opened from the accessory
            // list has to be readable with the grid tucked away.
            boolean open = openRecipe != null || openUses != null;
            if (open) { leavingRecipe = openRecipe; leavingUses = openUses; }
            float vin = viewerIn.glide(open ? 1 : 0, open ? Theme.GLIDE_MS : 180);
            if (vin > 0.001f && (leavingRecipe != null || leavingUses != null)) {
                // Closed, it is drawn with what it last showed while it slides off the left
                // edge. drawViewer only reads these, so swapping them for the draw is safe.
                String keepRecipe = openRecipe, keepUses = openUses;
                openRecipe = leavingRecipe;
                openUses = leavingUses;
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(-(1 - vin) * (viewer(s).w() + 8), 0);
                boolean live = open && vin >= 1f;
                try { drawViewer(s, g, font, have, live ? mx : -10_000, live ? my : -10_000); }
                finally {
                    pose.popMatrix();
                    openRecipe = keepRecipe;
                    openUses = keepUses;
                }
            }
        } else if (box != null) {
            box.visible = false;
        }
        // Last, and outside every gate: the tooltip belongs to whatever is hovered, and
        // hovering the accessory list used to build one that nothing ever drew.
        if (pendingTip == null && (panel || closeList)) {
            // A slot's own tooltip was drawn by the screen before this overlay, so the panel's
            // icons and counts landed on top of it, right across a Hyperion's abilities
            // (Fear's screenshots, 2026-11-16). Drawn again here, last, the way LiveStorageView
            // does; with nothing hovered or something carried the game draws nothing.
            g.nextStratum();
            s.extractTooltip(g, mx, my);
        }
        drawTip(g, font);
    }

    /**
     * The tab that tucks the panel away: x, y, w, h. Over the category column while
     * the panel is out, on the screen's right edge once it is tucked.
     *
     * It used to hang off the panel's left edge, halfway down - which is where the
     * game stacks the potion-effect boxes, so with a few effects up a dark tab sat on
     * a dark box and could not be found. The top of the category column is the one
     * strip of the panel nothing else uses.
     */
    private static int[] tab(AbstractContainerScreen<?> s) {
        Frame f = frame(s);
        if (shown) {
            // Just under the recent list, against the grid; without a recent column
            // (a narrow screen) it goes under the categories instead.
            if (f.recentW() > 0) {
                int w = 34;
                return new int[]{f.recentX() + f.recentW() + 1 - w, f.gridY() - 3 + recentPaneH(f) + 4, w, 16};
            }
            return new int[]{f.catX() - 3, f.gridY() + categories().size() * catStep(f) + 6, CATS + 1, 16};
        }
        int sw = Minecraft.getInstance().getWindow().getGuiScaledWidth();
        return new int[]{sw - TAB_W - 1, f.y + f.h / 2 - TAB_H / 2, TAB_W, TAB_H};
    }

    private static void drawTab(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, Font font, int mx, int my) {
        int[] t = tab(s);
        boolean hover = mx >= t[0] && mx < t[0] + t[2] && my >= t[1] && my < t[1] + t[3];
        tabGlow = hover ? 1 : tabGlow * glowDecay;
        float a = 0.25f + 0.75f * tabGlow;
        // Accent, not surface: it can land on a potion-effect box, and there a dark
        // chip on a dark box is how it went missing the first time.
        if (shown) {
            Draw.roundedRect(g, t[0], t[1], t[2], t[3], 4, Draw.alpha(Theme.accent(), a));
        } else {
            Draw.roundedRect(g, t[0], t[1], t[2], t[3], 4, Draw.alpha(Theme.accent(), a), true, false, true, false);
        }
        Draw.textCentered(g, font, shown ? "›" : "‹", t[0] + t[2] / 2, t[1] + t[3] / 2 - 4, Draw.lerp(Theme.accent(), Theme.bg(), tabGlow));
    }

    private static void drawPage(GuiGraphicsExtractor g, Font font, Map<String, Integer> have, Frame f,
                                 RecipeGrid.Page p, int mx, int my, int gx, int gy) {
        int w = f.gridW();
        RecipeGrid.Cell hit = p.hit(mx - f.gridX(), my - f.gridY());
        int hidden = Math.round(p.trayH * (1 - unfold.value()));
        if (hidden > 0 && hit != null && hit.y() >= p.trayY) hit = null;
        if (p.cells.isEmpty()) {
            Draw.textCentered(g, font, "No matches", gx + w / 2, gy + 9, Theme.muted());
            return;
        }
        for (var label : p.labels) {
            int y = gy + label.y() + 3 - (label.y() >= p.trayY ? hidden : 0);
            String title = fit(font, label.text(), w - 5);
            Draw.text(g, font, title, gx + 2, y, Theme.muted());
            int after = font.width(title) + 7;
            if (after < w) Draw.rect(g, gx + after, y + 4, w - after, 1, Draw.alpha(Theme.text(), .18f));
        }
        if (p.trayY >= 0 && p.trayH - hidden > 2) {
            int y = gy + p.trayY;
            Draw.roundedRect(g, gx, y + 1, w, p.trayH - hidden - 2, 3, Draw.alpha(Theme.raised(), .85f));
            Draw.rect(g, gx, y + 2, 1, Math.max(0, p.trayH - hidden - 4), Theme.accent());
            if (hidden < p.trayH - RecipeGrid.HEADER) {
                List<String> steps = book.tiers(expanded);
                String current = hit != null && hit.tier() ? hit.key()
                        : openRecipe != null && steps.contains(openRecipe) ? openRecipe : null;
                String title = current == null ? "Upgrades"
                        : current.startsWith("[Lvl ") ? ingredientName(current) : current;
                String count = book.branched(expanded) ? "Paths" : current == null ? Integer.toString(steps.size())
                        : (steps.indexOf(current) + 1) + "/" + steps.size();
                int color = current != null && current.startsWith("[Lvl ") ? PET_COLOURS[petTier(current)] : Theme.text();
                Draw.text(g, font, fit(font, title, w - 13 - font.width(count)), gx + 5, y + 4, color);
                Draw.textRight(g, font, count, gx + w - 4, y + 4, Theme.muted());
            }
        }
        // Keep the row batches. One stratum per item makes the inventory expensive on full pages.
        int row = -1;
        for (int i = 0; i < p.cells.size(); i++) {
            RecipeGrid.Cell cell = p.cells.get(i);
            if (cell.y() != row) {
                row = cell.y();
                g.nextStratum();
            }
            if (cell.tier() && row + CELL + (cell.caption().isEmpty() ? 0 : 10) > p.trayY + p.trayH - hidden + 1) continue;
            int px = gx + cell.x(), py = gy + row - (row >= p.trayY && !cell.tier() ? hidden : 0);
            String name = displayed(cell);
            Recipe r = RECIPES.get(name);
            boolean hover = hit == cell;
            List<String> path = cell.tier() ? null : book.tiers(cell.key());
            boolean family = path != null && path.size() > 1;
            boolean active = family && cell.key().equals(expanded);
            boolean selected = active || name.equals(openRecipe);
            boolean ready = done(r, have);
            if (family && !ready) {
                for (int j = 0; j < path.size(); j++) {
                    if (done(RECIPES.get(path.get(j)), have)) { ready = true; break; }
                }
            }
            int tint = ready ? Theme.pos() : selected ? Theme.accent() : 0;
            slab(g, px + 1, py + 1, CELL - 2, CELL - 2, tint, .26f, glow(cellGlow, i, hover));
            ItemStack icon = still(recipeIcon(name), hover);
            if (icon == null && forgeOnly.containsKey(name)) icon = forgeFace(name);
            if (icon != null) g.fakeItem(icon, px + 2, py + 2);
            else Draw.text(g, font, name.substring(0, 1), px + 7, py + 6, Theme.text());
            if (family) {
                // One little corner tab for an expandable item. Its direction follows the row.
                Draw.rect(g, px + 12, py + 12, 7, 7, Theme.bg());
                int c = active ? Theme.accent() : ready ? Theme.pos() : Theme.text();
                for (int j = 0; j < 3; j++)
                    Draw.rect(g, px + 13 + j, py + (active ? 16 - j : 14 + j), 5 - j * 2, 1, c);
            } else if (ForgeRecipes.isForge(name)) {
                Draw.text(g, font, "F", px + CELL - 8, py + 2, Theme.accent());
            }
            if (cell.tier()) {
                if (name.startsWith("[Lvl ")) {
                    Draw.rect(g, px + 3, py + 16, 14, 2, PET_COLOURS[petTier(name)]);
                }
                if (selected) Draw.rect(g, px + 4, py, 12, 2, Theme.accent());
                if (have.getOrDefault(name, 0) > 0 && !SAME_NAME.contains(name)) {
                    Draw.rect(g, px + 1, py + 1, 8, 7, Theme.bg());
                    Draw.rect(g, px + 2, py + 4, 1, 2, Theme.pos());
                    for (int j = 0; j < 4; j++) Draw.rect(g, px + 3 + j, py + 5 - j, 1, 2, Theme.pos());
                }
            }
            if (!cell.caption().isEmpty()) {
                Draw.textCentered(g, font, fit(font, cell.caption(), cell.span() - 2), px + CELL / 2, py + CELL,
                        selected || hover ? Theme.text() : ready ? Theme.pos() : Theme.muted());
            }
            if (hover) {
                if (family) familyTip(path, active, have, mx, my);
                else tooltip(g, font, r, have, mx, my);
            }
        }
    }

    private static List<String> lastFamily;
    private static List<Component> familyLines;
    private static Map<String, Integer> familyHave;
    private static boolean familyActive;

    private static void familyTip(List<String> steps, boolean active, Map<String, Integer> have, int mx, int my) {
        tipX = mx;
        tipY = my;
        pendingStyle = null;
        if (steps == lastFamily && familyHave == have && active == familyActive) {
            pendingTip = familyLines;
            return;
        }
        lastFamily = steps;
        familyHave = have;
        familyActive = active;
        List<Component> tip = new ArrayList<>();
        tip.add(Component.literal("§f" + (book.branched(steps.getFirst()) ? "Upgrade paths" : "Upgrades")));
        for (String key : steps) {
            boolean owned = have.getOrDefault(key, 0) > 0 && !SAME_NAME.contains(key);
            boolean craftable = done(RECIPES.get(key), have);
            String label = key.startsWith("[Lvl ") ? ingredientName(key) : key;
            String prev = book.parent(key);
            String from = prev != null && book.branched(steps.getFirst()) ? " §8← " + prev : "";
            tip.add(Component.literal((craftable ? "§a" : "§7") + label + (owned ? " §b✓" : "")
                    + (craftable ? " §a•" : "") + from));
        }
        tip.add(Component.literal(active ? "§8Click to collapse" : "§8Click to expand"));
        pendingTip = familyLines = tip;
    }

    // A Forge scan can precede the first sighting of the actual item. Use a temporary
    // material icon, never serialize it as the server's item or use its lore.
    private static ItemStack forgeFace(String name) {
        return OWN_FACES.computeIfAbsent(name, key -> new ItemStack(switch (ForgeRecipes.info(key).category()) {
            case "Drills", "Pickaxes" -> net.minecraft.world.item.Items.DIAMOND_PICKAXE;
            case "Perfect Gemstones" -> net.minecraft.world.item.Items.AMETHYST_SHARD;
            case "Drill Parts" -> net.minecraft.world.item.Items.PISTON;
            case "Reforge Stones" -> net.minecraft.world.item.Items.PRISMARINE_CRYSTALS;
            default -> net.minecraft.world.item.Items.IRON_INGOT;
        }));
    }

    private static void drawGrid(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, Font font, Map<String, Integer> have, int mx, int my) {
        Frame f = frame(s);
        g.nextStratum();
        // Glass, and a pane round each thing rather than round the lot: one big pane
        // over the world is a dim window, three small ones are shelves you can see past.
        // There was a solid look once; nobody wanted it back once this existed.
        Draw.glass(g, f.catX() - 3, f.gridY() - 3, 23, categories().size() * catStep(f) + 4, 5);
        if (f.recentW() > 0) Draw.glass(g, f.recentX() - 1, f.gridY() - 3, f.recentW() + 2, recentPaneH(f), 5);
        Draw.glass(g, f.gridX() - 4, f.y, f.gridW() + 8, f.h, Theme.RADIUS);

        if (expanded != null && unfold.glide(folding ? 0 : 1, 160) <= 0 && folding) {
            String closed = expanded;
            expanded = null;
            folding = false;
            page = layout(f).pageOf(closed);
        }
        RecipeGrid layout = layout(f);
        int pages = layout.pages.size();

        // Which way the content just moved, if it did. Typing is left alone: it resets the
        // page on every key, and a list that twitches while you type is worse than none.
        if (drawnPage >= 0) {
            if (!java.util.Objects.equals(cat, drawnCat)) {
                List<String> cats = categories();
                nudgeY.set(Integer.compare(cats.indexOf(cat), cats.indexOf(drawnCat)) * NUDGE);
                java.util.Arrays.fill(cellGlow, 0);
            } else if (page != drawnPage && java.util.Objects.equals(query, drawnQuery)) {
                nudgeX.set(Integer.compare(page, drawnPage) * NUDGE);
                java.util.Arrays.fill(cellGlow, 0);
            }
        }
        drawnPage = page;
        drawnCat = cat;
        drawnQuery = query;
        int dx = Math.round(nudgeX.glide(0, 180)), dy = Math.round(nudgeY.glide(0, 180));

        // Header: prev, page, next, over the grid.
        int hy = f.y + 5;
        chip(g, font, "◀", f.gridX(), hy, 14, mx, my);
        chip(g, font, "▶", f.gridX() + f.gridW() - 14, hy, 14, mx, my);
        String counter = (page + 1) + "/" + pages;
        String label = cat == null ? "All" : cat;
        if (font.width(label) + font.width(counter) + 44 > f.gridW()) label = "";
        Draw.textCentered(g, font, label.isEmpty() ? counter : label + "   " + counter,
                f.gridX() + f.gridW() / 2, hy + 3, Theme.text());

        // The categories, down the left edge.
        int cx = f.catX(), cy = f.gridY(), barY = -1, ci = 0, step = catStep(f), ch = step - 2;
        for (String c : categories()) {
            boolean on = c == null ? cat == null : c.equals(cat);
            boolean hover = mx >= cx && mx < cx + 18 && my >= cy && my < cy + ch;
            slab(g, cx, cy, 18, ch, on ? Theme.accent() : 0, 0.3f, glow(catGlow, ci++, hover));
            ItemStack icon = categoryIcon(c);
            if (icon != null) g.fakeItem(icon, cx + 1, cy + (ch - 16) / 2);
            else Draw.textCentered(g, font, c == null ? "All" : c.substring(0, 1), cx + 9, cy + (ch - 8) / 2, on ? Theme.accent() : Theme.muted());
            if (on) barY = cy;
            if (hover) {
                pendingTip = List.of(Component.literal(c == null ? "All" : c));
                pendingStyle = null;
                tipX = mx;
                tipY = my;
            }
            cy += step;
        }
        if (barY >= 0) {
            // One bar that travels, as in the menu's sidebar; placed fresh on a new window.
            if (!catBarPlaced) { catBar.set(barY); catBarPlaced = true; }
            Draw.rect(g, f.catX() - 3, Math.round(catBar.glide(barY, 180)) + (ch - 12) / 2, 1, 12, Theme.accent());
        }
        if (f.recentW() > 0) drawRecent(g, font, f, have, mx, my);
        // The grid.
        int gx = f.gridX(), gy = f.gridY();
        // Clipped only while nudged, so a pushed edge column cannot poke past the pane. Not
        // otherwise: a scissor is not moved by the pose, and while the panel slides it would
        // cut the grid at its resting place.
        boolean clip = (dx != 0 || dy != 0) && panelIn.value() >= 1f;
        if (clip) g.enableScissor(gx, gy, gx + f.gridW(), gy + f.gridH());
        try {
            drawPage(g, font, have, f, layout.pages.get(page), mx, my, gx + dx, gy + dy);
        } finally {
            if (clip) g.disableScissor();
        }

        // The two keys, said once where the eye lands anyway; nobody reads a settings
        // description to learn a keybind.
        g.nextStratum();
        Draw.textCentered(g, font, f.cols < 6 ? "R recipe  U uses" : "R  recipe     U  uses", f.gridX() + f.gridW() / 2,
                f.y + f.h - FOOT + 1, Theme.dim());

        // Footer: the search box. The widget draws itself with the screen, UNDER this
        // panel, so what it wrote is painted over by now - the frame, the text and the
        // caret are drawn again here on top; the widget is only kept for the typing.
        int by = f.y + f.h - FOOT + 13;
        boolean focused = box != null && box.isFocused();
        Draw.roundedOutline(g, f.gridX(), by, f.gridW(), 17, 5,
                focused || !query.isEmpty() ? Theme.accent() : Draw.alpha(Theme.line(), 0.8f), Theme.input());
        String shown = query.isEmpty() && !focused ? "Search recipes…" : query;
        int tx = f.gridX() + 5, ty = by + 5;
        Draw.text(g, font, fit(font, shown, f.gridW() - 12), tx, ty, query.isEmpty() ? Theme.dim() : Theme.text());
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            Draw.rect(g, tx + font.width(fit(font, query, f.gridW() - 12)) + 1, ty - 1, 1, 10, Theme.text());
        }
    }

    /** How many recent rows fit and exist. */
    private static int recentCount(Frame f) {
        return Math.min(recentRows().size(), RECENT_MAX);
    }

    /** The recent pane spans the category column exactly: top with the first icon, bottom with the last. */
    private static int recentPaneH(Frame f) {
        return Math.max(categories().size() * catStep(f) + 4, 18 + RECENT_MAX * RECENT_ROW);
    }

    /** Rows stretch so six of them fill the pane under its label. */
    private static int recentRowH(Frame f) {
        return Math.max(RECENT_ROW, (recentPaneH(f) - 18) / RECENT_MAX);
    }

    private static void drawRecent(GuiGraphicsExtractor g, Font font, Frame f, Map<String, Integer> have, int mx, int my) {
        int x = f.recentX(), y = f.gridY() + 13, rh = recentRowH(f);
        Draw.text(g, font, "Recent", x + 2, f.gridY() + 1, Theme.muted());
        List<String> list = recentRows();
        int max = recentCount(f);
        if (max == 0) {
            // Says what will appear here, not just that nothing has: "none" read as broken.
            for (String line : Draw.wrap(font, "Recipes you open stay here", Math.max(20, f.recentW() - 4), 3)) {
                Draw.text(g, font, line, x + 2, y + 5, Theme.dim());
                y += 10;
            }
            return;
        }
        for (int i = 0; i < max; i++) {
            String name = list.get(i);
            Recipe r = RECIPES.get(name);
            if (r == null) continue;
            int ry = y + i * rh;
            boolean hover = mx >= x && mx < x + f.recentW() && my >= ry && my < ry + rh;
            boolean done = done(r, have);
            boolean isOpen = name.equals(openRecipe);
            slab(g, x, ry, f.recentW(), rh - 1, isOpen ? Theme.accent() : done ? Theme.pos() : 0,
                    isOpen ? 0.32f : 0.18f, glow(recentGlow, i, hover));
            ItemStack icon = still(recipeIcon(name), hover);
            if (icon != null) g.fakeItem(icon, x + 1, ry + (rh - 16) / 2);
            Draw.text(g, font, fit(font, name.startsWith("[Lvl 1] ") ? name.substring(8) : name, f.recentW() - 32), x + 20, ry + (rh - 8) / 2,
                    done ? Theme.pos() : Theme.text());
            boolean overX = hover && mx >= x + f.recentW() - 12;
            Draw.text(g, font, "x", x + f.recentW() - 9, ry + (rh - 8) / 2, overX ? Theme.neg() : Theme.dim());
            if (hover && !overX) tooltip(g, font, r, have, mx, my);
        }
    }

    /**
     * The slab an item sits on: a rim round the item, so what shows through is the
     * world, not a block of colour. A tint goes on the rim and, faintly, inside it.
     * Four strips with the corner pixels left off, not two rounded shapes: a rounded
     * outline is fourteen fills and there are a hundred-odd cells a frame.
     */
    private static void slab(GuiGraphicsExtractor g, int x, int y, int w, int h, int tint, float tintAlpha, boolean hover) {
        slab(g, x, y, w, h, tint, tintAlpha, hover ? 1f : 0f);
    }

    /** {@code hover} from 0 to 1, so a cell the mouse just left fades rather than snaps. */
    private static void slab(GuiGraphicsExtractor g, int x, int y, int w, int h, int tint, float tintAlpha, float hover) {
        int rim = tint != 0 ? Draw.alpha(tint, 0.85f + 0.15f * hover) : Draw.alpha(Theme.text(), 0.16f + 0.29f * hover);
        Draw.frame(g, x, y, w, h, rim);
        if (tint != 0) Draw.rect(g, x + 1, y + 1, w - 2, h - 2, Draw.alpha(tint, 0.16f + 0.14f * hover));
        else if (hover > 0.02f) Draw.rect(g, x + 1, y + 1, w - 2, h - 2, Draw.alpha(Theme.text(), 0.1f * hover));
    }

    private static int chip(GuiGraphicsExtractor g, Font font, String text, int x, int y, int w, int mx, int my) {
        int cw = w > 0 ? w : font.width(text) + 10;
        boolean hover = mx >= x && mx < x + cw && my >= y && my < y + 14;
        Draw.roundedRect(g, x, y, cw, 14, 4, hover ? Theme.hover() : Theme.raised());
        Draw.textCentered(g, font, text, x + cw / 2, y + 3, hover ? Theme.text() : Theme.muted());
        return cw;
    }

    private static String tipFor;
    private static Map<String, Integer> tipHave;
    private static List<Component> tipLines;
    private static net.minecraft.resources.Identifier tipStyle;
    private static ItemStack tipIcon;
    private static long tipForgeRevision = -1;
    private static long tipBuiltAt;
    /** How long a kept tooltip is trusted. Other mods can add lines to an item's tooltip a moment
     *  after it is first built, a price fetched in the background for example, and a tooltip kept
     *  for as long as the mouse stays put never showed them. Twice a second is still nothing next
     *  to rebuilding every frame. */
    private static final long TIP_REFRESH_MS = 500;

    /**
     * Kept while the mouse stays on the same cell and the holdings are the same count:
     * building it means the game's own tooltip plus the whole build tree, which is a
     * lot to do four hundred times a second for a box that does not change.
     */
    private static void tooltip(GuiGraphicsExtractor g, Font font, Recipe r, Map<String, Integer> have, int mx, int my) {
        ItemStack icon = ICONS.get(r.name());
        long forgeRevision = ForgeRecipes.revision();
        long now = System.currentTimeMillis();
        if (r.name().equals(tipFor) && have == tipHave && icon == tipIcon && tipForgeRevision == forgeRevision
                && now - tipBuiltAt < TIP_REFRESH_MS) {
            pendingTip = tipLines;
            pendingStyle = tipStyle;
            tipX = mx;
            tipY = my;
            return;
        }
        tipFor = r.name();
        tipBuiltAt = now;
        tipHave = have;
        tipIcon = icon;
        tipForgeRevision = forgeRevision;
        List<String> lines = new ArrayList<>();
        List<Component> item = new ArrayList<>();
        // The item as the game would show it - its stats and what it does - because
        // "what does this even give" is the question a grid of icons raises first.
        // Kept as components, font and all: see itemLines.
        if (petPages.containsKey(petFamily(r.name()))) {
            item.add(Component.literal(ingredientName(r.name())).withColor(PET_COLOURS[petTier(r.name())] & 0xFFFFFF));
        } else if (icon != null) {
            item.addAll(itemLines(icon));
            lines.add("");
        } else {
            lines.add(r.name());
        }
        ForgeRecipes.Info forge = ForgeRecipes.info(r.name());
        if (forge != null) {
            lines.add("§6Forge craft: " + forge.category() + (forge.duration().isBlank() ? "" : " • " + forge.duration()));
            if (forgeFees.containsKey(r.name())) lines.add("§6Fee  " + forgeFees.get(r.name()) + " §7(purse unchecked)");
            Work work = work(r.name(), 1, have, new HashSet<>());
            if (work.total() > forge.durationMs()) lines.add("§eFull build: " + time(work.wall()) + " on " + FORGE_SLOTS + " slots");
            List<String> missing = pooledMissingLines(fullCost(r, have), have, 4);
            if (!missing.isEmpty()) {
                lines.add("§cMissing pooled:");
                lines.addAll(missing);
            }
            if (!forge.requirement().isBlank()) lines.add("§7" + forge.requirement());
            lines.add("");
        }
        if (book != null && book.parent(r.name()) != null)
            lines.add("§7Upgrades from " + ingredientName(book.parent(r.name())));
        for (Ingredient i : r.needs()) {
            int got = have.getOrDefault(i.name(), 0);
            lines.add((got >= i.count() ? "§a" : "§c")
                    + ingredientCount(i.name(), got, i.count()) + " §7" + i.name());
        }
        lines.add("§8R / click: recipe   U / right-click: uses");
        for (String l : lines) item.add(Component.literal(l));
        tipLines = item;
        tipStyle = icon == null ? null : icon.get(DataComponents.TOOLTIP_STYLE);
        pendingTip = item;
        pendingStyle = tipStyle;
        tipX = mx;
        tipY = my;
    }

    /**
     * Lines for the server's own Forge tooltip: how long the whole build takes and what
     * it comes down to in materials, against what you hold.
     *
     * No heading and no "Craft: ... (56m)" - the lore above already says the duration,
     * and a second box over the top of the lore hid it. The time counts only crafts still
     * to do: the old sum walked every sub-craft of the tree as if none were in the bag and
     * one at a time, which put a 7-day figure on an engine whose parts were mostly
     * already refined.
     */
    public static List<String> forgeBreakdown(String item, int maxRows) {
        if (item.isBlank()) return List.of();
        Recipe r = RECIPES.get(item);
        if (r == null) return List.of();
        Map<String, Integer> have = holdings();
        long forgeRevision = ForgeRecipes.revision();
        if (breakdownRecipe == r && breakdownHave == have && breakdownRevision == recipeRevision
                && breakdownForgeRevision == forgeRevision && breakdownMaxRows == maxRows) return breakdownLines;
        List<String> lines = new ArrayList<>();
        // The one you are holding is built; the materials below would be for a second one.
        if (have.getOrDefault(r.name(), 0) > 0) return List.of("§aOwned");
        ForgeRecipes.Info forge = ForgeRecipes.info(r.name());
        long own = forge == null ? 0 : forge.durationMs();
        Work work = work(r.name(), 1, have, new HashSet<>());
        if (work.total() > own) lines.add("§7Full build: §e" + time(work.wall()) + " §8on " + FORGE_SLOTS + " slots");
        List<Ingredient> cost = fullCost(r, have);
        int rows = 0;
        for (Ingredient i : cost) {
            if (rows++ >= maxRows) {
                lines.add("§8...");
                break;
            }
            lines.add(materialBreakdownLine(i, have));
        }
        breakdownRecipe = r;
        breakdownHave = have;
        breakdownRevision = recipeRevision;
        breakdownForgeRevision = forgeRevision;
        breakdownMaxRows = maxRows;
        return breakdownLines = List.copyOf(lines);
    }

    private static Recipe breakdownRecipe;
    private static Map<String, Integer> breakdownHave;
    private static long breakdownRevision = -1, breakdownForgeRevision = -1;
    private static int breakdownMaxRows;
    private static List<String> breakdownLines = List.of();

    /** Forge slots that can run at once; what the build time is spread over. */
    private static final int FORGE_SLOTS = 7;

    /** Forge time for a subtree: the serial sum, and the wall time with the slots in use. */
    private record Work(long total, long wall) {
    }

    /**
     * Time to forge {@code count} of an item, counting only what is not already held.
     *
     * Whole items of the exact tier come off the count - a Refined Obsidian in the bag is
     * one fewer craft - but raw pooled below it does not: it still has to go through the
     * Forge. Sub-crafts run alongside each other, so a level of the tree takes the longer
     * of its longest chain and its total spread over the slots, and the item itself waits
     * for all of it.
     */
    private static Work work(String item, int count, Map<String, Integer> have, Set<String> path) {
        Recipe r = path.isEmpty() ? RECIPES.get(item) : making(item);
        if (r == null || count <= 0 || !path.add(item)) return new Work(0, 0);
        ForgeRecipes.Info info = ForgeRecipes.info(item);
        long dur = info == null ? 0 : info.durationMs();
        int crafts = (count + r.count() - 1) / r.count();
        long subTotal = 0, subWall = 0;
        for (Ingredient i : r.needs()) {
            int missing = i.count() * crafts - have.getOrDefault(i.name(), 0);
            Work w = work(i.name(), missing, have, path);
            subTotal += w.total();
            subWall = Math.max(subWall, w.wall());
        }
        path.remove(item);
        long ownWall = dur * ((crafts + FORGE_SLOTS - 1) / FORGE_SLOTS);
        return new Work(dur * crafts + subTotal, ownWall + Math.max(subWall, subTotal / FORGE_SLOTS));
    }

    private static String materialBreakdownLine(Ingredient i, Map<String, Integer> have) {
        long unit = tierUnit(i.name());
        String family = materialFamily(i.name());
        if (unit <= 0 || family.isBlank()) {
            int got = have.getOrDefault(i.name(), 0);
            return (got >= i.count() ? "§a" : "§c")
                    + ingredientCount(i.name(), got, i.count()) + " §7" + ingredientName(i.name());
        }
        long needRaw = (long) i.count() * unit;
        long haveRaw = pooledRaw(family, have);
        long haveUnits = Math.min(i.count(), haveRaw / unit);
        return (haveRaw >= needRaw ? "§a" : "§c")
                + ingredientCount(i.name(), haveUnits, i.count()) + " §7" + ingredientName(i.name())
                + " §8pooled";
    }

    /** The item's own tooltip - name and lore, as the game would show it - for a cell. */
    private static void itemTip(ItemStack s, int mx, int my) {
        pendingTip = itemLines(s);
        pendingStyle = s.get(DataComponents.TOOLTIP_STYLE);
        tipX = mx;
        tipY = my;
    }

    /**
     * An item's tooltip lines as the game builds them, styles kept. These were turned into
     * plain strings, which throws away each part's font as well as its colour. Since the
     * 2026-11 wipe Dragsim draws its lore with a font of its own - rarity pills, separators,
     * XP bars, all characters from its pack's "dragsim:tooltip" font - so in the default font
     * every one of them came out as a missing-glyph box, a whole row of them per line, and
     * the panel's tooltip ran the width of the screen. Seen on the recipes added that night.
     */
    private static List<Component> itemLines(ItemStack s) {
        Minecraft mc = Minecraft.getInstance();
        return new ArrayList<>(s.getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level), mc.player,
                net.minecraft.world.item.TooltipFlag.NORMAL));
    }

    /**
     * Tooltips are drawn by us, last, over everything. The game's own tooltip hook
     * did nothing from here: by the time this panel draws, the screen's tooltip pass
     * has been and gone, so a tooltip handed to it was a tooltip for nobody. One
     * pending tooltip per frame, whoever asked last.
     */
    private static List<Component> pendingTip;
    private static net.minecraft.resources.Identifier pendingStyle;
    private static int tipX, tipY;

    /**
     * In the game's own tooltip, drawn now rather than queued (the screen's tooltip pass
     * has already run), the way EquipmentHud does it, and in the item's own tooltip style
     * if the server gave it one. It used to be our own box with the text in plain strings,
     * which is what lost Dragsim's tooltip font.
     */
    private static void drawTip(GuiGraphicsExtractor g, Font font) {
        if (pendingTip == null || pendingTip.isEmpty()) return;
        List<net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent> lines = new ArrayList<>(pendingTip.size());
        for (Component c : pendingTip)
            lines.add(net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent.create(c.getVisualOrderText()));
        g.nextStratum();
        g.tooltip(font, lines, tipX, tipY,
                net.minecraft.client.gui.screens.inventory.tooltip.DefaultTooltipPositioner.INSTANCE, pendingStyle);
        pendingTip = null;
        pendingStyle = null;
    }

    /**
     * The left box. A recipe: its grid as the server draws it, counts on the stacks,
     * the needs beside it with your count over the recipe's, then everything the
     * result itself goes into. An item's uses: a grid of the recipes that take it.
     */
    private static void drawViewer(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, Font font, Map<String, Integer> have, int mx, int my) {
        Viewer v = viewer(s);
        Draw.glass(g, v.x, v.y, v.w, v.h, Theme.RADIUS);
        int x = v.x + PAD, y = v.y + 5;
        if (!trail.isEmpty()) chip(g, font, "◀ back", x, y, 0, mx, my);
        chip(g, font, "✕", v.x + v.w - PAD - 14, y, 14, mx, my);
        if (openRecipe != null) {
            String label = craftLabel(s);
            chip(g, font, label, v.x + v.w - PAD - 14 - 4 - font.width(label) - 10, y, 0, mx, my);
        }

        if (openRecipe != null) {
            Recipe r = RECIPES.get(openRecipe);
            if (r == null) return;
            int ny = y + 20;
            ItemStack icon = recipeIcon(r.name());
            if (icon != null) g.fakeItem(icon, x, ny - 4);
            String family = petFamily(r.name());
            List<String> pages = petPages.get(family);
            String title = pages == null ? r.name() : TIERS.get(petTier(r.name())) + " " + family.substring(8);
            String amount = r.count() > 1 ? "x" + r.count() : "";
            Draw.text(g, font, fit(font, title, v.w - PAD * 2 - 22 - font.width(amount)), x + 20, ny,
                    pages == null ? Theme.text() : PET_COLOURS[petTier(r.name())]);
            if (!amount.isEmpty()) Draw.textRight(g, font, amount, v.x + v.w - PAD, ny, Theme.muted());
            ForgeRecipes.Info forge = ForgeRecipes.info(r.name());
            int forgeLine = forgeHeight(r);
            if (forge != null) {
                String line = (forgeOnly.containsKey(r.name()) ? "Forge inputs" : "Forge");
                if (!forge.duration().isBlank()) line += " · " + forge.duration();
                Draw.text(g, font, fit(font, line, v.w - PAD * 2 - 22), x + 20, ny + 10, Theme.muted());
                if (forgeFees.containsKey(r.name())) {
                    String fee = forgeFees.get(r.name());
                    Draw.text(g, font, fit(font, fee, v.w - PAD * 2 - 22), x + 20, ny + 20, 0xFFFFCC66);
                }
            }
            // What the numbers count, said in words, and a click away from the other;
            // beside it, whether the list is the recipe's own cells or everything under them.
            // Two rows, not one: side by side they ran off the box, and a chip that
            // hangs outside it lights up but takes no click.
            chip(g, font, scopeLabel(v), x, ny + 12 + forgeLine, 0, mx, my);
            chip(g, font, fullCost ? "Cost: full" : "Cost: recipe", x, ny + 12 + forgeLine + SCOPE_H, 0, mx, my);

            int gx = x, gy = ny + 14 + forgeLine + 2 * SCOPE_H;
            int lx = gx + 3 * CELL + 6, ly = gy + 2;
            List<Ingredient> list = fullCost ? fullCost(r, have) : r.needs();
            list = costPage(g, font, v, r, list, gy, mx, my);
            // The list's height is needed before it is drawn, for the pane under it.
            int listH = 0;
            for (Ingredient in : list) {
                listH += ingredientRowH(font, v, lx,
                        ingredientCount(in.name(), have.getOrDefault(in.name(), 0), in.count()), ingredientName(in.name()));
            }
            int uy = Math.max(ly + listH, gy + 3 * CELL) + 6;
            Draw.glassInner(g, gx - 3, gy - 3, v.w - PAD * 2 + 6, uy - gy, 5);
            Draw.glassInner(g, x - 3, uy - 3, v.w - PAD * 2 + 6, v.y + v.h - 1 - uy, 5);
            for (int i = 0; i < 9; i++) {
                int cx = gx + (i % 3) * CELL, cy = gy + (i / 3) * CELL;
                Ingredient in = r.grid()[i];
                boolean hover = in != null && mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL;
                slab(g, cx + 1, cy + 1, CELL - 2, CELL - 2, 0, 0, hover);
                if (in == null) continue;
                ItemStack st = recipeIcon(in.name());
                if (st != null) {
                    g.fakeItem(st, cx + 2, cy + 2);
                    if (in.count() > 1) g.itemDecorations(font, st.copyWithCount(in.count()), cx + 2, cy + 2);
                } else {
                    Draw.text(g, font, String.valueOf(in.count()), cx + 6, cy + 6, Theme.text());
                }
                if (making(in.name()) != null) Draw.rect(g, cx + 2, cy + CELL - 3, CELL - 4, 1, Theme.accent());
                if (hover) {
                    if (st != null && ICONS.containsKey(in.name()) && !petPages.containsKey(petFamily(in.name()))) itemTip(st, mx, my);
                    else petTip(in.name(), mx, my);
                }
            }
            if (list.isEmpty()) Draw.text(g, font, "nothing needed", lx, ly, Theme.pos());
            for (Ingredient in : list) {
                int got = have.getOrDefault(in.name(), 0);
                String n = ingredientCount(in.name(), got, in.count());
                String displayName = ingredientName(in.name());
                int rowH = ingredientRowH(font, v, lx, n, displayName);
                Draw.text(g, font, n, lx, ly, got >= in.count() ? Theme.pos() : Theme.neg());
                if (rowH > 10) {
                    Draw.text(g, font, fit(font, displayName, v.x + v.w - PAD - lx), lx, ly + 10, Theme.text());
                } else {
                    Draw.text(g, font, fit(font, displayName, v.x + v.w - PAD - lx - font.width(n) - 4), lx + font.width(n) + 4, ly, Theme.text());
                }
                if (mx >= lx && mx < v.x + v.w - PAD && my >= ly - 1 && my < ly + rowH - 1) {
                    ItemStack st = ICONS.get(in.name());
                    if (petPages.containsKey(petFamily(in.name()))) petTip(in.name(), mx, my);
                    else if (st != null) itemTip(st, mx, my);
                    else {
                        pendingTip = List.of(Component.literal(in.name()));
                        pendingStyle = null;
                        tipX = mx;
                        tipY = my;
                    }
                }
                ly += rowH;
            }
            usesGrid(g, font, v, r.name(), have, x, uy, mx, my, "Used in");
        } else {
            Draw.glassInner(g, x - 3, y + 31, v.w - PAD * 2 + 6, v.y + v.h - 5 - (y + 31), 5);
            ItemStack icon = recipeIcon(openUses);
            if (icon != null) g.fakeItem(icon, x, y + 16);
            Draw.text(g, font, fit(font, openUses, v.w - PAD * 2 - 22), x + 20, y + 20, Theme.text());
            usesGrid(g, font, v, openUses, have, x, y + 34, mx, my, "Used in");
        }
    }

    private static int forgeHeight(Recipe r) {
        return forgeFees.containsKey(r.name()) ? 20 : ForgeRecipes.isForge(r.name()) ? 10 : 0;
    }

    private static String scopeLabel(Viewer v) {
        if (v.w < 136) return ALL.equals(scope) ? "Inv + storage" : "Inventory";
        if (v.w < 180) return scope;
        return "Counting: " + scope.toLowerCase(Locale.ROOT);
    }

    private static void petTip(String key, int mx, int my) {
        pendingTip = List.of(Component.literal(ingredientName(key)));
        pendingStyle = null;
        tipX = mx;
        tipY = my;
    }

    private static final int[] PET_COLOURS = {0xFFFFFFFF, 0xFF55FF55, 0xFF7799FF, 0xFFC681FF, 0xFFFFAA00, 0xFFFF55FF, 0xFF55FFFF};

    private static Recipe pagedRecipe;
    private static int costIndex;
    private static boolean pagedFull;

    // A full multi-tier cost can exceed the viewer. Reserve space for the
    // longest rows so counts changing in storage never move the page boundary.
    private static List<Ingredient> costPage(GuiGraphicsExtractor g, Font font, Viewer v, Recipe r,
                                             List<Ingredient> list, int gy, double mx, double my) {
        if (pagedRecipe != r || pagedFull != fullCost) {
            pagedRecipe = r;
            pagedFull = fullCost;
            costIndex = 0;
        }
        if (list.size() * 20 <= v.y + v.h - gy - 24) return list;
        int perPage = Math.max(1, (v.y + v.h - gy - 24) / 20);
        if (list.size() <= perPage) return list;
        int pages = Math.ceilDiv(list.size(), perPage);
        costIndex = Math.min(costIndex, pages - 1);
        String label = (costIndex + 1) + "/" + pages + " ▶";
        int w = font.width(label) + 10, x = v.x + v.w - PAD - w, y = gy - SCOPE_H - 2;
        if (g != null) chip(g, font, label, x, y, w, (int) mx, (int) my);
        else if (mx >= x && mx < x + w && my >= y && my < y + 14) {
            costIndex = (costIndex + 1) % pages;
            return null;
        }
        return list.subList(costIndex * perPage, Math.min(list.size(), (costIndex + 1) * perPage));
    }

    /**
     * The one button that crafts. Away from a crafting table it sends /craft, which
     * opens one; at a crafting table it fills the grid from your inventory, one cell
     * at a time through the same clicks you would make - pick the stack up, put the
     * cell's count down, put the rest back - so the result appears as it would by hand.
     */
    private static String craftLabel(AbstractContainerScreen<?> s) {
        if (openRecipe != null && ForgeRecipes.isForge(openRecipe)) return "Forge craft";
        return s instanceof CraftingScreen ? "Fill grid" : "/craft";
    }

    private static void craft(AbstractContainerScreen<?> s, Recipe r) {
        if (ForgeRecipes.isForge(r.name())) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.getConnection() != null) mc.getConnection().sendCommand("forge");
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        if (!(s instanceof CraftingScreen)) {
            mc.getConnection().sendCommand("craft");
            return;
        }
        List<Slot> slots = s.getMenu().slots;
        int id = s.getMenu().containerId;
        Container inv = mc.player.getInventory();
        int missing = 0;
        for (int cell = 0; cell < 9; cell++) {
            Ingredient in = r.grid()[cell];
            if (in == null) continue;
            int gridSlot = 1 + cell;                     // vanilla: 0 is the result, 1-9 the grid
            if (!slots.get(gridSlot).getItem().isEmpty()) continue;   // already placed
            int from = -1;
            for (int i = 0; i < slots.size(); i++) {
                Slot sl = slots.get(i);
                if (sl.container != inv) continue;
                ItemStack st = sl.getItem();
                if (!st.isEmpty() && stackKey(st).equals(in.name()) && st.getCount() >= in.count()) {
                    from = i;
                    break;
                }
            }
            if (from < 0) {
                missing++;
                continue;
            }
            int have = slots.get(from).getItem().getCount();
            mc.gameMode.handleContainerInput(id, from, 0, ContainerInput.PICKUP, mc.player);
            if (have == in.count()) {
                mc.gameMode.handleContainerInput(id, gridSlot, 0, ContainerInput.PICKUP, mc.player);
            } else {
                for (int n = 0; n < in.count(); n++) {
                    mc.gameMode.handleContainerInput(id, gridSlot, 1, ContainerInput.PICKUP, mc.player);
                }
                mc.gameMode.handleContainerInput(id, from, 0, ContainerInput.PICKUP, mc.player);
            }
        }
        if (missing > 0) Toast.warn("Recipes", missing + " ingredient" + (missing == 1 ? "" : "s") + " not in your inventory");
    }

    private static final Map<String, List<Recipe>> usesCache = new HashMap<>();

    private static List<Recipe> usesOf(String item) {
        List<Recipe> cached = usesCache.get(item);
        if (cached != null) return cached;
        List<Recipe> out = new ArrayList<>();
        Set<String> families = new HashSet<>();
        for (Recipe r : RECIPES.values()) {
            if (r.uses(item) && families.add(petFamily(r.name()))) out.add(r);
        }
        if (usesCache.size() >= 512) usesCache.clear();
        List<Recipe> result = List.copyOf(out);
        usesCache.put(item, result);
        return result;
    }

    private static int usesCols(Viewer v) {
        return Math.max(3, (v.w - PAD * 2) / CELL);
    }

    private static void usesGrid(GuiGraphicsExtractor g, Font font, Viewer v, String item, Map<String, Integer> have,
                                 int x, int y, int mx, int my, String label) {
        List<Recipe> uses = usesOf(item);
        Draw.text(g, font, label + (uses.isEmpty() ? ": nothing known" : ""), x, y, Theme.muted());
        int cols = usesCols(v), gy = y + 11, i = 0;
        for (Recipe r : uses) {
            int cx = x + (i % cols) * CELL, cy = gy + (i / cols) * CELL;
            if (cy + CELL > v.y + v.h) break;
            boolean hover = mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL;
            slab(g, cx + 1, cy + 1, CELL - 2, CELL - 2, 0, 0, hover);
            ItemStack st = recipeIcon(r.name());
            if (st != null) g.fakeItem(st, cx + 2, cy + 2);
            if (hover) tooltip(g, font, r, have, mx, my);
            i++;
        }
    }

    /**
     * Cut from the middle, not the end: "Personal Compactor 6000" truncated the usual
     * way is three Personal Compactors, all identical and all wrong - the level is the
     * only part that tells them apart, and it lives at the end.
     */
    private static String middle(Font font, String s, int w) {
        if (font.width(s) <= w) return s;
        int tail = s.length();
        while (tail > 1 && font.width(s.substring(tail - 1)) < w * 0.4) tail--;
        String end = s.substring(tail);
        int head = 0;
        while (head < s.length() && font.width(s.substring(0, head + 1) + "…" + end) <= w) head++;
        return s.substring(0, Math.max(1, head)) + "…" + end;
    }

    /** Kept: the recent rows and the viewer asked for the same few names every frame, and
     *  a long one measured itself again for every character it lost. */
    private static final Map<String, String> FIT = new HashMap<>();

    private static String fit(Font font, String s, int w) {
        String key = w + "\0" + s;
        String done = FIT.get(key);
        if (done != null) return done;
        String out = s;
        if (font.width(out) > w) {
            while (out.length() > 1 && font.width(out + "…") > w) out = out.substring(0, out.length() - 1);
            out += "…";
        }
        if (FIT.size() >= 2048) FIT.clear();
        FIT.put(key, out);
        return out;
    }

    private static int ingredientRowH(Font font, Viewer v, int lx, String count, String name) {
        int avail = v.x + v.w - PAD - lx;
        return font.width(count + " " + name) <= avail ? 10 : 20;
    }

    private static String ingredientCount(String item, long got, long need) {
        if (exactTierItem(item)) return got + "/" + need;
        String a = MiningSession.formatItemCount(item, got);
        String b = MiningSession.formatItemCount(item, need);
        String au = unit(a), bu = unit(b);
        if (!au.isEmpty() && au.equals(bu)) {
            return stripUnit(a, au) + "/" + stripUnit(b, bu) + " " + au;
        }
        return a + "/" + b;
    }

    private static List<String> pooledMissingLines(List<Ingredient> needs, Map<String, Integer> have, int max) {
        List<String> out = new ArrayList<>();
        for (Ingredient i : needs) {
            long unit = tierUnit(i.name());
            String family = materialFamily(i.name());
            if (unit <= 0 || family.isBlank()) {
                int got = have.getOrDefault(i.name(), 0);
                if (got < i.count()) out.add("§c" + (i.count() - got) + "x §7" + ingredientName(i.name()));
            } else {
                long needRaw = (long) i.count() * unit;
                long haveRaw = pooledRaw(family, have);
                if (haveRaw < needRaw) {
                    long missing = (long) Math.ceil((needRaw - haveRaw) / (double) unit);
                    out.add("§c" + missing + "x §7" + ingredientName(i.name()));
                }
            }
            if (out.size() >= max) {
                out.add("§8...");
                break;
            }
        }
        return out;
    }

    private static long pooledRaw(String family, Map<String, Integer> have) {
        long raw = 0;
        for (Map.Entry<String, Integer> e : have.entrySet()) {
            if (materialFamily(e.getKey()).equals(family)) raw += (long) e.getValue() * Math.max(1, tierUnit(e.getKey()));
        }
        return raw;
    }

    /**
     * Only the material itself and its Enchanted/Refined forms pool. Matching any name
     * with "obsidian" in it made an Obsidian Drill OD-355 count as 1/160 of an Enchanted
     * Obsidian - "0/0.01 Ench Obsidian Drill OD-355" on a recipe.
     */
    private static String materialFamily(String item) {
        String lower = item.toLowerCase(Locale.ROOT).replace("enchanted ", "").replace("refined ", "").trim();
        switch (lower) {
            case "crying obsidian": return "crying obsidian";
            case "obsidian": return "obsidian";
            case "end stone": return "end stone";
            case "rough amethyst", "flawed amethyst", "fine amethyst", "flawless amethyst", "perfect amethyst", "amethyst": return "amethyst";
            default: return "";
        }
    }

    private static long tierUnit(String item) {
        String lower = item.toLowerCase(Locale.ROOT);
        if (lower.contains("perfect ")) return 80L * 80L * 80L * 5L;
        if (lower.contains("flawless ")) return 80L * 80L * 80L;
        if (lower.contains("fine ")) return 80L * 80L;
        if (lower.contains("flawed ")) return 80L;
        if (lower.contains("refined ")) return 160L * 16L;
        if (lower.contains("enchanted ")) return 160L;
        return materialFamily(item).isBlank() ? 0 : 1;
    }

    private static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        long d = s / 86_400; s %= 86_400;
        long h = s / 3_600; s %= 3_600;
        long m = s / 60; s %= 60;
        if (d > 0) return d + "d " + h + "h";
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    private static boolean exactTierItem(String item) {
        String lower = item.toLowerCase(Locale.ROOT);
        return lower.contains("refined ") || lower.contains("enchanted ")
                || lower.contains("rough ") || lower.contains("flawed ")
                || lower.contains("fine ") || lower.contains("flawless ")
                || lower.contains("perfect ");
    }

    // Keep every tier. The inventory browser intentionally de-duplicates pet families,
    // but an upgrade checklist needs each tier and its own previous-pet requirement.
    static List<Recipe> withIngredient(String key) {
        List<Recipe> result = new ArrayList<>();
        for (Recipe r : RECIPES.values()) if (r.uses(key)) result.add(r);
        if (RECIPES.containsKey(key) && !result.contains(RECIPES.get(key))) result.add(RECIPES.get(key));
        return List.copyOf(result);
    }

    public static String ownedKey(com.endsight.profile.ProfileData.Item item) {
        String name = item.name();
        if (!name.startsWith("[Lvl ")) return name;
        String family = petFamily(name);
        // A missing or unrecognised rarity cannot satisfy a common pet requirement.
        var data = com.endsight.profile.ProfileData.object(item.raw(), "item_data");
        if (!data.has("rarity")) return null;
        for (int i=0;i<TIERS.size();i++)
            if (TIERS.get(i).equalsIgnoreCase(item.rarity())) return petKey(family,i);
        return null;
    }

    static String ingredientName(String name) {
        if (name.startsWith("[Lvl 1] ") && petPages.containsKey(petFamily(name)))
            return TIERS.get(petTier(name)) + " " + petFamily(name).substring(8);
        return name.replace("Refined ", "Ref. ")
                .replace("Enchanted ", "Ench. ")
                .replace("Crying Obsidian", "Crying Obs.");
    }

    private static String unit(String s) {
        int i = s.lastIndexOf(' ');
        if (i < 0 || i == s.length() - 1) return "";
        String u = s.substring(i + 1);
        for (int c = 0; c < u.length(); c++) if (!Character.isLetter(u.charAt(c))) return "";
        return u;
    }

    private static String stripUnit(String s, String unit) {
        return s.endsWith(" " + unit) ? s.substring(0, s.length() - unit.length() - 1) : s;
    }

    // ── input ─────────────────────────────────────────────────────────────────

    private static boolean click(AbstractContainerScreen<?> s, double mx, double my, int button) {
        if (com.endsight.dungeon.TerminalSolver.compactActive(s)) return false;
        if (StorageOverview.active(s) || StorageOverview.backButton(s, mx, my)) return false;
        if (!enabled || RECIPES.isEmpty()) return false;
        if (clickClose(s, mx, my, button)) return true;
        if (!panel) return false;
        int[] tb = tab(s);
        if (mx >= tb[0] && mx < tb[0] + tb[2] && my >= tb[1] && my < tb[1] + tb[3]) {
            shown = !shown;
            if (box != null) box.setFocused(false);
            return true;
        }
        // The recipe box takes its clicks whether the grid is out or not, because it draws
        // either way - a recipe opened from the accessory list is read with the grid tucked.
        // This used to return on a tucked grid before it looked at the box, so its X, back
        // and every ingredient did nothing, and the click fell through to the inventory
        // behind: with an item on the cursor, that threw the item out of the window. A
        // gametest that tucks the grid and clicks the X with the real mouse found it.
        Viewer v = viewer(s);
        boolean inViewer = (openRecipe != null || openUses != null)
                && mx >= v.x && mx < v.x + v.w && my >= v.y && my < v.y + v.h;
        Frame f = frame(s);
        boolean inGrid = shown && mx >= f.x && mx < f.x + f.w && my >= f.y && my < f.y + f.h;
        if (!inGrid && !inViewer) {
            if (box != null) box.setFocused(false);
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        if (inViewer) return clickViewer(s, v, font, mx, my, button);

        // Header arrows.
        int hy = f.y + 5;
        if (my >= hy && my < hy + 14) {
            if (mx >= f.gridX() && mx < f.gridX() + 14) page--;
            else if (mx >= f.gridX() + f.gridW() - 14 && mx < f.gridX() + f.gridW()) page++;
            return true;
        }
        // Search box: NOT consumed. The screen's own click is what focuses a widget
        // in its eyes, and only a widget it sees as focused gets the typed characters
        // - focusing the box from here made the caret blink and nothing else.
        int by = f.y + f.h - FOOT + 13;
        if (my >= by && my < by + 17 && mx >= f.gridX() && mx < f.gridX() + f.gridW()) {
            if (box != null) box.setFocused(true);
            return true;
        }
        if (box != null) box.setFocused(false);
        // Most recent recipe shortcuts.
        if (f.recentW() > 0 && mx >= f.recentX() && mx < f.recentX() + f.recentW()
                && my >= f.gridY() && my < f.gridY() + f.gridH()) {
            int i = my < f.gridY() + 13 ? -1 : (int) ((my - f.gridY() - 13) / recentRowH(f));
            List<String> recent = recentRows();
            int max = recentCount(f);
            if (i >= 0 && i < max) {
                String name = recent.get(i);
                if (mx >= f.recentX() + f.recentW() - 12) {    // the row's X
                    RECENT.remove(name);
                    saveRecent();
                    return true;
                }
                focusRecipeInGrid(name, f);
                openRecipe(name);
            }
            return true;
        }
        // Categories.
        if (mx >= f.catX() && mx < f.catX() + 18) {
            int i = (int) ((my - f.gridY()) / catStep(f));
            List<String> cats = categories();
            if (my >= f.gridY() && i >= 0 && i < cats.size()) {
                cat = cats.get(i);
                expanded = null;
                page = 0;
            }
            return true;
        }
        RecipeGrid.Cell hit = hitCell(f, mx, my);
        if (hit != null) {
            if (button == 1) openUses(displayed(hit));
            else if (!hit.tier() && book.tiers(hit.key()).size() > 1) toggleFamily(hit.key(), f);
            else openRecipe(displayed(hit));
            return true;
        }
        return false;
    }

    private static boolean clickViewer(AbstractContainerScreen<?> s, Viewer v, Font font, double mx, double my, int button) {
        int x = v.x + PAD, y = v.y + 5;
        if (my >= y && my < y + 14) {
            if (mx >= v.x + v.w - PAD - 14) {
                close();
                return true;
            }
            if (!trail.isEmpty() && mx < x + font.width("◀ back") + 10) {
                back();
                return true;
            }
            if (openRecipe != null) {
                String label = craftLabel(s);
                int cx = v.x + v.w - PAD - 14 - 4 - font.width(label) - 10;
                if (mx >= cx && mx < cx + font.width(label) + 10) {
                    Recipe r = RECIPES.get(openRecipe);
                    if (r != null) craft(s, r);
                    return true;
                }
            }
        }
        if (openRecipe != null) {
            Recipe r = RECIPES.get(openRecipe);
            if (r == null) {
                close();
                return true;
            }
            int forgeLine = forgeHeight(r);
            int cy0 = y + 20 + 12 + forgeLine;
            int cw = font.width(scopeLabel(v)) + 10;
            if (my >= cy0 && my < cy0 + 14 && mx < x + cw) {
                scope = ALL.equals(scope) ? INV : ALL;
                return true;
            }
            int cy1 = cy0 + SCOPE_H;
            int fw = font.width(fullCost ? "Cost: full" : "Cost: recipe") + 10;
            if (my >= cy1 && my < cy1 + 14 && mx < x + fw) {
                fullCost = !fullCost;
                return true;
            }
            int gx = x, gy = y + 20 + 14 + forgeLine + 2 * SCOPE_H;
            for (int i = 0; i < 9; i++) {
                int cx = gx + (i % 3) * CELL, cy = gy + (i / 3) * CELL;
                Ingredient in = r.grid()[i];
                if (in != null && mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL) {
                    if (button == 1) openUses(in.name());
                    else if (making(in.name()) != null) openRecipe(in.name());
                    return true;
                }
            }
            Map<String, Integer> have = holdings();
            List<Ingredient> list = fullCost ? fullCost(r, have) : r.needs();
            list = costPage(null, font, v, r, list, gy, mx, my);
            if (list == null) return true;
            int ly = gy + 2;
            for (Ingredient in : list) {
                int got = have.getOrDefault(in.name(), 0);
                ly += ingredientRowH(font, v, x + 3 * CELL + 6,
                        ingredientCount(in.name(), got, in.count()), ingredientName(in.name()));
            }
            int uy = Math.max(ly, gy + 3 * CELL) + 6 + 11;
            clickUses(v, r.name(), x, uy, mx, my);
        } else {
            clickUses(v, openUses, x, y + 34 + 11, mx, my);
        }
        return true;
    }

    private static void clickUses(Viewer v, String item, int x, int gy, double mx, double my) {
        int cols = usesCols(v), i = 0;
        for (Recipe r : usesOf(item)) {
            int cx = x + (i % cols) * CELL, cy = gy + (i / cols) * CELL;
            if (mx >= cx && mx < cx + CELL && my >= cy && my < cy + CELL) {
                openRecipe(r.name());
                return;
            }
            i++;
        }
    }

    private static void openRecipe(String name) {
        String start = index().root(name);
        RECENT.removeIf(n -> start.equals(book.root(n)));
        touchRecent(name);
        if (name.equals(openRecipe)) return;
        if (openRecipe != null) trail.add("r:" + openRecipe);
        else if (openUses != null) trail.add("u:" + openUses);
        openRecipe = name;
        openUses = null;
    }

    private static void openUses(String name) {
        if (name.equals(openUses)) return;
        if (openRecipe != null) trail.add("r:" + openRecipe);
        else if (openUses != null) trail.add("u:" + openUses);
        openUses = name;
        openRecipe = null;
    }

    /** Back up the trail of what was opened, so a chain of craft-ups unwinds one step at a time. */
    private static void back() {
        openRecipe = null;
        openUses = null;
        if (trail.isEmpty()) return;
        String last = trail.remove(trail.size() - 1);
        if (last.startsWith("r:")) openRecipe = last.substring(2);
        else openUses = last.substring(2);
    }

    private static void close() {
        openRecipe = null;
        openUses = null;
        trail.clear();
    }

    private static boolean scroll(AbstractContainerScreen<?> s, double mx, double my, double dy) {
        if (com.endsight.dungeon.TerminalSolver.compactActive(s)) return false;
        if (StorageOverview.active(s)) return false;
        if (!enabled) return false;
        if (scrollClose(s, mx, my, dy)) return true;
        if (!panel || !shown) return false;
        Frame f = frame(s);
        if (mx < f.x || mx >= f.x + f.w || my < f.y || my >= f.y + f.h) return false;
        page -= (int) Math.signum(dy);
        return true;
    }
}
