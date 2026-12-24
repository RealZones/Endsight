package com.endsight.ui;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Activity-based browser entries. Original modules still own every saved value and action. */
public final class FeatureCatalog {
    private FeatureCatalog() { }

    /**
     * The switches that head each feature on a grouped page. Drawn alike, "Slayer Profit"
     * read as one more setting of the Slayer Tracker above it, so the page sets these apart.
     * Weak, because a page rebuilds its rows whenever a feature's settings change.
     */
    private static final java.util.Set<Setting> HEADS = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    static boolean head(Setting setting) {
        return HEADS.contains(setting);
    }

    public static void publicLayout(ModuleRegistry registry) {
        Catalog c = new Catalog(registry);
        c.group("page.slayerTracking", "Slayer tracking", "Kills, session pace, drops and profit.", "Slayers", "slayer.timer", "slayer.profit");
        c.single("slayer.boss", "Slayers", "Voidgloom Helper", "Shield hits, boss health and phase cues.");
        c.group("page.spawnMarkers", "Spawn markers", "Slayer spawn marker and Revenant tiles.", "Slayers", "slayer.spawnMarker", "slayer.revenantTiles");
        c.single("zealot.tracker", "The End");
        c.single("dragon.bossdrops", "The End");
        c.group("page.dragonTools", "Dragon tools", "Timer, hitboxes and placed-eye protection.", "The End", "dragon.timer", "dragon.hitboxes", "qol.eyeguard");
        c.group("page.bossIndicators", "Boss indicators", "Golem stage and Protector/Warden beacons.", "The End", "dragon.protector", "visual.beacon");
        c.single("visual.shinyNodes", "The End", "End nodes", "Highlights confirmed shiny End nodes.");
        c.single("tracker.caches", "The End");
        c.single("tracker.starfall", "The End");
        c.group("page.goop", "Goop", "Boss timer, loot and farming.", "The End", "goop.timer", "tracker.goop", "tracker.goopFarm");
        c.single("qol.math", "The End", "Golden Dragon math", "Answers the Golden Dragon's sum.");
        c.single("dungeon.map", "Dungeons");
        c.single("dungeon.keys", "Dungeons");
        c.single("dungeon.roomGlow", "Dungeons");
        c.group("page.roomPuzzles", "Room puzzles", "Solvers for six puzzle rooms.", "Dungeons",
                "dungeon.threeWeirdos", "dungeon.ticTacToe", "dungeon.quiz", "dungeon.icePath", "dungeon.iceFill",
                "dungeon.creeperBeams");
        c.single("dungeon.bloodRoom", "Dungeons");
        c.single("dungeon.doors", "Dungeons");
        c.single("dungeon.session", "Dungeons");
        c.single("dungeon.livid", "Dungeons");
        c.single("dungeon.essenceShop", "Dungeons");
        c.single("dungeon.terminals", "Dungeons");
        c.group("page.miningTracking", "Mining tracking", "Mining session, powder gains and rates.", "Mining", "mining.session", "mining.powder");
        c.single("storage.forge", "Mining");
        c.group("page.previews", "Inventory previews", "Storage pages, item search, inventory HUD.", "Inventory", "storage.preview", "hud.inventoryPreview");
        c.single("storage.recipes", "Inventory");
        // Its own "Visual" category held this one entry; it is an item-look tool, so it sits
        // with Item appearance rather than as a column of one.
        c.single(com.endsight.custom.Customize.ID, "Inventory");
        c.group("page.itemAppearance", "Item appearance", "Rarity outlines and glass inventory backgrounds.", "Inventory", "visual.rarity", "visual.inventoryGlass");
        c.group("page.itemProtection", "Item protection", "Slot locking and armor-swap protection.", "Inventory", "qol.slotLock", "qol.armorguard");
        // Drop Alerts has its own row. Folded into Notifications, it took searching to find,
        // and it is the one people open most often to change a price or a name rule.
        c.single("dragon.loot", "Alerts");
        c.single("alerts", "Alerts", "Notifications", "Gameplay alerts, each on its own switch.");
        c.single("qol.lootChat", "Alerts");
        c.single("qol.abilityspam", "Alerts");
        c.single("qol.copychat", "Alerts");
        // General had grown to thirteen features, most of them about how the game looks.
        c.group("page.camera", "Camera", "Your third-person view and free look.", "Visuals", "visual.camera", "visual.perspective");
        c.group("page.worldAppearance", "World appearance", "Lighting, fog and explosion clouds.", "Visuals", "visual.fullbright", "visual.noFog", "visual.explosionParticles");
        c.single("qol.damage", "Visuals");
        c.single("visual.etherwarp", "Visuals");
        c.single("visual.animations", "Visuals");
        c.single("visual.noItemReset", "Visuals");
        c.group("page.playerHud", "Player HUD", "Armor, pet, server stats and ability cooldowns.", "General", "hud.armor", "hud.activePet", "hud.stats", "visual.cooldowns");
        c.single("qol.autoclicker", "General");
        c.group("page.commands", "Commands & menu", "Command keybinds and menu shortcuts.", "General", "qol.commands", "qol.hotdButton");
        c.single("social.discord", "General");
        c.covered.add("visual.tweaks"); // Its independent controls now have their activity-specific homes.
        c.finish(List.of("page.slayerTracking", "slayer.boss", "dragon.bossdrops", "zealot.tracker"));
    }

