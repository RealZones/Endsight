package com.endsight.storage;

import java.util.List;
import java.util.Map;
import java.lang.reflect.Method;

public final class RecipesChecks {
    public static void main(String[] args) throws Exception {
        check(!Recipes.matchesRecipeName("Defender Talisman", "Ender Talisman"));
        check(Recipes.matchesRecipeName("Ender Talisman", "Ender Talisman"));
        check(Recipes.matchesRecipeName("Fierce Ender Talisman ✪✪✪✪", "Ender Talisman"));
        check(!Recipes.matchesRecipeName("Defender Talisman", "Defender Ring"));
        cacheInvalidation();
        bundle();
        petUpgrades();
        upgradeBrowser();
        sameName();
        System.out.println("Recipe name, render-cache and bundled list checks passed");
    }

    private static void cacheInvalidation() throws Exception {
        Method read = method(Recipes.class, "readRecipes", List.class, boolean.class);
        read.invoke(null, List.of(recipe("Cache Root", 1, "2*Cache Part"),
                recipe("Cache Part", 1, "3*Cache Dust"), "@Accessories\tCache Root"), false);
        var recipesField = Recipes.class.getDeclaredField("RECIPES");
        recipesField.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<String, Recipes.Recipe> recipes = (Map<String, Recipes.Recipe>) recipesField.get(null);
        Recipes.Recipe root = recipes.get("Cache Root");
        List<Recipes.Ingredient> cost = Recipes.fullCost(root, Map.of());
        check(cost.equals(List.of(new Recipes.Ingredient("Cache Dust", 6))));
        check(Recipes.fullCost(root, Map.of()) == cost);

        Method uses = method(Recipes.class, "usesOf", String.class);
        Object oldUses = uses.invoke(null, "Cache Dust");
        check(uses.invoke(null, "Cache Dust") == oldUses);
        Method closest = method(Recipes.class, "closest", Map.class);
        Map<String, Integer> have = Map.of("Cache Part", 1);
        Object oldClosest = closest.invoke(null, have);
        check(closest.invoke(null, have) == oldClosest);

        // The number of recipes is unchanged. Output counts and edges can still
        // change, and every derived result must stop serving the previous graph.
        read.invoke(null, List.of(recipe("Cache Part", 2, "3*Cache Grit")), false);
        check(Recipes.fullCost(root, Map.of()).equals(List.of(new Recipes.Ingredient("Cache Grit", 3))));
        check(((List<?>) uses.invoke(null, "Cache Dust")).isEmpty());
        check(closest.invoke(null, have) != oldClosest);

        Method visible = method(Recipes.class, "visible");
        Object oldVisible = visible.invoke(null);
        check(visible.invoke(null) == oldVisible);
        read.invoke(null, List.of(recipe("Cache Added", 1, "1*Cache Dust")), false);
        check(((List<?>) visible.invoke(null)).contains("Cache Added"));

        Method forgeRead = method(ForgeRecipes.class, "readRecipes", List.class, boolean.class);
        forgeRead.invoke(null, List.of("Refining\tCache Ingot\t1m\t2*Cache Ore\t"), false);
        check(ForgeRecipes.info("Cache Ingot").durationMs() == 60_000);
        long revision = ForgeRecipes.revision();
        forgeRead.invoke(null, List.of("Refining\tCache Ingot\t2m\t2*Cache Ore\t"), false);
        check(ForgeRecipes.revision() > revision);
        check(ForgeRecipes.info("Cache Ingot").durationMs() == 120_000);
    }

