package com.endsight.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/** A presentation of the captured recipes. Never rewrite the server's categories or the ingredient keys. */
final class RecipeIndex {
    static final List<String> CATEGORIES = List.of("Combat", "Slayer", "Dungeons", "Rift", "Mining",
            "Fishing", "Mayors", "Accessories", "Pets & Utility");
    private static final List<String> SECTIONS = List.of("Materials", "Gemstones", "Components", "Drill parts",
            "Tools", "Rods", "Drills", "Weapons", "Armor", "Dragon armor", "Accessories", "Pets", "Pet items",
            "Upgrades", "Sacks", "Utility");
    private static final List<String> ARMOR = List.of("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS");
    private static final Pattern GEM = Pattern.compile("^(?:Flawed|Fine|Flawless|Perfect) (.+)$");
    private static final Pattern ARMOR_PART = Pattern.compile("(?i)\\b(helmet|chestplate|leggings|boots|crown|plate|greaves|treads)\\b");
    private final Map<String, String> kinds = new HashMap<>();
    private final Map<String, String> parent = new HashMap<>();
    private final Map<String, String> root = new HashMap<>();
    private final Map<String, List<String>> families = new LinkedHashMap<>();
    private final Map<String, List<String>> shelves = new LinkedHashMap<>();
    private final Map<String, String> primary = new HashMap<>();
    private final Map<String, String> events = new HashMap<>();
    private final Map<String, Set<String>> sources = new HashMap<>();
    private final Map<String, Integer> materialDepth = new HashMap<>();
    private final Set<String> ingredients = new HashSet<>();
    private final Set<String> forks = new HashSet<>();

    RecipeIndex(Map<String, Recipes.Recipe> recipes, Map<String, ? extends Collection<String>> groups,
                Function<String, String> itemType) {
        groups.forEach((category, names) -> {
            for (String name : names) sources.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(category);
        });
        for (var recipe : recipes.values()) {
            kinds.put(recipe.name(), kind(recipe.name(), itemType.apply(recipe.name())));
            for (var in : recipe.needs()) ingredients.add(in.name());
        }

        // A component is not automatically a predecessor. A drill consumes a tank, motor and
        // ore, but only another drill is a tier. Pet upgrades must consume the very same pet.
        Map<String, List<String>> children = new HashMap<>();
        for (var recipe : recipes.values()) {
            String n = recipe.name(), kind = kinds.get(n);
            if (kind.isEmpty()) continue;
            String best = null;
            for (var ingredient : recipe.needs()) {
                String prev = ingredient.name();
                if (prev.equals(n) || prev.equals("Golden Fleece") || !kind.equals(kinds.get(prev))) continue;
                // Some upgrades need both an early part and a later one (fuel tanks, hearts).
                // Prefer the one that already consumes the other, then the same named weapon.
                if (best == null || recipes.get(prev).uses(best)
                        || (!recipes.get(best).uses(prev) && sameName(n, prev) && !sameName(n, best))) best = prev;
            }
            if (best == null) continue;
            String p = best;
            while (p != null && !p.equals(n)) p = parent.get(p);
            if (p != null) continue; // a bad scan must never hide the whole family in a cycle
            parent.put(n, best);
            children.computeIfAbsent(best, k -> new ArrayList<>()).add(n);
        }
        CATEGORIES.forEach(c -> shelves.put(c, new ArrayList<>()));
        for (String start : recipes.keySet()) {
            if (parent.containsKey(start)) continue;
            List<String> path = new ArrayList<>();
            visit(start, start, children, path);
            families.put(start, List.copyOf(path));
            Set<String> where = new LinkedHashSet<>();
            for (String key : path) {
                for (String category : categories(key)) {
                    if (category.equals("Mayors")) events.putIfAbsent(start, in(key, "Mythic Hunt") ? "Mythic Hunt" : "Starfall");
                    where.add(category);
                }
            }
            if (where.isEmpty()) where.add("Pets & Utility");
            primary.put(start, where.iterator().next());
            for (String category : where) shelves.get(category).add(start);
        }

        for (String start : families.keySet()) {
            if (section(start).equals("Components") || section(start).equals("Materials"))
                depth(start, recipes, new HashSet<>());
        }
        Comparator<String> order = Comparator.comparingInt((String n) -> SECTIONS.indexOf(section(n)))
                .thenComparingInt(n -> materialDepth.getOrDefault(n, 0)).thenComparingInt(this::priority).thenComparing(this::sortName, String.CASE_INSENSITIVE_ORDER)
                .thenComparingInt(n -> ARMOR.indexOf(kinds.get(n)));
        shelves.forEach((c, list) -> list.sort(c.equals("Mayors")
                ? Comparator.comparing((String n) -> events.get(n)).thenComparing(order)
                : c.equals("Accessories") ? Comparator.comparing((String n) -> families.get(n).size() == 1)
                .thenComparing(order) : order));
        List<String> all = new ArrayList<>();
        for (String c : CATEGORIES)
            for (String n : shelves.get(c)) if (primary.get(n).equals(c)) all.add(n);
        shelves.put(null, all);
    }

