package com.endsight.qol;

import com.endsight.EndsightClient;
import com.endsight.ui.EndsightScreen;
import com.endsight.ui.Setting;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import java.util.List;

/** Uses real chat/inventory packets and the native activation renderer in an isolated local world. */
public final class DropAlertsVisualTest implements FabricClientGameTest {
    private static int checks;

    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1280, 800);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set noon");
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2); mc.options.renderDistance().set(2); mc.resizeGui();
                for (var module : EndsightClient.registry().all())
                    if (!module.group() && module.setEnabled() != null) module.setEnabled().accept(false);
                reset(); choice("Sound", "None"); choice("Server's pop-up", "Replace");
                // Recipes ships cached models too; remove those from this fixture so
                // this case specifically exercises the late inventory path.
                ((java.util.Map<?, ?>) field(com.endsight.storage.Recipes.class, "ICONS")).clear();
                text("Alert above", ""); choice("Also alert from", "Epic"); choice("Pop up from", "Epic");
                mc.gui.setTitle(Component.literal("Ordinary title"));
                require(title(mc).equals("Ordinary title"), "ordinary title was intercepted");
                mc.gui.setTitle(Component.empty());
                mc.gameRenderer.displayItemActivation(new ItemStack(Items.TOTEM_OF_UNDYING));
                require(activation(mc).is(Items.TOTEM_OF_UNDYING), "real totem was intercepted");
                mc.gameRenderer.screenEffectRenderer.resetItemActivation();
            });
            // The announcement arrives before inventory: text first, correct model once the stack lands.
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("RNGESUS DROP! Golden Egg")));
            context.waitTicks(5);
            context.runOnClient(mc -> {
                require(popup(), "announcement did not create popup");
                require(current() != null && !(boolean) field(current(), "animated"), "animated an unrelated item before landing");
            });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst().getInventory()
                    .setItem(0, named(Items.DRAGON_EGG, "Golden Egg")));
            context.waitTicks(7);
            context.runOnClient(mc -> {
                require(activation(mc).is(Items.DRAGON_EGG), "late inventory did not animate the Golden Egg");
                require((boolean) field(current(), "animated"), "late landing was not marked animated");
                mc.gui.getChat().clearMessages(false); mc.getToastManager().clear();
            });
            context.takeScreenshot("drop-alerts-golden-egg");

            // In Keep mode, either packet order yields the server's single display.
            context.runOnClient(mc -> {
                reset(); choice("Server's pop-up", "Keep");
                mc.gameRenderer.displayItemActivation(named(Items.STICK, "Mysterious Handle"));
                mc.gui.setTitle(serverTitle("SERVER DROP"));
                require(title(mc).equals("SERVER DROP"), "Keep swallowed the server title");
            });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("EPIC DROP! Mysterious Handle")));
            context.waitTicks(5);
            context.runOnClient(mc -> require(!popup(), "Keep duplicated a server-first popup"));

            context.runOnClient(mc -> { reset(); choice("Server's pop-up", "Keep"); });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("RNGESUS DROP! Golden Egg")));
            context.waitTicks(4);
            context.runOnClient(mc -> {
                require(popup(), "chat-first popup missing");
                mc.gui.setTitle(serverTitle("SERVER SECOND"));
                require(!popup(), "Keep left duplicate words over the server title");
                mc.gameRenderer.displayItemActivation(named(Items.DRAGON_EGG, "Golden Egg"));
                require(activation(mc).is(Items.DRAGON_EGG), "Keep swallowed the server animation");
            });

            // Replace may receive the server's model before it knows the reward's name.
            context.runOnClient(mc -> {
                reset(); choice("Server's pop-up", "Replace");
                mc.gui.setTitle(Component.literal("Unaffected"));
                mc.gui.setTitle(serverTitle("HIDDEN SERVER TITLE"));
                require(title(mc).equals("Unaffected"), "Replace failed to suppress a drop-font title");
                mc.gameRenderer.displayItemActivation(named(Items.STICK, "Mysterious Handle"));
                require(activation(mc).isEmpty(), "Replace let the native server item play too");
            });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("EPIC DROP! Mysterious Handle")));
            context.waitTicks(5);
            context.runOnClient(mc -> {
                require(popup(), "Replace did not show its filtered popup");
                require(activation(mc).is(Items.STICK), "Replace lost the server-provided item model");
                mc.gui.setTitle(Component.empty()); mc.gui.getChat().clearMessages(false);
            });
            context.takeScreenshot("drop-alerts-handle");

            context.runOnClient(mc -> { reset(); text("Never alert for", "Golden Egg"); });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("RNGESUS DROP! Golden Egg")));
            context.waitTicks(4);
            context.runOnClient(mc -> {
                mc.gui.setTitle(serverTitle("IGNORED"));
                mc.gameRenderer.displayItemActivation(named(Items.DRAGON_EGG, "Golden Egg"));
                require(!popup() && activation(mc).isEmpty(), "ignored reward resurrected through server popup");
                reset(); toggle("Pop-up", false);
                mc.gui.setTitle(serverTitle("POPUPS OFF"));
                require(title(mc).equals("POPUPS OFF"), "popup toggle still intercepted the server");
                toggle("Pop-up", true);
            });

            // A debug line and its announcement are one reward; the later packet adds the tier.
            context.runOnClient(mc -> { reset(); text("Always alert for", "handle"); });
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.sendSystemMessage(Component.literal("Roll 0.01/100 → Mysterious Handle"));
                player.sendSystemMessage(Component.literal("EPIC DROP! Mysterious Handle"));
            });
            context.waitTicks(5);
            context.runOnClient(mc -> {
                List<?> rewards = (List<?>) field(LootAlerts.class, "recent");
                require(rewards.size() == 1, "debug and announcement counted as separate notifications");
                require(field(rewards.getFirst(), "tier").equals("EPIC"), "announcement did not enrich the debug reward");
                require((boolean) field(rewards.getFirst(), "alerted"), "named reward never alerted");
                // A late, suppressed server activation must not lose ownership of our
                // still-playing model, or switching the feature off cannot dismiss it.
                mc.gameRenderer.displayItemActivation(named(Items.STICK, "Mysterious Handle"));
                require(activation(mc).is(Items.STICK), "late Replace activation lost its model");
                LootAlerts.module().setEnabled().accept(false);
                require(!popup() && activation(mc).isEmpty(), "disable left our popup or item animation behind");
                LootAlerts.module().setEnabled().accept(true);
            });

            // Regression: the user's 200m floor must not be bypassed by Pop up from Rare.
            context.runOnClient(mc -> {
                reset(); text("Alert above", "200m"); choice("Also alert from", "RNGesus");
                choice("Pop up from", "Rare"); choice("Server's pop-up", "Keep");
                require(NpcPrices.setCustom("Summoning Eye", 1_000_000), "could not set below-floor price fixture");
                require(NpcPrices.setCustom("Golden Eye", 300_000_000), "could not set above-floor price fixture");
            });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("RARE DROP! (Summoning Eye)")));
            context.waitTicks(5);
            context.runOnClient(mc -> {
                require(!popup() && activation(mc).isEmpty(), "Rare popup tier bypassed the 200m value filter");
                List<?> rewards = (List<?>) field(LootAlerts.class, "recent");
                require(rewards.size() == 1 && !(boolean) field(rewards.getFirst(), "alerted"), "below-floor eye produced alert effects");
                choice("Server's pop-up", "Replace");
                mc.gameRenderer.displayItemActivation(named(Items.ENDER_EYE, "Summoning Eye"));
                mc.gui.setTitle(serverTitle("RARE DROP"));
                require(!popup() && activation(mc).isEmpty(), "server Replace resurrected a below-floor eye");
            });
            world.getServer().runOnServer(server -> server.getPlayerList().getPlayers().getFirst()
                    .sendSystemMessage(Component.literal("EPIC DROP! Golden Eye")));
            context.waitTicks(5);
            context.runOnClient(mc -> {
                require(popup(), "above-floor reward stopped producing popups");
                List<?> rewards = (List<?>) field(LootAlerts.class, "recent");
                require((boolean) field(rewards.getLast(), "alerted"), "above-floor reward stopped alerting");
                reset(); text("Alert above", ""); choice("Also alert from", "Epic"); choice("Pop up from", "Epic");
                NpcPrices.clearCustom("Summoning Eye"); NpcPrices.clearCustom("Golden Eye");
            });

            // Exercise the actual public browser/settings surface and text editor.
            context.runOnClient(mc -> {
                mc.setScreen(new EndsightScreen("Endsight", EndsightClient.registry()));
                set(EndsightScreen.class, "category", "Alerts");
                set(EndsightScreen.class, "expandedId", "dragon.loot");
                set(EndsightScreen.class, "query", "Drop Alerts");
                set(EndsightScreen.class, "scroll", 0);
            });
            context.waitTicks(4);
            context.takeScreenshot("drop-alerts-settings");
            // The drop picker: search a pet, mark it Never, and see it read back.
            context.runOnClient(mc -> {
                mc.setScreen(new DropPickerScreen(null));
                ((net.minecraft.client.gui.components.EditBox) field(mc.screen, "search")).setValue("ender");
            });
            context.waitTicks(3);
            context.runOnClient(mc -> {
                LootAlerts.never(DropAlertRules.with(LootAlerts.never(), "Enderman (pet)", true));
                LootAlerts.always(DropAlertRules.with(LootAlerts.always(), "Ender Dragon (pet)", true));
            });
            context.waitTicks(3);
            context.takeScreenshot("drop-alerts-picker");
            context.runOnClient(mc -> { LootAlerts.never(""); LootAlerts.always(""); });
            context.runOnClient(mc -> mc.setScreen(new com.endsight.ui.SettingsScreen(null, "Endsight", LootAlerts.module())));
            context.waitTicks(3);
            context.runOnClient(mc -> {
                List<?> rows = (List<?>) field(mc.screen, "rows");
                Object row = rows.getFirst();
                double x = (int) field(row, "x") + (int) field(row, "w") - 10;
                double y = (int) field(row, "y") + (int) field(row, "h") / 2.0;
                mc.screen.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y,
                        new net.minecraft.client.input.MouseButtonInfo(0, 0)), false);
                require(mc.screen.getClass().getSimpleName().equals("TextSettingScreen"), "text setting did not open an editor");
                ((net.minecraft.client.gui.components.EditBox) field(mc.screen, "input")).setValue("nonsense");
                mc.screen.keyPressed(new net.minecraft.client.input.KeyEvent(257, 0, 0));
                require(mc.screen.getClass().getSimpleName().equals("TextSettingScreen"), "invalid threshold was saved");
                ((net.minecraft.client.gui.components.EditBox) field(mc.screen, "input")).setValue("42m");
            });
            context.waitTicks(3);
            context.takeScreenshot("drop-alerts-text-editor");
            context.runOnClient(mc -> {
                mc.screen.keyPressed(new net.minecraft.client.input.KeyEvent(257, 0, 0));
                require(((Setting.Text) setting("Alert above")).get().get().equals("42m"), "editor did not save the filter");
                com.endsight.Config.save(EndsightClient.registry()); text("Alert above", "1m");
                com.endsight.Config.load(EndsightClient.registry());
                require(((Setting.Text) setting("Alert above")).get().get().equals("42m"), "text filter did not survive config reload");
            });
            context.runOnClient(mc -> { mc.setScreen(null); reset(); });
            // Each big-drop scene, recorded as a clip: the pop-up's clock steps 50 ms per game
            // tick, so frames are even however slow a screenshot is, and the item model (which
            // runs on ticks) stays in step. The items are
            // what Dragsim really sends: vanilla bases, glinting, with no pack texture.
            Object[][] scenes = {
                    {"LEGENDARY", "Necron's Handle", 0xFFAA00, Items.STICK, true, "necron"},
                    {"LEGENDARY", "Phoenix", 0xFFAA00, Items.FIRE_CHARGE, false, "phoenix"},
                    {"RNGESUS", "Golden Egg", 0xFFAA00, Items.DRAGON_EGG, true, "golden-egg"},
                    {"CRAZY RARE", "Void Core", 0xFF55FF, Items.HEART_OF_THE_SEA, true, "void-core"},
                    {"LEGENDARY", "Warden Heart", 0xFFAA00, Items.SCULK_CATALYST, true, "warden-heart"},
                    {"LEGENDARY", "Warden Core", 0xFFAA00, Items.ECHO_SHARD, true, "warden-core"},
                    {"LEGENDARY", "Warden Heart", 0xFFAA00, Items.SCULK_CATALYST, true, "warden-meter"},
                    {"LEGENDARY", "Warden Heart", 0xFFAA00, Items.SCULK_CATALYST, true, "warden-cache"},
                    {"LEGENDARY", "Judgement Core", 0xFFAA00, Items.END_CRYSTAL, true, "judgement-core"},
                    {"RNGESUS", "Frozen Core", 0xFFAA00, Items.HEART_OF_THE_SEA, true, "frozen-core"},
                    {"RNGESUS", "Frozen Core", 0xFFAA00, Items.HEART_OF_THE_SEA, true, "frozen-geode"},
                    {"RNGESUS", "Frozen Core", 0xFFAA00, Items.HEART_OF_THE_SEA, true, "frozen-aurora"},
                    {"LEGENDARY", "Summoning Eye", 0xFFAA00, Items.ENDER_EYE, false, "legendary"}};
            long[] fake = {0};
            // run/drop-alerts-test/scenes.txt, when present, names the clips to record (one per
            // line), so reworking one scene does not re-record all nine.
            java.nio.file.Path only = java.nio.file.Path.of("scenes.txt");
            java.util.Set<String> wanted = new java.util.HashSet<>();
            try { if (java.nio.file.Files.exists(only)) wanted.addAll(java.nio.file.Files.readAllLines(only).stream().map(String::trim).filter(x -> !x.isEmpty()).toList()); }
            catch (java.io.IOException e) { throw new AssertionError(e); }
            for (Object[] s : scenes) {
                if (!wanted.isEmpty() && !wanted.contains((String) s[5])) continue;
                context.runOnClient(mc -> {
                    mc.gui.getChat().clearMessages(false); mc.getToastManager().clear();
                    mc.gameRenderer.screenEffectRenderer.resetItemActivation();
                    fake[0] = 1_000_000; DropAlertVisuals.clock = () -> fake[0];
                    DropAlertVisuals.popup((String) s[0], (String) s[1], (int) s[2], DropAlertRules.rank((String) s[0]) == 4);
                    // The test Warden Heart scenes play on the same item; the preview switches them on.
                    if (s[5].equals("warden-meter")) DropAlertVisuals.revPreview(2);
                    if (s[5].equals("frozen-core")) {
                        // The real Wise Dragon armor, as the game would have it.
                        @SuppressWarnings("unchecked")
                        var icons = (java.util.Map<String, ItemStack>) field(com.endsight.storage.Recipes.class, "ICONS");
                        for (String n : List.of("Wise Dragon Helmet", "Wise Dragon Chestplate", "Wise Dragon Leggings", "Wise Dragon Boots")) {
                            ItemStack real = cached(n);
                            if (real != null) icons.put(n, real);
                        }
                    }
                    if (((String) s[5]).startsWith("frozen-") && !s[5].equals("frozen-core")) {
                        DropAlertVisuals.frostAlt = s[5].equals("frozen-aurora") ? 1 : 0;
                        DropAlertVisuals.frostDragonPreview();
                    }
                    if (s[5].equals("warden-cache")) {
                        DropAlertVisuals.revPreview(3);
                        // The real Crypt Cache and Revenant drops from his item cache, as the
                        // game would have them; the test world has never seen any.
                        @SuppressWarnings("unchecked")
                        var icons = (java.util.Map<String, ItemStack>) field(com.endsight.storage.Recipes.class, "ICONS");
                        for (String n : List.of("Crypt Cache", "Revenant Viscera", "Undead Catalyst", "Zombie Talisman", "Rose of Lies",
                                "Beheaded Horror", "Revenant Catalyst", "Soulflow Pile", "Golden Ghoul Talisman", "Scythe Blade",
                                "Flesh Fang", "Shard of the Shredded")) {
                            ItemStack real = cached(n);
                            if (real != null) icons.put(n, real);
                        }
                    }
                    DropAlertVisuals.flash((int) s[2], DropAlertRules.rank((String) s[0]) == 4);
                    ItemStack stack = cached((String) s[1]);
                    // The item cache keeps recipe copies, which lack the model the server puts on
                    // the dropped stack; with Dragsim's pack in resourcepacks/ this is how it looks.
                    if (stack != null && s[1].equals("Frozen Core"))
                        stack.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("dragsim", "f1/frozen_core"));
                    if (stack == null) {
                        stack = named((net.minecraft.world.item.Item) s[3], (String) s[1]);
                        if ((boolean) s[4]) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                    }
                    // Through LootAlerts' own path: Replace mode blocks activations it did not start.
                    try { var m = LootAlerts.class.getDeclaredMethod("activate", ItemStack.class); m.setAccessible(true); m.invoke(null, stack); }
                    catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                });
                var theme = DropScene.pick((String) s[1]);
                int frames = (s[5].equals("golden-egg") ? EggScene.LENGTH : s[5].equals("warden-core") ? CoreScene.LENGTH : s[5].equals("frozen-core") ? FrostScene.LENGTH : s[5].equals("frozen-geode") ? GeodeScene.LENGTH : s[5].equals("frozen-aurora") ? AuroraScene.LENGTH
                        : ((String) s[5]).startsWith("warden-") && !s[5].equals("warden-heart")
                        ? RevScene.length() : theme == null ? 3_500 : DropScene.length(theme)) / 50;
                for (int f = 0; f < frames; f++) {
                    context.waitTick();
                    context.runOnClient(mc -> fake[0] += 50);
                    context.takeScreenshot("clip-" + s[5] + "-" + String.format("%03d", f));
                }
            }
            context.runOnClient(mc -> DropAlertVisuals.clock = System::currentTimeMillis);
            // /droppreview: the command is registered, and a pet name plays as an RNGesus pet drop.
            context.runOnClient(mc -> {
                var dispatcher = net.fabricmc.fabric.api.client.command.v2.ClientCommands.getActiveDispatcher();
                require(dispatcher != null && dispatcher.getRoot().getChild("droppreview") != null, "droppreview not registered");
                try {
                    var named = LootAlerts.class.getDeclaredMethod("named", String.class); named.setAccessible(true);
                    Object pet = named.invoke(null, "Enderman (pet)");
                    require(pet.toString().contains("RNGESUS") && pet.toString().contains("[Lvl 1] Enderman"), "pet preview not an RNGesus pet drop: " + pet);
                    var play = LootAlerts.class.getDeclaredMethod("preview", pet.getClass()); play.setAccessible(true);
                    play.invoke(null, pet);
                } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                require(popup(), "droppreview did not show a pop-up");
                DropAlertVisuals.clear();
            });
            // Frame cost. The test client draws one frame a tick, so wall time says nothing; this
            // calls the game's own render 120 times back to back, idle and mid-scene, and times
            // it. The first strip-built edge cost real frame rate; this keeps that measured.
            context.runOnClient(mc -> { DropAlertVisuals.clear(); mc.gameRenderer.screenEffectRenderer.resetItemActivation(); });
            context.waitTicks(10);
            StringBuilder cost = new StringBuilder("Drop scene frame cost (ms/frame):");
            context.runOnClient(mc -> cost.append(" idle ").append(frameMs(mc)));
            for (Object[] s : scenes) {
                context.runOnClient(mc -> {
                    long[] at = {1_000_000};
                    DropAlertVisuals.clock = () -> at[0];
                    DropAlertVisuals.popup((String) s[0], (String) s[1], (int) s[2], DropAlertRules.rank((String) s[0]) == 4);
                    try { var m = LootAlerts.class.getDeclaredMethod("activate", ItemStack.class); m.setAccessible(true);
                        m.invoke(null, named((net.minecraft.world.item.Item) s[3], (String) s[1])); }
                    catch (ReflectiveOperationException e) { throw new AssertionError(e); }
                    // Measured at the busiest moment: mid-scene for the first scenes, just after
                    // the hit for the later ones, where the burst and the afterglow overlap.
                    var theme = DropScene.pick((String) s[1]);
                    at[0] += theme == null ? 1_800 : Math.max(1_800, DropScene.hit(theme) + 300);
                    cost.append(", ").append(s[5]).append(' ').append(frameMs(mc));
                    DropAlertVisuals.clock = System::currentTimeMillis;
                    DropAlertVisuals.clear();
                });
            }
            context.runOnClient(mc -> System.out.println(cost));
            context.runOnClient(mc -> { DropAlertVisuals.clear(); mc.gameRenderer.screenEffectRenderer.resetItemActivation(); });
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2); mc.resizeGui();
                mc.gui.getChat().clearMessages(false); mc.getToastManager().clear();
                set(LootAlerts.class, "previewDrop", "RNGesus");
                LootAlerts.preview();
            });
            context.waitTicks(5);
            context.takeScreenshot("drop-alerts-preview-small");
            context.runOnClient(mc -> { reset(); mc.gameRenderer.screenEffectRenderer.resetItemActivation(); });
            System.out.println("Drop Alerts native client: " + checks + " checks passed");
        }
    }

    /**
     * The real item, as Dragsim sent it, from a local Prism instance's item cache, so the
     * screenshots show the true models. Null when there is no such cache, and the vanilla
     * stand-in is used instead.
     */
    private static ItemStack cached(String name) {
        java.nio.file.Path f = java.nio.file.Path.of(System.getenv("APPDATA"), "PrismLauncher", "instances", "Fabulously Optimized",
                "minecraft", "config", "endsight", "recipes-items.nbt");
        Minecraft mc = Minecraft.getInstance();
        if (!java.nio.file.Files.exists(f) || mc.level == null) return null;
        try {
            var root = net.minecraft.nbt.NbtIo.readCompressed(f, net.minecraft.nbt.NbtAccounter.create(16L * 1024 * 1024));
            var ops = net.minecraft.resources.RegistryOps.create(net.minecraft.nbt.NbtOps.INSTANCE, mc.level.registryAccess());
            for (var tag : root.getListOrEmpty("icons")) {
                ItemStack s = ItemStack.OPTIONAL_CODEC.parse(ops, tag).result().orElse(ItemStack.EMPTY);
                String n = DropAlertRules.clean(s.getHoverName().getString()).replaceAll("\\[lvl \\d+\\] ", "");
                if (!s.isEmpty() && n.equals(DropAlertRules.clean(name))) return s;
            }
        } catch (java.io.IOException e) { return null; }
        return null;
    }

    private static String frameMs(Minecraft mc) {
        for (int i = 0; i < 20; i++) mc.gameRenderer.render(mc.getDeltaTracker(), true);
        long t = System.nanoTime();
        for (int i = 0; i < 120; i++) mc.gameRenderer.render(mc.getDeltaTracker(), true);
        return String.format(java.util.Locale.ROOT, "%.2f", (System.nanoTime() - t) / 120 / 1e6);
    }

    private static void reset() {
        LootAlerts.module().setEnabled().accept(false); LootAlerts.module().setEnabled().accept(true);
        text("Never alert for", ""); text("Always alert for", ""); toggle("Pop-up", true);
        Minecraft.getInstance().gameRenderer.screenEffectRenderer.resetItemActivation();
        Minecraft.getInstance().gui.setTitle(Component.empty());
    }
    private static ItemStack named(net.minecraft.world.item.Item item, String name) {
        ItemStack stack = new ItemStack(item); stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(new CompoundTag())); return stack;
    }
    private static Component serverTitle(String text) {
        return Component.literal(text).withStyle(style -> style.withFont(new FontDescription.Resource(Identifier.parse("dragsim:rare_drop"))));
    }
    private static void text(String label, String value) { ((Setting.Text) setting(label)).set().accept(value); }
    private static void choice(String label, String value) { ((Setting.Choice) setting(label)).set().accept(value); }
    private static void toggle(String label, boolean value) { ((Setting.Toggle) setting(label)).set().accept(value); }
    private static Setting setting(String label) { return LootAlerts.module().settings().stream().filter(s -> s.label().equals(label)).findFirst().orElseThrow(); }
    private static Object current() { return field(LootAlerts.class, "current"); }
    private static boolean popup() { return (long) field(DropAlertVisuals.class, "popupUntil") > System.currentTimeMillis(); }
    private static String title(Minecraft mc) { Component value = (Component) field(mc.gui, "title"); return value == null ? "" : value.getString(); }
    private static ItemStack activation(Minecraft mc) {
        ItemStack item = (ItemStack) field(mc.gameRenderer.screenEffectRenderer, "itemActivationItem");
        return item == null ? ItemStack.EMPTY : item;
    }
    private static Object field(Object owner, String name) {
        try {
            var field = (owner instanceof Class<?> type ? type : owner.getClass()).getDeclaredField(name);
            field.setAccessible(true); return field.get(owner instanceof Class<?> ? null : owner);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void set(Class<?> owner, String name, Object value) {
        try { var field = owner.getDeclaredField(name); field.setAccessible(true); field.set(null, value); }
        catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void require(boolean value, String why) { checks++; if (!value) throw new AssertionError(why); }
}