    /**
     * The shipped list. Every name a category lists needs a recipe line, or its cell draws
     * empty, and every recipe needs a category, or it is only ever seen under All: 200 were
     * once shipped that way. Rift and Dungeons are the mod's own groups on top of the
     * server's six: each of their items must still sit in a server category, because
     * Upgrades reads "Accessories" by name and a talisman moved out of it stops counting.
     */
    private static void bundle() throws Exception {
        String text;
        try (var in = RecipesChecks.class.getResourceAsStream("/endsight-recipes.txt")) {
            check(in != null);
            text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        java.util.Set<String> recipes = new java.util.HashSet<>();
        Map<String, List<String>> cats = new java.util.LinkedHashMap<>();
        for (String line : text.lines().toList()) {
            if (line.isBlank() || line.startsWith("#") || line.startsWith("-")) continue;
            String[] p = line.split("	", -1);
            if (line.startsWith("@")) {
                cats.put(p[0].substring(1), List.of(p).subList(1, p.length));
                continue;
            }
            check(p.length == 11 && recipes.add(p[0]));
        }
        check(recipes.size() >= 548);
        for (List<String> names : cats.values()) for (String n : names) check(recipes.contains(n));
        java.util.Set<String> placed = new java.util.HashSet<>();
        cats.values().forEach(placed::addAll);
        for (String n : recipes) if (!placed.contains(n)) throw new AssertionError("No category: " + n);
        check(cats.keySet().containsAll(List.of("Wormhole", "Fishing", "Mythic Hunt", "Starfall")));
        java.util.Set<String> server = new java.util.HashSet<>();
        cats.forEach((c, names) -> { if (!List.of("Rift", "Dungeons", "Wormhole", "Fishing", "Mythic Hunt", "Starfall").contains(c)) server.addAll(names); });
        for (String own : List.of("Rift", "Dungeons")) {
            check(cats.containsKey(own));
            for (String n : cats.get(own)) check(server.contains(n));
        }
        check(cats.get("Dungeons").contains("Catacombs Expert Ring") && cats.get("Accessories").contains("Catacombs Expert Ring"));
    }

    /** Golden Fleece is two items: as an ingredient it stays the material, not the accessory. */
    private static void sameName() throws Exception {
        method(Recipes.class, "readRecipes", List.class, boolean.class).invoke(null, List.of(
                recipe("Golden Fleece", 1, "8*Fallen Star"), recipe("Fleece Spool", 1, "16*Golden Fleece")), false);
        var f = Recipes.class.getDeclaredField("RECIPES");
        f.setAccessible(true);
        Recipes.Recipe spool = (Recipes.Recipe) ((Map<?, ?>) f.get(null)).get("Fleece Spool");
        check(Recipes.fullCost(spool, Map.of()).equals(List.of(new Recipes.Ingredient("Golden Fleece", 16))));
    }

    @SuppressWarnings("unchecked")
    private static void petUpgrades() throws Exception {
        String base = "[Lvl 1] Ladon";
        var field = Recipes.class.getDeclaredField("RECIPES");
        field.setAccessible(true);
        var recipes = (Map<String, Recipes.Recipe>) field.get(null);
        Method merge = method(Recipes.class, "mergeBundledRecipes");
        Method read = method(Recipes.class, "readRecipes", List.class, boolean.class);
        try (var in = RecipesChecks.class.getResourceAsStream("/endsight-pet-upgrades.txt")) {
            String last = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).lines().toList().getLast();
            read.invoke(null, List.of(last.replace(" (Mythic)", "").replace(" (Legendary)", "")), false);
        }
        check(recipes.get(base).uses(base));
        merge.invoke(null);
        check(recipes.get(base).uses("Starhound Fang"));
        check(Recipes.petFamily("[Lvl 100] Ladon").equals(base));
        List<String> visible = (List<String>) method(Recipes.class, "visible").invoke(null);
        check(visible.stream().filter(n -> n.contains("Ladon")).toList().equals(List.of(base)));
        for (int tier = 1; tier <= 5; tier++) {
            var page = recipes.get(Recipes.petKey(base, tier));
            check(page.grid()[4].equals(new Recipes.Ingredient(Recipes.petKey(base, tier - 1), 1)));
            check(!page.uses(page.name()));
        }
        var cost = Recipes.fullCost(recipes.get(Recipes.petKey(base, 5)), Map.of());
        check(cost.contains(new Recipes.Ingredient("Stardust", 512)));
        check(cost.contains(new Recipes.Ingredient("Fallen Star", 12)));
        check(cost.contains(new Recipes.Ingredient("Earthborn Sinew", 192)));
        check(cost.stream().noneMatch(i -> i.name().contains("Ladon")));
        check(!(boolean) merge.invoke(null));
        var uses = method(Recipes.class, "usesOf", String.class);
        List<Recipes.Recipe> dust = (List<Recipes.Recipe>) uses.invoke(null, "Stardust");
        check(dust.stream().filter(r -> Recipes.petFamily(r.name()).equals(base)).count() == 1);

        String other = "[Lvl 1] Test Pet";
        read.invoke(null, List.of(recipe(other, 1, "4*Stone"),
                recipe(Recipes.petKey(other, 1), 1, "1*" + other)), false);
        visible = (List<String>) method(Recipes.class, "visible").invoke(null);
        check(visible.stream().filter(n -> n.contains("Test Pet")).toList().equals(List.of(other)));
        check(Recipes.fullCost(recipes.get(Recipes.petKey(other, 1)), Map.of())
                .equals(List.of(new Recipes.Ingredient("Stone", 4))));
    }

