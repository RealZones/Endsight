package com.endsight.storage;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * The recipe panel beside the inventory, from the bundled list alone - a fresh config, as a
 * new player has it - on All, then the mod's own Dungeons and Rift groups. Run at the real
 * window, 1920x1009 at GUI scale 2.
 */
public final class RecipesVisualTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1920, 1009);
        try (var world = context.worldBuilder().create()) {
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.options.renderDistance().set(2);
                mc.resizeGui();
            });
            context.waitTicks(40);                       // icons load once the level is up
            context.setScreen(() -> new InventoryScreen(net.minecraft.client.Minecraft.getInstance().player));
            context.waitTicks(10);
            for (String c : new String[]{null, "Dungeons", "Rift"}) {
                context.runOnClient(mc -> show(c));
                context.waitTicks(5);
                context.takeScreenshot("recipes-" + (c == null ? "all" : c.toLowerCase()));
            }
            // A recipe's tooltip for an item with Dragsim's tooltip font in its lore (every
            // recipe added after the wipe has it). It must keep that font: drawn as plain text
            // it was a screen-wide row of missing-glyph boxes. With Dragsim's pack loaded in
            // the run folder the pills and separators draw for real; without it, boxes again.
            context.runOnClient(mc -> {
                ItemStack icon = icons().get("Dark Claymore");
                if (icon == null) throw new AssertionError("no Dark Claymore picture bundled");
                java.util.List<?> lines = tip(icon);
                boolean font = lines.stream().anyMatch(l -> ((Component) l).toFlatList().stream()
                        .anyMatch(part -> part.getStyle().getFont().toString().contains("dragsim")));
                if (!font) throw new AssertionError("the tooltip lost Dragsim's font: " + lines);
            });
            context.takeScreenshot("recipes-tooltip-new-lore");
            // A recipe's X closes it whether the grid is out or tucked away. With the grid
            // tucked the recipe box still draws (a recipe opened from the accessory list is
            // read that way), but the click handler gave up on the hidden grid before it
            // looked at the box, so its X - and every other control in it - did nothing.
            // Clicked with the real mouse, so it goes through the same event as a player's.
            for (boolean gridOut : new boolean[]{true, false}) {
                int[] x = context.computeOnClient(mc -> openForClose(gridOut));
                context.waitTicks(10);                       // the box finishes sliding in
                context.getInput().setCursorPos(x[0] * 2, x[1] * 2);
                context.getInput().pressMouse(0);
                context.waitTicks(5);
                context.runOnClient(mc -> {
                    if (get("openRecipe") != null)
                        throw new AssertionError("the recipe's X did nothing with the grid " + (gridOut ? "out" : "tucked"));
                });
            }
            context.runOnClient(mc -> setShown(true));
            context.runOnClient(mc -> mc.setScreen(null));
            System.out.println("RECIPES VISUAL CHECKS DONE");
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, ItemStack> icons() {
        try {
            var f = Recipes.class.getDeclaredField("ICONS");
            f.setAccessible(true);
            return (java.util.Map<String, ItemStack>) f.get(null);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    /** The panel's own hover path for a cell, left pending for the next frame to draw. */
    private static java.util.List<?> tip(ItemStack icon) {
        try {
            var m = Recipes.class.getDeclaredMethod("itemTip", ItemStack.class, int.class, int.class);
            m.setAccessible(true);
            m.invoke(null, icon, 700, 200);
            var f = Recipes.class.getDeclaredField("pendingTip");
            f.setAccessible(true);
            return (java.util.List<?>) f.get(null);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    /** Opens the first bundled recipe with the grid out or tucked; the middle of its X, in GUI pixels. */
    private static int[] openForClose(boolean gridOut) {
        try {
            var screen = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)
                    net.minecraft.client.Minecraft.getInstance().screen;
            String name = (String) ((java.util.Map<?, ?>) field("RECIPES").get(null)).keySet().iterator().next();
            var open = Recipes.class.getDeclaredMethod("openRecipe", String.class);
            open.setAccessible(true);
            open.invoke(null, name);
            field("shown").setBoolean(null, gridOut);
            var viewer = Recipes.class.getDeclaredMethod("viewer",
                    net.minecraft.client.gui.screens.inventory.AbstractContainerScreen.class);
            viewer.setAccessible(true);
            Object v = viewer.invoke(null, screen);
            int pad = field("PAD").getInt(null);
            // The X is the last 14 px of the header row, which starts 5 px into the box.
            return new int[]{part(v, "x") + part(v, "w") - pad - 7, part(v, "y") + 5 + 7};
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static java.lang.reflect.Field field(String name) {
        try {
            var f = Recipes.class.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static Object get(String name) {
        try { return field(name).get(null); } catch (IllegalAccessException e) { throw new AssertionError(e); }
    }

    private static void setShown(boolean out) {
        try { field("shown").setBoolean(null, out); } catch (IllegalAccessException e) { throw new AssertionError(e); }
    }

    private static int part(Object record, String name) throws ReflectiveOperationException {
        var m = record.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        return (int) m.invoke(record);
    }

    private static void show(String category) {
        try {
            var cat = Recipes.class.getDeclaredField("cat");
            cat.setAccessible(true);
            cat.set(null, category);
            var page = Recipes.class.getDeclaredField("page");
            page.setAccessible(true);
            page.setInt(null, 0);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
