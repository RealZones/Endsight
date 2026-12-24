package com.endsight;

import com.endsight.dragons.BossDrops;
import com.endsight.dragons.DragonHitboxes;
import com.endsight.dragons.DragonTimer;
import com.endsight.dragons.Protector;
import com.endsight.dungeon.DungeonContext;
import com.endsight.dungeon.DoorHighlight;
import com.endsight.dungeon.DungeonMap;
import com.endsight.dungeon.KeyAlert;
import com.endsight.dungeon.BloodRoom;
import com.endsight.dungeon.CreeperBeams;
import com.endsight.dungeon.IceFill;
import com.endsight.dungeon.IcePath;
import com.endsight.dungeon.Quiz;
import com.endsight.dungeon.ThreeWeirdos;
import com.endsight.dungeon.TicTacToe;
import com.endsight.dungeon.TerminalSolver;
import com.endsight.hud.Alert;
import com.endsight.hud.Toast;
import com.endsight.hud.Alerts;
import com.endsight.hud.Area;
import com.endsight.hud.HudPlacementScreen;
import com.endsight.hud.HudLayout;
import com.endsight.hud.ServerStats;
import com.endsight.qol.AbilitySpam;
import com.endsight.qol.AutoClicker;
import com.endsight.qol.CommandBinds;
import com.endsight.qol.DamageNumbers;
import com.endsight.qol.DebugMessage;
import com.endsight.qol.Drops;
import com.endsight.qol.CopyChat;
import com.endsight.qol.ArmorGuard;
import com.endsight.qol.EyeGuard;
import com.endsight.qol.LootAlerts;
import com.endsight.qol.LootFilter;
import com.endsight.qol.LootChat;
import com.endsight.qol.MenuButton;
import com.endsight.qol.LootRoll;
import com.endsight.qol.MathSolver;
import com.endsight.qol.Updates;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.resources.Identifier;
import com.endsight.slayers.Slayer;
import com.endsight.slayers.SlayerSpawnMarker;
import com.endsight.social.DiscordPresence;
import com.endsight.slayers.RevenantSpawnTiles;
import com.endsight.slayers.VoidgloomHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import com.endsight.storage.SnapshotStore;
import com.endsight.storage.ForgeRecipes;
import com.endsight.storage.MiningSession;
import com.endsight.storage.CacheTracker;
import com.endsight.starfall.StarfallTracker;
import com.endsight.goop.GoopTracker;
import com.endsight.storage.VoidFragments;
import com.endsight.storage.Pets;
import com.endsight.storage.PowderTracker;
import com.endsight.storage.Recipes;
import com.endsight.storage.StoragePreview;
import com.endsight.storage.StorageOverview;
import com.endsight.storage.StorageSearch;
import com.endsight.visual.Beacon;
import com.endsight.visual.ExplosionParticles;
import com.endsight.visual.Cooldowns;
import com.endsight.visual.Etherwarp;
import com.endsight.visual.Fullbright;
import com.endsight.qol.SlotLock;
import com.endsight.visual.InventoryGlass;
import com.endsight.visual.InventoryPreview;
import com.endsight.visual.EquipmentHud;
import com.endsight.visual.NameGradient;
import com.endsight.visual.RarityOutline;
import com.endsight.visual.VisualTweaks;
import com.endsight.visual.ShinyNodes;
import com.endsight.zealots.ZealotTracker;
import com.endsight.ui.EndsightDemo;
import com.endsight.ui.Keybinds;
import com.endsight.ui.Module;
import com.endsight.ui.Setting;
import com.endsight.ui.EndsightScreen;
import com.endsight.ui.SettingsScreen;
import com.endsight.ui.ModuleRegistry;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

/**
 * Opens the module browser. That is the whole mod so far.
 *
 * The registry lives here rather than inside the UI package: com.endsight.ui knows
 * how to draw modules and nothing about which ones exist, which is what lets the
 * same package serve this mod and any other. Registering a real module means adding
 * a line to {@link #registry()} - the browser picks it up with no layout changes and
 * a new category needs nothing but a new string.
 */
public class EndsightClient implements ClientModInitializer {