    // Independent recipes still have a useful order: Void Plate is used to make
    // Obsidian Plate, for example. Keep those separate icons and put the input first.
    private int depth(String n, Map<String, Recipes.Recipe> recipes, Set<String> visiting) {
        if (materialDepth.containsKey(n)) return materialDepth.get(n);
        if (!visiting.add(n)) return 0;
        int level = 0;
        for (var in : recipes.get(n).needs()) {
            String key = root.get(in.name());
            if (key != null && !key.equals(n) && section(key).equals(section(n)))
                level = Math.max(level, 1 + depth(key, recipes, visiting));
        }
        visiting.remove(n);
        materialDepth.put(n, level);
        return level;
    }

    private static boolean sameName(String a, String b) {
        return a.endsWith(b.substring(b.lastIndexOf(' ') + 1));
    }

    private void visit(String start, String key, Map<String, List<String>> children, List<String> path) {
        root.put(key, start);
        path.add(key);
        List<String> next = children.getOrDefault(key, List.of());
        if (next.size() > 1) forks.add(start);
        for (String child : next) visit(start, child, children, path);
    }

    private boolean in(String n, String cat) {
        return sources.getOrDefault(Recipes.petFamily(n), Set.of()).contains(cat);
    }

    private String kind(String n, String type) {
        if (n.startsWith("[Lvl ")) return "PET:" + Recipes.petFamily(n);
        if (in(n, "Accessories") || n.equals("Golden Fleece") || n.equals("Delver's Talisman")
                || n.equals("Wormhole Charm")) return "ACCESSORY";
        var gem = GEM.matcher(n);
        if (gem.matches()) return "GEM:" + gem.group(1);
        if (n.startsWith("Enchanted ") || n.startsWith("Refined ") && !n.endsWith("Pickaxe"))
            return "ORE:" + n.substring(n.indexOf(' ') + 1).replace(" Block", "").replace(" Ingot", "").replace(" Ball", "");
        if (n.endsWith(" Fuel Tank") || n.equals("Fuel Tank") || n.equals("Eternal Reservoir")) return "TANK";
        if (n.endsWith(" Engine")) return "ENGINE";
        if (n.endsWith(" Omelette")) return "OMELETTE";
        if (n.endsWith(" Compass")) return "COMPASS";
        if (n.endsWith(" Sack")) return "SACK";
        if (n.startsWith("Wand of ")) return "WAND";
        if (n.endsWith(" Drill") || n.contains(" Drill ")) return "DRILL";
        if (n.endsWith(" Pickaxe")) return "PICKAXE";
        if (n.endsWith(" Rod") || n.endsWith(" Gaff") || n.equals("Gaffpole") || n.equals("Shulkerline Caster"))
            return "FISHING_ROD";
        for (String slot : ARMOR) {
            String part = slot.charAt(0) + slot.substring(1).toLowerCase(Locale.ROOT);
            if (n.endsWith(" " + part) || n.startsWith(part + " of ")) return slot;
        }
        return switch (type) {
            case "HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS", "SWORD", "LONGSWORD", "BOW", "WAND", "HOE",
                    "PICKAXE", "DRILL", "FISHING_ROD", "ACCESSORY" -> type;
            case "PET_ITEM", "REFORGE_STONE", "WEAPON_UPGRADE" -> type + ":" + n;
            default -> "";
        };
    }

    private Set<String> categories(String n) {
        Set<String> cats = new LinkedHashSet<>();
        String kind = kinds.get(n);
        if (kind.equals("ACCESSORY")) cats.add("Accessories");
        if (kind.startsWith("PET")) cats.add("Pets & Utility");
        if (in(n, "Starfall") || in(n, "Mythic Hunt")) cats.add("Mayors");
        if (in(n, "Wormhole") || in(n, "Mining") || ForgeRecipes.isForge(n)) cats.add("Mining");
        if (in(n, "Fishing")) cats.add("Fishing");
        if (in(n, "Dungeons")) cats.add("Dungeons");
        if (in(n, "Rift")) cats.add("Rift");
        if (in(n, "Slayer")) cats.add("Slayer");
        if (in(n, "Dragon & Draconic") || cats.isEmpty() && in(n, "Combat")) cats.add("Combat");
        if (cats.isEmpty()) cats.add("Pets & Utility");
        return cats;
    }

