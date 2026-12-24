package com.endsight.starfall;

import com.endsight.dragons.DropPricesScreen;
import com.endsight.hud.HudLayout;
import com.endsight.qol.NpcPrices;
import com.endsight.storage.MiningSession;
import com.endsight.storage.PowderTracker;
import com.endsight.ui.Palette;
import com.endsight.ui.Setting;
import com.endsight.ui.Theme;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

public final class StarfallVisualTest implements FabricClientGameTest {
    private static final String START = "§d✦ §7You read the night sky. A constellation of §e4 stars §7falls around you.";
    private static final String[] MOBS = {"Spartoi Hoplite", "Hound of Orion", "Gegenes Earthborn", "Khalkotauros"};
    private static final String[] DROPS = {"Dragon's Tooth", "Starhound Fang", "Earthborn Sinew", "Bronze Horn"};

    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1540, 940);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set midnight");
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
                StarfallTracker.module().setEnabled().accept(true);
                StarfallTracker.prices = "Off";
                StarfallTracker.details = false;
                StarfallTracker.ledger = new StarfallLedger(new StarfallLedger.History());
                mc.setScreen(new StarfallScreen(null));
            });
            shot(context, "empty");
            context.runOnClient(mc -> {
                var chest = new SimpleContainer(54);
                chest.setItem(19, guide(MOBS[0], "No pet needed", 185, DROPS[0], "Aspis of the Sown", 2815));
                chest.setItem(20, guide(MOBS[1], "No pet needed", 162, DROPS[1], "Sirius Collar", 2887));
                chest.setItem(21, guide(MOBS[2], "Common Ladon", 103, DROPS[2], "Gegenes Bracer", 2897));
                chest.setItem(22, guide(MOBS[3], "Common Ladon", 111, DROPS[3], "Colchian Ember", 2889));
                chest.setItem(23, guide("Talos, the Bronze Sentinel", "Uncommon Ladon", 0, "Talos Ichor", "Talos' Nail", 255));
                chest.setItem(24, guide("The Nemean Lion", "Uncommon Ladon", 0, "Nemean Pelt", "Nemean Claw", 255));
                mc.setScreen(new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), chest),
                        mc.player.getInventory(), Component.literal("§0Orion's Starfall")));
            });
            context.waitTicks(10);
            context.runOnClient(mc -> {
                var ledger = StarfallTracker.ledger;
                if (ledger.history.guide.size() != 6) throw new AssertionError("Orion menu did not sync");
                mc.setScreen(null);
                long t = System.currentTimeMillis() - 388_000;
                for (int i = 0; i < 32; i++) {
                    ledger.message("✦ You read the night sky. A constellation of 4 stars falls around you.", t);
                    for (int j = 0; j < 4; j++) {
                        int index = (i * 7 + j * 3) % 4;
                        t += 2850;
                        if (j < 3 && (i + j) % 3 == 0)
                            ledger.message("✦ The star held 1x " + DROPS[(i + j * 2) % 4] + " and 1x Stardust.", t);
                        else ledger.message("✦ The star cracks open: " + MOBS[i % 6 == 0 ? 0 : index] + "!", t);
                    }
                    t += 700;
                }
                for (String item : ledger.session.loot.keySet()) {
                    NpcPrices.track(item);
                    NpcPrices.setCustom(item, 10000L + item.length() * 316L);
                }
                for (String s : List.of(START, "✦ Star 1/4 - 9m away", "✦ The star held 1x Bronze Horn and 1x Stardust.",
                        "§d✦ §7The star cracks open: §aHound of Orion§7!",
                        "✦ DRAGONFALL! The dragon's star shatters over the island: +100 ✯ Magic Find on Starfall drops for 2 minutes."))
                    mc.getChatListener().handleSystemMessage(Component.literal(s), false);
                if (ledger.session.runs != 32 || ledger.session.stars != 130 || ledger.stage != 2
                        || ledger.session.creatures != 97 || StarfallTracker.boostSeconds(System.currentTimeMillis()) == 0)
                    throw new AssertionError("Unexpected chat totals " + ledger.session.creatures);
                mc.gui.getChat().clearMessages(false);
            });
            context.waitTicks(15);
            shot(context, "hud");
            context.setScreen(() -> new ChatScreen("", false));
            context.waitTicks(5);
            int[] point = context.computeOnClient(mc -> HudLayout.bounds("tracker.starfall"));
            if (point == null) throw new AssertionError("Missing chat readout");
            context.getInput().setCursorPos((point[0] + 25) * 2, (point[1] + 6) * 2);
            context.getInput().pressMouse(0);
            context.waitTicks(5);
            context.runOnClient(mc -> {
                if (!(mc.screen instanceof StarfallScreen)) throw new AssertionError("HUD click did not open journal");
            });
            shot(context, "encounters");
            click(context, 125, 140);
            shot(context, "loot");
            click(context, 505, 140);
            context.runOnClient(mc -> {
                if (!(mc.screen instanceof DropPricesScreen)) throw new AssertionError("Missing price editor");
                mc.screen.keyPressed(new KeyEvent(256, 0, 0));
                if (!(mc.screen instanceof StarfallScreen)) throw new AssertionError("Lost journal on return");
            });
            click(context, 210, 140);
            click(context, 55, 186);
            context.runOnClient(mc -> {
                if (!StarfallTracker.ledger.history.pinned.equals("Aspis of the Sown")) throw new AssertionError("Pin failed");
            });
            shot(context, "guarantees");
            click(context, 465, 21);
            context.runOnClient(mc -> {
                Theme.set(Palette.ALL.get(2));
                mc.screen.mouseScrolled(300, 200, 0, -1);
            });
            shot(context, "all-time");
            context.runOnClient(mc -> { Theme.set(Palette.DESK); mc.screen.onClose(); });
            shot(context, "pinned");
            context.runOnClient(mc -> {
                // Focus once ignored this switch unless its details key was held as well.
                if (!com.endsight.hud.HudFocus.enabled || com.endsight.hud.HudFocus.details())
                    throw new AssertionError("Expected Focus with its own details closed");
                int closed = StarfallHud.draw(null, mc.font, 0, 0, false)[1];
                StarfallTracker.details = true;
                if (StarfallHud.draw(null, mc.font, 0, 0, false)[1] <= closed)
                    throw new AssertionError("Details is on but the card shows no runs or pace");
            });
            shot(context, "details");
            context.runOnClient(mc -> StarfallTracker.details = false);
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var level = player.level();
                BlockPos floor = player.blockPosition().below();
                player.connection.teleport(floor.getX() + .5, floor.getY() + 1, floor.getZ() + .5, 0, 8);
                for (int x = -12; x <= 12; x++) for (int z = -1; z < 21; z++) {
                    var pos = floor.offset(x, 0, z);
                    level.setBlockAndUpdate(pos, (x * x + z * z) % 43 == 1
                            ? Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState() : Blocks.END_STONE.defaultBlockState());
                    if (Math.abs(x) >= 9 && z % 7 == 0)
                        for (int y = 1; y <= 8; y++)
                            level.setBlockAndUpdate(pos.above(y), (y == 2 ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN).defaultBlockState());
                }
                BlockPos near = floor.offset(2, 0, 6), far = floor.offset(-4, 0, 15);
                level.setBlockAndUpdate(near, Blocks.GLOWSTONE.defaultBlockState());
                level.setBlockAndUpdate(far, Blocks.GLOWSTONE.defaultBlockState());
                for (int i = 0; i < 2; i++) {
                    var stand = new ArmorStand(level, near.getX() + .5, near.getY() - .3 - .26 * i, near.getZ() + .5);
                    stand.setNoGravity(true);
                    stand.setInvisible(true);
                    stand.setCustomNameVisible(true);
                    stand.setCustomName(Component.literal(i == 0 ? "§d✦ Fallen Star §73/6" : "§7Mine it with your §dOrion pick"));
                    level.addFreshEntity(stand);
                }
                var display = new Display.TextDisplay(EntityType.TEXT_DISPLAY, level);
                display.setPos(far.getX() + .5, far.getY() + 2.1, far.getZ() + .5);
                display.getEntityData().set(Display.TextDisplay.DATA_TEXT_ID,
                        Component.literal("§d✦ Fallen Star §74/4\n§7Mine it with your §dOrion pick"));
                level.addFreshEntity(display);
            });
            context.waitTicks(18);
            context.runOnClient(mc -> {
                var box = mc.player.getBoundingBox().inflate(22);
                var stands = mc.level.getEntitiesOfClass(ArmorStand.class, box);
                var tags = mc.level.getEntitiesOfClass(Display.TextDisplay.class, box);
                if (stands.size() != 2 || tags.size() != 1 || !StarfallTags.replace(tags.getFirst())
                        || stands.stream().anyMatch(s -> !StarfallTags.replace(s)))
                    throw new AssertionError("Missing replacement for a Fallen Star label");
                if (StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Label caused early cue");
            });
            shot(context, "nametags");
            context.runOnClient(mc -> {
                ((Setting.Toggle) setting("Star nametags")).set().accept(false);
                if (mc.level.getEntitiesOfClass(ArmorStand.class, mc.player.getBoundingBox().inflate(22))
                        .stream().anyMatch(StarfallTags::replace)) throw new AssertionError("Disabled tag still suppressed");
                ((Setting.Toggle) setting("Cast now")).set().accept(false);
                mc.gui.setTitle(Component.literal("CONSTELLATION COMPLETE"));
                if (StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Disabled cue fired");
                mc.gui.clearTitles();
                ((Setting.Toggle) setting("Cast now")).set().accept(true);
                if (StarfallTracker.replaceCompletion(Component.literal("Other title"))) throw new AssertionError("Unrelated title swallowed");
            });
            shot(context, "original");
            context.runOnClient(mc -> {
                ((Setting.Toggle) setting("Star nametags")).set().accept(true);
                ((Setting.Slider) setting("Nametag size")).set().accept(160);
            });
            shot(context, "large");
            context.runOnClient(mc -> {
                ((Setting.Slider) setting("Nametag size")).set().accept(100);
                mc.getChatListener().handleSystemMessage(Component.literal("✦ The star held 1x Starhound Fang and 1x Stardust."), false);
                mc.getChatListener().handleSystemMessage(Component.literal("✦ Star 4/4 - 15m away"), false);
                if (StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Fourth hint caused early cue");
                mc.gui.getChat().clearMessages(false);
                mc.gui.setTitle(Component.literal("§d§lCONSTELLATION COMPLETE"));
                mc.gui.setSubtitle(Component.literal("§7Right-click your pick to read the sky again"));
                if (!StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Completion title hook");
                mc.getChatListener().handleSystemMessage(Component.literal("✦ The star cracks open: Spartoi Hoplite!"), false);
                mc.gui.getChat().clearMessages(false);
                if (StarfallTracker.ledger.session.runs != 33) throw new AssertionError("Fourth result missing");
            });
            shot(context, "cast");
            context.runOnClient(mc -> {
                mc.getChatListener().handleSystemMessage(Component.literal(START), false);
                if (StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Recast did not clear cue");
                StarfallTracker.signals.clear();
                mc.getChatListener().handleSystemMessage(Component.literal("✦ Star 4/4 - 8m away"), false);
                mc.getChatListener().handleSystemMessage(Component.literal("✦ The star cracks open: Khalkotauros!"), false);
                if (!StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Fourth result without title");
                mc.gui.setTitle(Component.literal("CONSTELLATION COMPLETE"));
                mc.getChatListener().handleSystemMessage(Component.literal(START), false);
                mc.gui.setTitle(Component.literal("CONSTELLATION COMPLETE"));
                if (StarfallTracker.signals.visible(System.currentTimeMillis())) throw new AssertionError("Delayed title after recast");
                mc.gui.getChat().clearMessages(false);
            });
            context.runOnClient(mc -> mc.getConnection().sendCommand("esstarfall"));
            context.waitTicks(5);
            context.runOnClient(mc -> {
                if (!(mc.screen instanceof StarfallScreen)) throw new AssertionError("Command did not open journal");
            });
            context.getInput().resizeWindow(680, 500);
            context.waitTicks(6);
            shot(context, "compact");
            context.runOnClient(mc -> {
                StarfallTracker.module().setEnabled().accept(false);
                mc.setScreen(null);
                mc.getChatListener().handleSystemMessage(Component.literal(START), false);
                if (StarfallTracker.ledger.length != 0) throw new AssertionError("Disabled tracker counted a start");
                StarfallTracker.module().setEnabled().accept(true);
            });
            miningReadouts(context);
            System.out.println("Starfall native checks passed");
            bossHoldsCue(context);
        }
    }

    /** The order Dragsim sends it in: the boss line, then the title in the same tick, then the refusal if you try. */
    private static void bossHoldsCue(ClientGameTestContext context) {
        context.runOnClient(mc -> {
            StarfallTracker.signals.clear();
            say(mc, START.replace("§e4 stars", "§e6 stars"));
            for (int i = 0; i < 5; i++) say(mc, "✦ The star held 2x Dragon's Tooth and 2x Stardust.");
            say(mc, "✦ Talos, the Bronze Sentinel erupts from the star!");
            mc.gui.setTitle(Component.literal("§d§lCONSTELLATION COMPLETE"));
            cue(false, "a boss from the last star");
            say(mc, "§cDefeat Talos, the Bronze Sentinel before you read the sky again.");
            cue(false, "a refused read");
            say(mc, "✦ You defeated Talos, the Bronze Sentinel!");
            cue(true, "the boss falling");
            say(mc, "§cDefeat Orthrus, the Second Hound before you read the sky again.");
            cue(false, "a refusal with the cue already up");
            mc.gui.setTitle(Component.literal("§d§lCONSTELLATION COMPLETE"));
            cue(false, "the title after a refusal");
            say(mc, "✦ You defeated Orthrus, the Second Hound!");
            cue(true, "the second boss falling");
            mc.gui.getChat().clearMessages(false);
        });
    }

    private static void say(net.minecraft.client.Minecraft mc, String line) {
        mc.getChatListener().handleSystemMessage(Component.literal(line), false);
    }

    private static void cue(boolean wanted, String after) {
        if (StarfallTracker.signals.visible(System.currentTimeMillis()) != wanted)
            throw new AssertionError("Cast now should " + (wanted ? "show" : "stay away") + " after " + after);
    }

    private static void miningReadouts(ClientGameTestContext context) {
        context.getInput().resizeWindow(1540, 940);
        context.runOnClient(mc -> {
            // Both panels must be eligible first. A fresh world normally has no mining time or powder balance.
            try {
                var elapsed = MiningSession.class.getDeclaredField("activeMs");
                elapsed.setAccessible(true);
                elapsed.setLong(null, 184_000L);
                var totals = PowderTracker.class.getDeclaredField("total");
                totals.setAccessible(true);
                java.util.Arrays.fill((long[]) totals.get(null), 1000L);
            } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
            MiningSession.module().setEnabled().accept(true);
            PowderTracker.module().setEnabled().accept(true);
            StarfallTracker.details = true;
            ((Setting.Choice) setting("HUD")).set().accept("On hunt");
            mc.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            mc.getChatListener().handleSystemMessage(Component.literal(
                    "✦ DRAGONFALL! The dragon's star shatters over the island: +100 ✯ Magic Find on Starfall drops for 2 minutes."), false);
            mc.gui.getChat().clearMessages(false);
        });
        com.endsight.hud.HudFocus.enabled = false;
        checkReadouts(context, "boost alone", true, false);
        com.endsight.hud.HudFocus.enabled = true;
        checkReadouts(context, "merged mining", true, false);
        for (String name : List.of("§dStarbreaker Pick", "Refined Huntsman's Starbreaker ✪", "Skybreaker of Orion")) {
            context.runOnClient(mc -> {
                var pick = new ItemStack(Items.DIAMOND_PICKAXE);
                pick.set(DataComponents.CUSTOM_NAME, Component.literal(name));
                mc.player.setItemInHand(InteractionHand.MAIN_HAND, pick);
            });
            checkReadouts(context, name, false, false);
        }
        context.runOnClient(mc -> {
            // Keep a real mining tool in hand to exercise the hunt check independently of the pick name.
            mc.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
            mc.getChatListener().handleSystemMessage(Component.literal(START), false);
            mc.gui.getChat().clearMessages(false);
        });
        checkReadouts(context, "hunting", false, true);
        context.runOnClient(mc -> {
            for (int i = 0; i < 4; i++)
                mc.getChatListener().handleSystemMessage(Component.literal("✦ The star held 1x Stardust."), false);
            if (StarfallTracker.ledger.stage != 4) throw new AssertionError("Missing completion");
            mc.gui.getChat().clearMessages(false);
        });
        checkReadouts(context, "complete", false, true);
        shot(context, "complete");
        context.runOnClient(mc -> StarfallTracker.ledger.last -= 60_001);
        checkReadouts(context, "return to mining", true, false);
        context.runOnClient(mc -> ((Setting.Choice) setting("HUD")).set().accept("Always"));
        checkReadouts(context, "pinned idle HUD", true, true);
        context.runOnClient(mc -> {
            ((Setting.Choice) setting("HUD")).set().accept("On hunt");
            StarfallTracker.details = false;
        });
    }

    private static void checkReadouts(ClientGameTestContext context, String phase, boolean mining, boolean stars) {
        context.waitTicks(3);
        long since = System.currentTimeMillis();
        context.waitTicks(5);
        context.runOnClient(mc -> {
            long window = System.currentTimeMillis() - since;
            if (HudLayout.liveWithin("mining.session", window) != mining
                    || HudLayout.liveWithin("mining.powder", window) != (mining && !com.endsight.hud.HudFocus.enabled)
                    || com.endsight.hud.HudFocus.mergePowder() != (mining && com.endsight.hud.HudFocus.enabled)
                    || HudLayout.liveWithin("tracker.starfall", window) != stars)
                throw new AssertionError("Unexpected HUD during " + phase);
        });
    }

    private static Setting setting(String name) {
        return StarfallTracker.module().settings().stream().filter(s -> s.label().equals(name)).findFirst().orElseThrow();
    }

    private static void shot(ClientGameTestContext context, String name) {
        context.waitTicks(4);
        context.takeScreenshot("starfall-" + name);
    }

    private static void click(ClientGameTestContext context, int x, int y) {
        context.runOnClient(mc -> {
            var s = mc.screen;
            s.mouseClicked(new MouseButtonEvent((s.width - 542) / 2 + x, (s.height - 362) / 2 + y,
                    new MouseButtonInfo(0, 0)), false);
        });
        context.waitTicks(3);
    }

    private static ItemStack guide(String mob, String pet, int kills, String item, String rare, int left) {
        var stack = new ItemStack(Items.SKELETON_SKULL);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(mob));
        var lines = new ArrayList<>(List.of(kills > 0 ? "Starfall Creature" : "Lesser Starfall Boss",
                "Wakes with: " + pet, "Drops: " + item + " x1-1", "Rare: " + rare + (kills > 0 ? " (0.054%)" : " (0.54%)"),
                "Guaranteed within " + left + " kills", "Kills: " + kills));
        if (kills == 0) lines.add("Upgrade Ladon to wake this creature.");
        stack.set(DataComponents.LORE, new ItemLore(lines.stream().<Component>map(Component::literal).toList()));
        return stack;
    }
}