    /** Right Shift by default - away from anything vanilla binds and easy to hit. */
    /**
     * The menu key, as a real KeyMapping so it sits in Controls like any other mod's
     * and can be rebound there. Still POLLED rather than consumed: a KeyMapping's own
     * click counter is dead while a screen is open, and the menu has to be openable
     * from anywhere. The mapping is only where the choice of key lives.
     */
    /** The one Endsight section in Controls; a category id can only be registered once. */
    public static final KeyMapping.Category KEYS = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("endsight", "endsight"));

    private static final KeyMapping OPEN = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.endsight.menu", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, KEYS));

    private static int openKey() {
        if (OPEN.isUnbound()) return Keybinds.NONE;
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(OPEN);
        return key.getType() == InputConstants.Type.MOUSE ? Keybinds.mouse(key.getValue()) : key.getValue();
    }

    /** Through the game's options, so the choice is saved and Controls shows the same key. */
    private static void openKey(int key) {
        OPEN.setKey(key == Keybinds.NONE ? OPEN.getDefaultKey()
                : Keybinds.isMouse(key) ? InputConstants.Type.MOUSE.getOrCreate(Keybinds.mouseButton(key))
                : InputConstants.Type.KEYSYM.getOrCreate(key));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    private static ModuleRegistry registry;
    private boolean keyWasDown = false;
    private boolean previewOpened;
    /** Which bound keys were down last tick, so a held key fires once. */
    private final java.util.Set<Integer> heldBinds = new java.util.HashSet<>();
    private final java.util.Set<Integer> downBinds = new java.util.HashSet<>();

    /** Built once so a toggle survives closing and reopening the screen. */
    public static ModuleRegistry registry() {
        if (registry == null) {
            registry = EndsightDemo.registry();
            // Real modules overwrite their placeholders here rather than in the demo
            // registry, so EndsightDemo stays a pure list of things that do nothing.
            registry.replace(StoragePreview.module());
            registry.replace(VoidgloomHelper.module());
            registry.replace(DragonTimer.module());
            registry.replace(DragonHitboxes.module());
            registry.replace(Protector.module());
            registry.replace(BossDrops.module());
            registry.replace(BossDrops.slayerProfitModule());
            registry.replace(DiscordPresence.module());
            registry.replace(Slayer.killTimerModule());
            registry.replace(SlayerSpawnMarker.module());
            registry.replace(RevenantSpawnTiles.module());
            registry.replace(ZealotTracker.module());
            registry.add(com.endsight.zealots.GoopFarm.module());
            registry.insertBefore("dragon.timer", CacheTracker.module());
            registry.add(StarfallTracker.module());
            registry.insertBefore("dragon.timer", GoopTracker.timerModule());
            registry.insertBefore("dragon.timer", GoopTracker.module());
            registry.replace(DungeonMap.module());
            registry.replace(ThreeWeirdos.module());
            registry.replace(TicTacToe.module());
            registry.replace(Quiz.module());
            registry.replace(BloodRoom.module());
            registry.add(com.endsight.dungeon.DungeonSession.module());
            registry.add(com.endsight.dungeon.LividHighlight.module());
            registry.add(com.endsight.dungeon.EssenceShop.module());
            registry.add(KeyAlert.module());
            registry.add(DoorHighlight.module());
            registry.add(com.endsight.dungeon.RoomGlow.module());
            registry.replace(IcePath.module());
            registry.replace(IceFill.module());
            registry.replace(CreeperBeams.module());
            registry.replace(TerminalSolver.module());
            registry.replace(Alerts.module());
            registry.replace(EyeGuard.module());
            registry.replace(ArmorGuard.module());
            registry.replace(DamageNumbers.module());
            registry.replace(Beacon.module());
            registry.replace(ExplosionParticles.module());
            registry.replace(RarityOutline.module());
            registry.replace(Fullbright.module());
            registry.replace(SlotLock.module());
            registry.replace(InventoryGlass.module());
            registry.add(ShinyNodes.module());
            registry.add(com.endsight.visual.NoFog.module());
            registry.replace(InventoryPreview.module());
            registry.add(com.endsight.qol.AuctionTotal.module());
            registry.replace(EquipmentHud.armorModule());
            registry.replace(EquipmentHud.petModule());
            registry.replace(Etherwarp.module());
            registry.replace(Cooldowns.module());
            registry.replace(LootAlerts.module());
            registry.replace(LootFilter.module());
            registry.replace(LootRoll.module());
            registry.replace(AbilitySpam.module());
            registry.add(AutoClicker.module());
            registry.replace(CopyChat.module());
            registry.replace(MiningSession.module());
            registry.replace(PowderTracker.module());
            registry.replace(ForgeRecipes.module());
            registry.replace(Recipes.module());
            registry.replace(ServerStats.module());
            registry.replace(MathSolver.module());
            registry.replace(CommandBinds.module());
            registry.replace(MenuButton.module());
            registry.replace(com.endsight.profile.ProfileClient.module());
            // Keep the old modules registered for their config and keybind ids. Their
            // grouped pages change only what the browser shows, not how the features run.
            registry.insertBefore("qol.lootfilter", LootChat.module());
            registry.hide("qol.lootfilter").hide("qol.lootroll");
            registry.add(com.endsight.visual.Perspective.module());
            registry.add(com.endsight.visual.CameraTweaks.module());
            registry.add(com.endsight.visual.Animations.module());
            registry.add(com.endsight.visual.NoItemReset.module());
            registry.add(com.endsight.custom.Customize.module());
            registry.insertBefore("visual.fullbright", VisualTweaks.module());
            registry.hide("visual.fullbright").hide("visual.inventoryGlass").hide("visual.perspective").hide("visual.camera")
                    .hide("visual.explosionParticles").hide("visual.shinyNodes").hide("visual.noFog");
            com.endsight.ui.FeatureCatalog.publicLayout(registry);
            Config.load(registry);
        }
        return registry;
    }

    @Override
    public void onInitializeClient() {
        Keybinds.openMenuKey(EndsightClient::openKey, EndsightClient::openKey);
        Keybinds.set(com.endsight.hud.HudFocus.DETAILS, org.lwjgl.glfw.GLFW.GLFW_KEY_H);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        Drops.init();
        DungeonContext.init();
        KeyAlert.init();
        DoorHighlight.init();
        HudElementRegistry.addFirst(Identifier.fromNamespaceAndPath("endsight", "start_layout"),
                (g, delta) -> HudLayout.startFrame());
        HudLayout.init();
        com.endsight.hud.ChatHudDrag.init();
        StoragePreview.init();
        SnapshotStore.init();
        StorageSearch.init();
        VoidgloomHelper.init();
        DragonTimer.init();
        DragonHitboxes.init();
        MenuButton.init();
        Protector.init();
        BossDrops.init();
        DiscordPresence.init();
        EyeGuard.init();
        ArmorGuard.init();
        DamageNumbers.init();
        DebugMessage.init();
        LootFilter.init();
        LootRoll.init();
        AbilitySpam.init();
        CopyChat.init();
        MiningSession.init();
        CacheTracker.init();
        StarfallTracker.init();
        GoopTracker.init();
        PowderTracker.init();
        VoidFragments.init();
        Pets.init();
        Recipes.init();
        ForgeRecipes.init();
        ServerStats.init();
        SlotLock.load();
        SlotLock.init();
        InventoryPreview.init();
        EquipmentHud.init();
        NameGradient.init();
        com.endsight.visual.GuildNames.init();
        Area.init();
        ShinyNodes.init();
        LootAlerts.init();
        Alerts.init();
        MathSolver.init();
        Updates.init();
        com.endsight.profile.ProfileClient.init();
        Beacon.init();
        RarityOutline.init();
        Etherwarp.init();
        com.endsight.dungeon.RoomGlow.init();
        Cooldowns.init();
        Slayer.init();
        SlayerSpawnMarker.init();
        RevenantSpawnTiles.init();
        ZealotTracker.init();
        com.endsight.zealots.GoopFarm.init();
        DungeonMap.init();
        ThreeWeirdos.init();
        TicTacToe.init();
        Quiz.init();
        BloodRoom.init();
        com.endsight.dungeon.DungeonSession.init();
        com.endsight.dungeon.LividHighlight.init();
        com.endsight.dungeon.EssenceShop.init();
        IcePath.init();
        IceFill.init();
        CreeperBeams.init();
        TerminalSolver.init();
        StorageOverview.init();
        com.endsight.custom.Customize.init();

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "finish_layout"),
                (g, delta) -> HudLayout.finishFrame(g));
        // One popup for the whole mod, drawn last so it sits over every readout. Any
        // module can raise it; only one shows at a time, because two things shouting
        // at once is the same as neither.
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "alert"),
                (g, delta) -> { if (Servers.active()) Alert.draw(g); });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "drop_alerts"),
                (g, delta) -> { if (Servers.active()) com.endsight.qol.DropAlertVisuals.draw(g); });

        // Last of all, so a toast sits over every readout including the popup above.
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("endsight", "toast"),
                (g, delta) -> { if (Servers.active()) Toast.draw(g); });

        // Saved on exit, and again whenever an Endsight screen closes - quitting the
        // game is not the only way a session ends, and a crash after an hour of tuning
        // should not cost the hour.
        // /endsight or /es opens the browser too - a key can be eaten by another mod or
        // an overlay, and a command cannot. Opened next tick, because the chat screen
        // that ran the command closes itself after this returns.
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> {
            for (String name : new String[]{"endsight", "es"}) {
                dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal(name).executes(c -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.schedule(() -> open(mc));
                    return 1;
                }));
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Config.save(registry()));
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof EndsightScreen || screen instanceof com.endsight.ui.DropdownScreen || screen instanceof SettingsScreen || screen instanceof HudPlacementScreen) {
                ScreenEvents.remove(screen).register(s -> Config.save(registry()));
            }
        });

        // Build the registry now rather than on the first Right Shift, because building
        // it is what loads the config. Left lazy, every saved toggle and slider sat at
        // its default until the menu was first opened - a module saved on stayed off
        // all session and then came alive the moment the menu closed. After the inits
        // above, since restoring HUD positions needs the readouts registered first.
        registry();
    }

    /**
     * Back to wherever it was closed from: the browser as it was scrolled, or the
     * settings page that was open, with the browser behind it for Back.
     */
    private static void open(Minecraft client) {
        // Off Dragsim the mod is dark, menu included - this is the single door every open
        // comes through (key, /endsight, /es, the inventory button), so one guard closes
        // them all.
        if (!Servers.active()) return;
        if (com.endsight.ui.Theme.dropdown()) {
            client.setScreen(new com.endsight.ui.DropdownScreen(registry()));
            return;
        }
        if (com.endsight.ui.Starlight.home) {
            client.setScreen(EndsightScreen.playing(registry()));
            return;
        }
        EndsightScreen browser = new EndsightScreen("Endsight", registry());
        client.setScreen(browser);
    }

    private void onTick(Minecraft client) {
        if (client.getWindow() == null) return;
        boolean profilePreview = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()
                && !System.getProperty("endsight.profilePreview", "").isBlank();
        if (profilePreview && !previewOpened && client.screen == null && client.level != null) {
            previewOpened = true;
            client.setScreen(new com.endsight.ui.ProfileScreen(null, System.getProperty("endsight.profilePreview")));
        }
        boolean preview = net.fabricmc.loader.api.FabricLoader.getInstance().isDevelopmentEnvironment()
                && Boolean.getBoolean("endsight.menuPreview");
        if (preview && !previewOpened && client.screen instanceof net.minecraft.client.gui.screens.TitleScreen) {
            previewOpened = true;
            open(client);
        }

        // Polled rather than registered as a KeyMapping on purpose: a KeyMapping only
        // fires while no screen is open, and this has to be openable from the pause
        // menu later. The edge check is what stops one press opening it every tick.
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(OPEN);
        boolean down = !OPEN.isUnbound() && (key.getType() == InputConstants.Type.MOUSE
                ? GLFW.glfwGetMouseButton(client.getWindow().handle(), key.getValue()) == GLFW.GLFW_PRESS
                : InputConstants.isKeyDown(client.getWindow(), key.getValue()));
        if (down && !keyWasDown && (preview || client.screen == null && client.level != null)) open(client);
        keyWasDown = down;

        // Bound keys are polled here too, and only with no screen open - otherwise the
        // press that binds a key would also fire whatever it was just bound to.
        if (client.screen == null && client.level != null) fireBinds(client);
        else {
            // Menus suppress actions, not key-state observation. A released bind
            // must be forgotten before the menu closes, and a key assigned while
            // editing must not fire merely because that screen then closes.
            heldBinds.clear();
            for (int bound : Keybinds.all().values())
                if (Keybinds.isDown(client.getWindow(), bound)) heldBinds.add(bound);
        }
    }

    /**
     * Run whatever the bound keys are for, once per press.
     *
     * Walks the registry rather than keeping a second map of id to action: the ids are
     * built from the modules themselves, so a module renamed or removed cannot leave a
     * key pointing at something that is no longer there.
     */
    private void fireBinds(Minecraft client) {
        if (!Servers.active()) return;
        if (Keybinds.all().isEmpty()) return;
        java.util.Set<Integer> down = downBinds;
        down.clear();
        boolean fresh = false;
        for (int key : Keybinds.all().values()) {
            if (Keybinds.isDown(client.getWindow(), key)) {
                down.add(key);
                fresh |= !heldBinds.contains(key);
            }
        }
        // Nothing newly pressed is nearly every tick, and the walk below is every setting
        // of every module.
        if (!fresh) {
            heldBinds.clear();
            heldBinds.addAll(down);
            return;
        }
        for (Module m : registry().all()) {
            if (pressed(down, Keybinds.get(Keybinds.moduleId(m))) && m.togglable()) {
                m.toggle();
                Toast.toggled(m.title(), m.isEnabled());
            }
        }
        for (Module m : registry().all()) {
            if (!m.implemented() || m.group() || !m.isEnabled() || !m.hasSettings()) continue;
            for (Setting s : m.settings()) {
                if (s instanceof Setting.KeyAction a && pressed(down, Keybinds.get(a.id()))) {
                    a.run().run();
                }
            }
        }
        for (Setting.Command c : CommandBinds.all()) {
            if (pressed(down, Keybinds.get(c.id()))) CommandBinds.fire(c);
        }
        heldBinds.clear();
        heldBinds.addAll(down);
    }

    private boolean pressed(java.util.Set<Integer> down, int key) {
        return key != Keybinds.NONE && down.contains(key) && !heldBinds.contains(key);
    }

}