    @SuppressWarnings("unchecked")
    private static void upgradeBrowser() throws Exception {
        var recipesField = Recipes.class.getDeclaredField("RECIPES");
        recipesField.setAccessible(true);
        var recipes = (Map<String, Recipes.Recipe>) recipesField.get(null);
        var groupsField = Recipes.class.getDeclaredField("CATEGORY");
        groupsField.setAccessible(true);
        var groups = (Map<String, java.util.Set<String>>) groupsField.get(null);
        var forge = method(ForgeRecipes.class, "readRecipes", List.class, boolean.class);
        forge.invoke(null, List.of("Drills\tExample Drill\t1m\t1*Void Drill\t1*500 Coins\t",
                "Drills\tVoid Drill\t2m\t2*Different input\t"), false);
        var saved = recipes.get("Void Drill");
        Recipes.refreshForge();
        check(saved == recipes.get("Void Drill") && saved != null);
        check(recipes.get("Example Drill").needs().equals(List.of(new Recipes.Ingredient("Void Drill", 1))));
        var index = new RecipeIndex(recipes, groups, name -> switch (name) {
            case "Voidedge Katana", "Vorpal Katana", "Atomsplit Katana", "Riftrender Katana",
                    "Voidfang Dagger" -> "SWORD";
            default -> "";
        });
        check(index.tiers("Ender Talisman").equals(List.of("Ender Talisman", "Ender Ring", "Ender Artifact", "Ender Relic")));
        check(index.tiers("Fleece Charm").equals(List.of("Fleece Charm", "Fleece Ring", "Golden Fleece")));
        check(index.root("Fleece Spool").equals("Fleece Spool"));
        check(index.tierLabel("Scarf's Thesis").equals("Thesis"));
        check(index.tierLabel("Scarf's Grimoire").equals("Grimoire"));
        check(index.tierLabel("Enchanted Gold Block").equals("Block"));
        check(index.tiers("Gaffpole").equals(List.of("Gaffpole", "Barbed Gaff")));
        check(index.tiers("Gloomlure Rod").equals(List.of("Gloomlure Rod", "Hoverhook Rod")));
        check(index.tiers("Purpur Reed Rod").equals(List.of("Purpur Reed Rod", "Shulkerline Caster")));
        check(index.tiers("Scrapper's Rod").size() == 1);
        check(index.tiers("Obsidian Drill OD-355").equals(List.of("Obsidian Drill OD-355",
                "Obsidian Drill OD-455", "Obsidian Drill OD-555", "Obsidian Drill OD-655", "Void Drill", "Example Drill")));
        check(index.branched("Voidedge Katana"));
        check(index.parent("Riftrender Katana").equals("Atomsplit Katana"));
        check(index.parent("Voidfang Dagger").equals("Atomsplit Katana"));
        check(index.browse("Rift", "riftrender").equals(List.of("Voidedge Katana")));
        check(index.browse("Slayer", "riftrender").equals(List.of("Voidedge Katana")));
        check(index.face("Voidedge Katana", "Rift", "").contains("Riftrender")
                || index.face("Voidedge Katana", "Rift", "").contains("Voidfang"));
        check(index.browse("Mayors", "mythic ladon").equals(List.of("[Lvl 1] Ladon")));
        check(index.browse("Pets & Utility", "ladon").equals(List.of("[Lvl 1] Ladon")));
        check(index.browse("Mining", "example drill").equals(List.of("Obsidian Drill OD-355")));
        List<String> all = index.browse(null, "");
        var found = new java.util.HashSet<String>();
        for (String start : all) {
            for (String step : index.tiers(start)) {
                check(found.add(step));
                check(index.root(step).equals(start));
                String parent = index.parent(step);
                check(parent == null || recipes.get(step).uses(parent));
            }
        }
        check(found.equals(recipes.keySet()));
        var assigned = new java.util.HashSet<String>();
        check(RecipeIndex.CATEGORIES.size() <= 9);
        var categories = new java.util.ArrayList<>(RecipeIndex.CATEGORIES);
        categories.add(null);
        for (String category : categories) {
            List<String> list = index.browse(category, "");
            if (category != null) assigned.addAll(list);
            for (int cols : new int[]{4, 5, 9}) {
                for (String start : list) {
                    if (index.tiers(start).size() <= 1) continue;
                    var grid = new RecipeGrid(index, list, category, start, cols, 180);
                    var displayed = new java.util.ArrayList<String>();
                    var tiers = new java.util.ArrayList<String>();
                    for (var page : grid.pages) for (var cell : page.cells) {
                        check(cell.x() >= 0 && cell.x() + 20 <= cols * 20);
                        check(cell.y() >= 0 && cell.y() + (cell.caption().isEmpty() ? 20 : 30) <= 180);
                        check(page.hit(cell.x() + 10, cell.y() + 10) == cell);
                        if (cell.tier()) {
                            check(grid.pages.get(grid.pageOf(start)) == page);
                            tiers.add(cell.key());
                        } else displayed.add(cell.key());
                    }
                    check(tiers.equals(index.tiers(start)) && displayed.equals(list));
                }
            }
        }
        check(assigned.equals(new java.util.HashSet<>(all)));
    }

    private static String recipe(String name, int count, String ingredient) {
        return name + "\t" + count + "\t" + ingredient + "\t".repeat(8);
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }

    private static void check(boolean value) {
        if (!value) throw new AssertionError("Recipe check failed");
    }
}