    String section(String n) {
        String k = kinds.get(n);
        if (ARMOR.contains(k)) return in(n, "Dragon & Draconic") ? "Dragon armor" : "Armor";
        if (k.startsWith("GEM:")) return "Gemstones";
        if (k.startsWith("ORE:")) return "Materials";
        if (k.startsWith("PET:")) return "Pets";
        if (k.startsWith("PET_ITEM:")) return "Pet items";
        if (k.startsWith("REFORGE_STONE:") || k.startsWith("WEAPON_UPGRADE:")) return "Upgrades";
        return switch (k) {
            case "SWORD", "LONGSWORD", "BOW", "WAND", "HOE" -> "Weapons";
            case "COMPASS", "PICKAXE" -> "Tools";
            case "DRILL" -> "Drills";
            case "FISHING_ROD" -> "Rods";
            case "ENGINE", "OMELETTE", "TANK" -> "Drill parts";
            case "ACCESSORY" -> "Accessories";
            case "SACK" -> "Sacks";
            default -> {
                var info = ForgeRecipes.info(n);
                if (info != null && info.category().equals("Reforge Stones")) yield "Upgrades";
                if (n.endsWith(" Stone") || n.equals("Tier Boost")) yield "Upgrades";
                if (n.equals("Drill Motor") || n.equals("Bejeweled Handle") || n.equals("Void Powder Coating")) yield "Drill parts";
                if (in(n, "Wormhole") || in(n, "Mining") || info != null) yield "Components";
                if (n.startsWith("Tide Sounder")) yield "Tools";
                yield ingredients.contains(n) ? "Materials" : "Utility";
            }
        };
    }

    private int priority(String n) {
        if (n.startsWith("Prospector's ") || n.startsWith("Enderite ") || n.equals("Gaffpole")) return -1;
        if (n.startsWith("Wormhole ") || n.contains(" of the Void")) return 1;
        if (n.endsWith("Mining Sack")) return n.startsWith("Starter") ? -2 : n.startsWith("Reinforced") ? -1 : 0;
        if (n.equals("Drill Motor") || n.equals("Bejeweled Handle")) return -2;
        if (kinds.get(n).equals("TANK")) return -1;
        if (kinds.get(n).equals("OMELETTE")) return 1;
        return 0;
    }

    private String sortName(String n) {
        return ARMOR.contains(kinds.get(n)) ? ARMOR_PART.matcher(n).replaceAll("").trim() : n;
    }

    String heading(String category, String start) {
        if (category == null) return primary.get(start);
        if ("Mayors".equals(category)) return events.get(start);
        if ("Accessories".equals(category)) return families.get(start).size() == 1 ? "Standalone" : "Upgrade paths";
        return section(start);
    }

    String tierLabel(String key) {
        if (key.startsWith("[Lvl ")) return "";
        if ("DRILL".equals(kinds.get(key))) {
            int model = key.lastIndexOf('-');
            return model < 0 ? key.substring(0, key.indexOf(' ')) : key.substring(model + 1);
        }
        // The parts that distinguish Wand of Healing from Wand of Mending, or a
        // Talisman from its Ring, are at the end of those names.
        if (key.startsWith("Enchanted ") && key.endsWith(" Block")) return "Block";
        if (key.startsWith("Scarf's ") || key.startsWith("Soulflow ") || key.equals("Reaper Scythe")
                || key.startsWith("Wand of ") || key.startsWith("Personal Compactor ")
                || key.endsWith(" Talisman") || key.endsWith(" Ring") || key.endsWith(" Artifact")
                || key.endsWith(" Relic") || key.endsWith(" Charm"))
            return key.substring(key.lastIndexOf(' ') + 1);
        return switch (key) {
            case "Necron's Blade (Unrefined)" -> "Base";
            case "Thuban, Fang of Draco" -> "Thuban";
            case "Revenant Falchion" -> "Rev";
            case "Fleshrend Dagger" -> "Flesh";
            case "Voidedge Katana" -> "Edge";
            case "Atomsplit Katana" -> "Atom";
            case "Riftrender Katana" -> "Rift";
            case "Voidfang Dagger" -> "Fang";
            case "Hyperion" -> "Hype";
            case "Valkyrie" -> "Valk";
            case "Astraea" -> "Ast";
            case "The Greediest of Them All" -> "Max";
            case "⚚ Terminator" -> "⚚ Term";
            case "⚚ Aphelion Terminator" -> "Aph";
            default -> key.contains(" ") ? key.substring(0, key.indexOf(' ')) : key;
        };
    }

    String face(String start, String category, String q) {
        for (String key : families.get(start)) {
            if (!q.isEmpty() ? matches(key, q) : category == null || categories(key).contains(category)) return key;
        }
        return start;
    }

    String root(String n) { return root.getOrDefault(n, n); }
    List<String> tiers(String start) { return families.get(start); }
    String parent(String key) { return parent.get(key); }
    boolean branched(String start) { return forks.contains(start); }
    String category(String key) { return primary.get(root(key)); }
    List<String> browse(String category, String q) {
        List<String> names = shelves.getOrDefault(category, List.of());
        if (q.isEmpty()) return names;
        List<String> matches = new ArrayList<>();
        for (String start : names) {
            for (String key : families.get(start)) {
                if (matches(key, q)) { matches.add(start); break; }
            }
        }
        return List.copyOf(matches);
    }

    static boolean matches(String key, String q) {
        return key.toLowerCase(Locale.ROOT).contains(q)
                || key.startsWith("[Lvl ") && Recipes.ingredientName(key).toLowerCase(Locale.ROOT).contains(q);
    }
}
