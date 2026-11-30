package com.endsight.qol;

import com.endsight.EndsightClient;
import com.endsight.visual.InventoryGlass;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;

/**
 * The Auction Total line on a Manage Auctions page at Fear's size (1920x1009, GUI 2) with the
 * glass backdrop he plays with: once plain, once with a listing's tooltip over the line, which
 * must cover it rather than have the line show through.
 */
public final class AuctionTotalVisualTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1920, 1009);
        try (var world = context.worldBuilder().create()) {
            world.getServer().runCommand("time set noon");
            context.runOnClient(mc -> {
                mc.options.guiScale().set(2);
                mc.resizeGui();
                EndsightClient.registry();
                AuctionTotal.module().setEnabled().accept(true);
                InventoryGlass.module().setEnabled().accept(true);
                var chest = new SimpleContainer(54);
                chest.setItem(10, listing(Items.HEART_OF_THE_SEA, 1, "Seller: ImFear", "Buy it now: 544,440,000 coins", null));
                chest.setItem(11, listing(Items.SLIME_BALL, 1, "Seller: ImFear", "Buy it now: 4,800,000,000 coins", null));
                chest.setItem(12, listing(Items.SLIME_BALL, 1, "Seller: ImFear", "Buy it now: 1,600,000,000 coins", "Status: Sold!"));
                chest.setItem(13, listing(Items.ENDER_EYE, 1, "Seller: ImFear", "Buy it now: 588,890,000 coins", null));
                chest.setItem(14, listing(Items.WITHER_SKELETON_SKULL, 14, "Seller: ImFear", "Buy it now: 1,000,000,000 coins", null));
                chest.setItem(19, listing(Items.WITHER_SKELETON_SKULL, 8, "Seller: ImFear", "Buy it now: 475,000,000 coins", null));
                ItemStack back = new ItemStack(Items.ARROW);
                back.set(DataComponents.CUSTOM_NAME, Component.literal("Go Back"));
                back.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("To Auction House"))));
                chest.setItem(49, back);
                mc.setScreen(new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), chest),
                        mc.player.getInventory(), Component.literal("Manage Auctions")));
            });
            context.waitTicks(3);
            context.takeScreenshot("auction-total");
            // Slot 10 sits at (8 + 18, 18 + 18) inside a six-row chest centred in 960x504.
            int left = (960 - 176) / 2, top = (504 - 222) / 2;
            context.getInput().setCursorPos((left + 26 + 8) * 2, (top + 36 + 8) * 2);
            context.waitTicks(3);
            context.takeScreenshot("auction-total-tooltip");
            System.out.println("AUCTION TOTAL VISUAL CHECKS: screenshots taken");
        }
    }

    private static ItemStack listing(Item item, int count, String seller, String price, String status) {
        ItemStack stack = new ItemStack(item, count);
        List<Component> lore = new ArrayList<>(List.of(Component.literal(seller), Component.literal(price),
                Component.empty(), Component.literal("Ends in: 6d 23h"), Component.empty()));
        if (status != null) lore.add(Component.literal(status));
        lore.add(Component.literal("Click to view!"));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        return stack;
    }
}