    /** Refreshed only when a child list changes; command rows remain editable after grouping. */
    private static List<Setting> live(List<Module> children, Supplier<List<Setting>> build) {
        return new AbstractList<>() {
            private List<List<Setting>> membership;
            private List<Setting> cached;
            private List<Setting> snapshot() {
                if (membership == null || stale()) {
                    membership = children.stream().map(m -> List.copyOf(m.settings())).toList();
                    cached = List.copyOf(build.get());
                }
                return cached;
            }
            /**
             * By reference, and without a stream. This runs on every get() and size(), so with
             * List.equals a page of thirty rows compared thousands of records a frame.
             */
            private boolean stale() {
                for (int i = 0; i < membership.size(); i++) {
                    List<Setting> was = membership.get(i), now = children.get(i).settings();
                    if (was.size() != now.size()) return true;
                    for (int j = 0; j < was.size(); j++) if (was.get(j) != now.get(j)) return true;
                }
                return false;
            }
            @Override public Setting get(int index) { return snapshot().get(index); }
            @Override public int size() { return snapshot().size(); }
        };
    }

    private static boolean anyOn(List<Module> features) {
        for (Module feature : features) if (feature.isEnabled()) return true;
        return false;
    }

    /** Under a heading only if there is anything for it to head. */
    private static void keys(List<Setting> settings, List<Module> modules) {
        List<Setting> keys = new ArrayList<>();
        for (Module module : modules)
            if (module.togglable() && Keybinds.worthAKey(Keybinds.moduleId(module)))
                keys.add(new Setting.KeyAction(Keybinds.moduleId(module), module.title() + " key",
                        "Turns it on or off.", "", module::toggle));
        if (keys.isEmpty()) return;
        settings.add(new Setting.Section("Keybinds"));
        settings.addAll(keys);
    }

    private static final class Catalog {
        private final ModuleRegistry registry;
        private final Map<String, Module> originals = new LinkedHashMap<>();
        private final Map<String, String> aliases = new LinkedHashMap<>();
        private final List<Module> entries = new ArrayList<>();
        private final java.util.Set<String> originallyVisible = new java.util.HashSet<>();
        private final java.util.Set<String> covered = new java.util.HashSet<>();
        private Catalog(ModuleRegistry registry) {
            this.registry = registry;
            for (Module module : registry.all()) originals.put(module.id(), module);
            registry.grouped(null, "").values().forEach(group -> group.forEach(m -> originallyVisible.add(m.id())));
        }

        private Module require(String id) {
            Module module = originals.get(id);
            if (module == null) throw new IllegalStateException("Missing browser feature: " + id);
            covered.add(id);
            return module;
        }

        private void single(String id, String category) { single(id, category, null, null); }
        private void single(String id, String category, String title, String description) {
            Module old = require(id);
            List<Setting> settings = old.group() ? old.settings() : live(List.of(old), () -> {
                List<Setting> result = new ArrayList<>(old.settings());
                keys(result, List.of(old));
                return result;
            });
            entries.add(new Module(id, title == null ? old.title() : title, description == null ? old.description() : description,
                    category, old.enabled(), old.setEnabled(), settings));
            aliases.put(id, old.title() + " " + old.category());
        }

        private void group(String id, String title, String description, String category, String... ids) {
            List<Module> children = java.util.Arrays.stream(ids).map(this::require).toList();
            // Each feature's switch heads its own settings, open, with no sections of its own.
            // The page used to be a Controls list of switches and then a collapsed
            // "Slayer Tracker / Readout" section per heading, most holding one setting -
            // three clicks to see three toggles, and a switch far from what it switches.
            List<Setting> settings = live(children, () -> {
                List<Setting> result = new ArrayList<>();
                for (Module child : children) {
                    if (child.togglable()) {
                        Setting.Toggle head = new Setting.Toggle(child.title(), child.description(), child.enabled(), child.setEnabled());
                        HEADS.add(head);
                        result.add(head);
                    }
                    for (Setting setting : child.settings()) if (!(setting instanceof Setting.Section)) result.add(setting);
                }
                keys(result, children);
                return result;
            });
            List<Module> features = children.stream().filter(Module::togglable).toList();
            // Free Look is a view you hold for a moment, so the Camera switch never starts it.
            List<Module> fresh = id.equals("page.camera") ? features.subList(0, 1) : features;
            entries.add(features.isEmpty() ? Module.group(id, title, description, category, settings)
                    : new Module(id, title, description, category, () -> anyOn(features),
                            on -> registry.switchPage(id, features, fresh, on), settings));
            aliases.put(id, children.stream().map(m -> m.title() + " " + m.category()).collect(java.util.stream.Collectors.joining(" ")));
        }

        private void finish(List<String> defaults) {
            // New real features must remain discoverable even before a presentation is assigned.
            for (Module module : originals.values()) if (originallyVisible.contains(module.id()) && !covered.contains(module.id()) && module.implemented())
                single(module.id(), module.category());
            registry.present(entries, aliases, defaults);
        }
    }
}
