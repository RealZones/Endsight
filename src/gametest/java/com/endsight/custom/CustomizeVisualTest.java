package com.endsight.custom;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * The customizer at a 1920x1009 window, GUI 2: the Item tab untouched and edited, the
 * Dyes tab, then the hotbar and a worn set to prove the edits reach the game's own drawing.
 */
public final class CustomizeVisualTest implements FabricClientGameTest {
    private static final String ITEM = "minecraft:leather_chestplate[custom_name='§6Renowned Sorrow Chestplate',"
            + "lore=['§7Health: §a+260','§7Defense: §a+120','','§9Growth VII','§9Protection VI','§9Rejuvenate V','§d§lWisdom V',"
            + "'','§6§lLEGENDARY CHESTPLATE'],"
            + "custom_data={extra:{item_uuid:{uuid:\"af9a6c61-34df-426f-9a92-c16ae6421275\"}},item_data:{item_name:\"Sorrow Chestplate\"}},"
            + "dyed_color=1314226,enchantment_glint_override=true]";

    @Override
    public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1920, 1009);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set noon");
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
            });
            context.waitTicks(40);
            world.getServer().runCommand("give @a " + ITEM);
            world.getServer().runCommand("give @a minecraft:diamond_sword");
            world.getServer().runCommand("give @a minecraft:golden_sword[enchantment_glint_override=true]");
            world.getServer().runCommand("give @a minecraft:iron_sword[enchantment_glint_override=true]");
            context.waitTicks(10);

            context.runOnClient(mc -> mc.setScreen(new CustomizeScreen(null, held(mc))));
            context.waitTicks(20);
            context.takeScreenshot("customize-untouched");

            // A saved dye on the leather, a typed colour on the glint, and a name.
            context.runOnClient(mc -> {
                Customize.Style s = Customize.edit(held(mc));
                s.dyeId = dye("Sunset").id;
                s.glintColour = 0xFF55FFFF;
                s.name = "&zSorrow &b&lChestplate";
                Customize.changed();
                mc.setScreen(new CustomizeScreen(null, held(mc)));
            });
            context.waitTicks(20);
            context.takeScreenshot("customize-edited");

            context.runOnClient(mc -> ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.DYES));
            context.waitTicks(20);
            context.takeScreenshot("customize-dyes");

            // The nick: the Name tab empty, then set, then the menu badge and chat drawing it.
            context.runOnClient(mc -> CustomizeScreen.openName(null));
            context.waitTicks(20);
            context.takeScreenshot("nick-empty");
            context.runOnClient(mc -> {
                Nick.text("Fear");
                Nick.on(true);
                Nick.SAVED.clear();
                Nick.flow().load(Flow.PRESETS.get(0).flow());
                Nick.saveColours();
                Nick.flow().load(Flow.PRESETS.get(Flow.PRESETS.size() - 1).flow());
                Nick.saveColours();
                Nick.bold = true;
                Nick.selfTag = true;
                CustomizeScreen.openName(null);
            });
            context.waitTicks(20);
            context.takeScreenshot("nick-set");
            String me = context.computeOnClient(mc -> Nick.me());
            world.getServer().runCommand("tellraw @a [{\"text\":\"[MVP+] \",\"color\":\"aqua\"},{\"text\":\"" + me + "\",\"color\":\"aqua\"},{\"text\":\": hello " + me + "s and " + me + "\",\"color\":\"white\"}]");
            context.runOnClient(mc -> mc.setScreen(new com.endsight.ui.EndsightScreen("Endsight", com.endsight.EndsightClient.registry())));
            context.waitTicks(20);
            context.takeScreenshot("nick-menu-badge");
            context.runOnClient(mc -> mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen("", false)));
            context.waitTicks(10);
            context.takeScreenshot("nick-chat");
            context.runOnClient(mc -> {
                mc.setScreen(null);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            context.waitTicks(10);
            context.takeScreenshot("nick-f5-tag");
            context.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                Nick.on(false);
                Nick.selfTag = false;
                Nick.SAVED.clear();
                Nick.save();
            });

            // Editing the dye restyles the item wearing it: no per-item copy any more.
            context.runOnClient(mc -> {
                Dyes.Dye d = dye("Sunset");
                d.flow.stops.set(0, 0xFF00FF00);
                Customize.changed();
                if (Customize.style(held(mc)).dyeFlow().stops.get(0) != 0xFF00FF00) throw new AssertionError("linked");
                d.flow.stops.set(0, 0xFFFFD36E);
                Customize.changed();
            });

            context.runOnClient(mc -> {
                mc.setScreen(null);
                Customize.Style s = Customize.edit(held(mc));
                s.dyeId = null;
                s.dye = 0xFF1E3A8A;
                Customize.changed();
            });
            context.waitTicks(15);
            context.takeScreenshot("customize-hotbar");

            // A look swap on the sword, through the same path the hotbar draws.
            context.runOnClient(mc -> {
                ItemStack sword = mc.player.getInventory().getItem(1);
                Customize.edit(sword).look = new Looks.Look("skyblock:CLOVER_HELMET", "Clover Helmet", Looks.Source.HELMETS,
                        "minecraft:player_head", null, CLOVER, null);
                Customize.changed();
                mc.player.getInventory().setSelectedSlot(1);
            });
            context.waitTicks(15);
            context.takeScreenshot("customize-look");
            context.runOnClient(mc -> {
                Customize.edit(mc.player.getInventory().getItem(1)).look = null;
                Customize.changed();
            });
            // Worn, on the player: a set with the glint colour on the chest and leggings only.
            for (String[] piece : new String[][]{{"head", "helmet"}, {"chest", "chestplate"}, {"legs", "leggings"}, {"feet", "boots"}})
                world.getServer().runCommand("item replace entity @a armor." + piece[0] + " with minecraft:leather_" + piece[1]
                        + "[dyed_color=1314226," + (piece[0].equals("feet") ? "enchantment_glint_override=true," : "") + "custom_data={item_data:{item_name:\"Worn " + piece[1] + "\",uuid:\"0-" + piece[1] + "\"}}]");
            context.waitTicks(10);
            // One dye over the set, boots to helmet.
            context.runOnClient(mc -> {
                Dyes.Dye d = dye("Sunset");
                d.flow.spread = 1;
                for (var e : new net.minecraft.world.entity.EquipmentSlot[]{net.minecraft.world.entity.EquipmentSlot.HEAD,
                        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET})
                    Customize.edit(mc.player.getItemBySlot(e)).dyeId = d.id;
                Customize.changed();
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            });
            context.waitTicks(20);
            context.takeScreenshot("customize-flow-worn");
            context.runOnClient(mc -> {
                mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                mc.setScreen(new CustomizeScreen(null, mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST)));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.ITEM);
            });
            context.waitTicks(20);
            context.takeScreenshot("customize-worn-item-tab");
            context.runOnClient(mc -> {
                CustomizeScreen screen = (CustomizeScreen) mc.screen;
                screen.tab(CustomizeScreen.Tab.DYES);
                screen.select(dye("Sunset"));
            });
            context.waitTicks(30);
            context.takeScreenshot("customize-dyes-set");
            // Skins, with a trim on the chestplate.
            context.runOnClient(mc -> {
                Customize.Style s = Customize.edit(mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST));
                s.trimPattern = "minecraft:silence";
                s.trimMaterial = "minecraft:gold";
                Customize.changed();
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.SKINS);
            });
            context.waitTicks(60);
            context.takeScreenshot("customize-skins");
            context.runOnClient(mc -> mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent('c')));
            context.runOnClient(mc -> mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent('l')));
            context.runOnClient(mc -> mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent('o')));
            context.waitTicks(40);
            context.takeScreenshot("customize-skins-search");
            // A Dragsim drill: its Furfsim colours, the Crimson one picked.
            world.getServer().runCommand("give @a minecraft:prismarine_shard[custom_name='§5Void Drill',custom_data={item_data:{item_id:\"void_drill\",uuid:\"drill-1\"}}]");
            context.waitTicks(10);
            context.runOnClient(mc -> {
                ItemStack drill = null;
                for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PRISMARINE_SHARD)) drill = mc.player.getInventory().getItem(i);
                mc.setScreen(new CustomizeScreen(null, drill));
                CustomizeScreen screen = (CustomizeScreen) mc.screen;
                screen.tab(CustomizeScreen.Tab.SKINS);
                screen.show(false);
            });
            context.waitTicks(40);
            context.takeScreenshot("customize-drill-colours");
            context.runOnClient(mc -> ((CustomizeScreen) mc.screen).show(false));
            context.waitTicks(20);
            context.takeScreenshot("customize-drill-all");
            // Repaint: the drill's texture recoloured red on the Item tab, then in the hotbar after Done.
            context.runOnClient(mc -> {
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.ITEM);
                ((CustomizeScreen) mc.screen).repaintForTest(0xFFE02020);
            });
            context.waitTicks(20);
            context.takeScreenshot("customize-paint-editor");
            context.runOnClient(mc -> {
                mc.setScreen(null);
                for (int i = 0; i < 9; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PRISMARINE_SHARD)) mc.player.getInventory().setSelectedSlot(i);
            });
            context.waitTicks(120);
            context.runOnClient(mc -> {
                ItemStack drill = mc.player.getMainHandItem();
                Customize.Style st = Customize.style(drill);
                if (st == null || st.paint == null) throw new AssertionError("paint not saved");
                System.out.println("PAINT " + st.paint);
            });
            context.takeScreenshot("customize-paint-hotbar");
            // A Skyblock head on the worn leather helmet: the Skins tab on Skyblock, worn on the stage.
            context.runOnClient(mc -> {
                ItemStack helmet = mc.player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
                Customize.edit(helmet).look = new Looks.Look("skyblock:CLOVER_HELMET", "Clover Helmet", Looks.Source.HELMETS,
                        "minecraft:player_head", null, CLOVER, null);
                Customize.changed();
                mc.setScreen(new CustomizeScreen(null, helmet));
                CustomizeScreen screen = (CustomizeScreen) mc.screen;
                screen.tab(CustomizeScreen.Tab.SKINS);
                screen.show(true);
            });
            context.waitTicks(80);
            context.takeScreenshot("customize-skins-skyblock");
            // A real head item: the long list, so the filters show.
            world.getServer().runCommand("give @a minecraft:player_head[custom_name='§dNecrotic Storm Helmet',custom_data={item_data:{item_id:\"maxor_helmet\",uuid:\"head-1\"}}]");
            context.waitTicks(10);
            context.runOnClient(mc -> {
                ItemStack head = null;
                for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PLAYER_HEAD)) head = mc.player.getInventory().getItem(i);
                mc.setScreen(new CustomizeScreen(null, head));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.SKINS);
            });
            context.waitTicks(60);
            context.takeScreenshot("customize-head-filters");
            // An animated Skyblock skin with variants: the picker replaces Trim on a head.
            context.waitTicks(200);
            context.runOnClient(mc -> {
                ItemStack head = null;
                for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PLAYER_HEAD)) head = mc.player.getInventory().getItem(i);
                java.util.List<Looks.Look> found = null;
                for (Looks.Look l : Looks.forItem(head).list(null)) {
                    var v = SkullAnims.variants(l.skin() == null ? "" : l.skin());
                    if (v.size() > 10 && v.get(0).name().startsWith("Sorrow")) { found = v; break; }
                }
                if (found == null) throw new AssertionError("no skin with variants loaded");
                Customize.edit(head).look = found.get(0);
                Customize.changed();
                System.out.println("VARIANTS " + found.size() + " " + found.get(0).name() + " animated=" + SkullAnims.animated(found.get(0).skin()));
                mc.setScreen(new CustomizeScreen(null, head));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.SKINS);
            });
            context.waitTicks(60);
            context.takeScreenshot("customize-variants");
            for (char ch : "knight".toCharArray())
                context.runOnClient(mc -> mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent(ch)));
            context.waitTicks(40);
            context.takeScreenshot("customize-skins-knight");
            context.runOnClient(mc -> {
                ItemStack head = null;
                for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PLAYER_HEAD)) head = mc.player.getInventory().getItem(i);
                mc.setScreen(new CustomizeScreen(null, head));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.SKINS);
            });
            for (char ch : "terror".toCharArray())
                context.runOnClient(mc -> mc.screen.charTyped(new net.minecraft.client.input.CharacterEvent(ch)));
            context.waitTicks(40);
            context.takeScreenshot("customize-skins-terror");
            // Every skin that says it has variants offers that many in the picker.
            context.runOnClient(mc -> {
                Object[] wants = {"BIOHAZARD_CONTROL", 21, "BLAZING_CRIMSON", 19, "CADUCEUS_MENDING_CROWN", 5, "CHAOS_TERROR", 20, "CORRUPT_WITHER_GOGGLES", 10, "CRIMSON_SPOOKY", 21, "CROWN_OF_AVARICE_ROYAL", 21, "DOUBLE_GUMBALL_FLUX", 16, "DOUBLE_ICE_CREAM_FLUX", 12, "DOUBLE_PHONE_BOOTH_FLUX", 18, "DRAGON_WYVERN", 21, "FERMENTO_ULTIMATE", 117, "FINAL_DESTINATION_ATLAS", 21, "GARDEN_WARRIOR_FERMENTO", 20, "GLACIAL_DIVAN", 20, "GLOSSY_MINERAL_SLIMEY", 21, "GREAT_SHARK_MAGMA_LORD", 14, "HELIANTHUS_FLORAL", 20, "HELIX_ELVEN", 306, "KITSUNE_TIKI_MASK", 19, "MAGMA_LORD_RAGNAROK", 15, "NECRON_DIAMOND_KNIGHT", 15, "PALADIN_MINERAL", 20, "PERFECT_PALADIN", 20, "PRECURSOR_EYE_OCULUS", 19, "PRIMORDIAL_HUNTER", 21, "SENTINEL_WARDEN", 8, "SHARK_SCALE_HOODIE_FOX", 20, "SHARK_SCALE_HOODIE_PENGUIN", 20, "SHARK_SCALE_HOODIE_SEAL", 20, "SORROW_SAMURAI", 18, "THERMAL_THERMODYNAMIC", 19, "WARDEN_SPARTAN", 320, "WISP_SPIRIT", 21, "WITHER_AWAKENED", 22};
                StringBuilder report = new StringBuilder();
                int bad = 0;
                for (int i = 0; i < wants.length; i += 2) {
                    String id = (String) wants[i];
                    int want = (Integer) wants[i + 1];
                    String leader = SkullAnims.leaderFor(id);
                    int have = leader == null ? 0 : SkullAnims.variants(SkullAnims.firstTexture(leader)).size();
                    // Grand Royal's Beach variant has no texture recorded anywhere (its wiki entry is blank).
                    if (id.equals("CROWN_OF_AVARICE_ROYAL") && have == want - 1) continue;
                    if (have < want) { bad++; report.append(id).append(' ').append(have).append('/').append(want).append("; "); }
                }
                System.out.println("VARIANT COUNTS short=" + bad + " " + report);
                if (bad > 0) throw new AssertionError("skins short of their variants: " + report);
                // Chaos Terror on the head item, its 20 variants in the picker.
                ItemStack head = null;
                for (int i = 0; i < 36; i++) if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.PLAYER_HEAD)) head = mc.player.getInventory().getItem(i);
                var chaos = SkullAnims.variants(SkullAnims.firstTexture(SkullAnims.leaderFor("CHAOS_TERROR")));
                Customize.edit(head).look = chaos.get(4);
                Customize.changed();
                mc.setScreen(new CustomizeScreen(null, head));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.SKINS);
            });
            context.waitTicks(200);
            context.takeScreenshot("customize-chaos-terror");
            context.runOnClient(mc -> ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.DYES));
            context.waitTicks(10);
            context.runOnClient(mc -> mc.screen.mouseScrolled(400, 700, 0, -30));
            context.waitTicks(20);
            context.takeScreenshot("customize-dragsim-dyes");
            // The eyedropper: click the helmet on the preview, a stop with its colour is added.
            context.runOnClient(mc -> {
                Dyes.Dye mine = Dyes.add("Picked", Flow.of(6f, true, 0xFFFFFF));
                ((CustomizeScreen) mc.screen).select(mine);
            });
            context.waitTicks(10);
            context.getInput().setCursorPos(532, 222);
            context.waitTicks(5);
            click(context, 266, 111, 0);
            context.waitTicks(20);
            context.runOnClient(mc -> {
                Dyes.Dye mine = dye("Picked");
                if (mine.flow.stops.size() != 2) throw new AssertionError("eyedropper: " + mine.flow.stops.size());
                System.out.println("EYEDROPPER " + com.endsight.ui.Setting.Color.hex(mine.flow.stops.get(1)));
            });
            context.takeScreenshot("customize-eyedropper");
            context.runOnClient(mc -> {
                mc.setScreen(null);
                mc.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            });
            context.waitTicks(30);
            context.takeScreenshot("customize-head-worn");
            context.runOnClient(mc -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            // A block swap: amethyst drawn as quartz, in the world and on the Blocks tab.
            world.getServer().runCommand("tp @a 0 -60 0 0 35");
            world.getServer().runCommand("fill -2 -60 3 2 -58 5 minecraft:amethyst_block");
            world.getServer().runCommand("fill 3 -60 3 5 -58 5 minecraft:glass");
            context.runOnClient(mc -> mc.setScreen(null));
            context.waitTicks(30);
            context.takeScreenshot("customize-blocks-before");
            context.runOnClient(mc -> {
                BlockSwaps.add();
                mc.setScreen(new CustomizeScreen(null, held(mc)));
                ((CustomizeScreen) mc.screen).tab(CustomizeScreen.Tab.BLOCKS);
            });
            context.waitTicks(30);
            context.takeScreenshot("customize-blocks");
            context.runOnClient(mc -> mc.setScreen(null));
            context.waitTicks(30);
            context.takeScreenshot("customize-blocks-after");
            context.runOnClient(mc -> { while (!BlockSwaps.all().isEmpty()) BlockSwaps.remove(BlockSwaps.all().get(0)); });
            System.out.println("CUSTOMIZE VISUAL CHECKS DONE");
        }
    }

    private static final String CLOVER = "ewogICJ0aW1lc3RhbXAiIDogMTY1NTk0NjQ0NDIxOCwKICAicHJvZmlsZUlkIiA6ICIyMWUzNjdkNzI1Y2Y0ZTNiYjI2OTJjNGEzMDBhNGRlYiIsCiAgInByb2ZpbGVOYW1lIiA6ICJHZXlzZXJNQyIsCiAgInNpZ25hdHVyZVJlcXVpcmVkIiA6IHRydWUsCiAgInRleHR1cmVzIiA6IHsKICAgICJTS0lOIiA6IHsKICAgICAgInVybCIgOiAiaHR0cDovL3RleHR1cmVzLm1pbmVjcmFmdC5uZXQvdGV4dHVyZS81OTg5NDlmNGQ1NDZiZDUwNDM3NmY3OWY4NDI1YjU3ZWNmNzdiZTY3Mjk3NmVlODJhZWY1Yzg2ZWMwZGI1ZDQ5IiwKICAgICAgIm1ldGFkYXRhIiA6IHsKICAgICAgICAibW9kZWwiIDogInNsaW0iCiAgICAgIH0KICAgIH0KICB9Cn0=";

    private static Dyes.Dye dye(String name) {
        for (Dyes.Dye d : Dyes.all()) if (d.name.equals(name)) return d;
        throw new AssertionError("no dye " + name);
    }

    /** A click at GUI coordinates, through the screen's own input. */
    private static void click(ClientGameTestContext context, int x, int y, int button) {
        context.runOnClient(mc -> {
            var e = new net.minecraft.client.input.MouseButtonEvent(x, y, new net.minecraft.client.input.MouseButtonInfo(button, 0));
            mc.screen.mouseClicked(e, false);
            mc.screen.mouseReleased(e);
        });
    }

    private static ItemStack held(Minecraft mc) {
        return mc.player.getInventory().getItem(0);
    }
}
