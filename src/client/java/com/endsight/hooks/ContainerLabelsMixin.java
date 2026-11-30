package com.endsight.hooks;

import com.endsight.qol.AuctionTotal;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Text that belongs to a server menu's window, drawn with its title. The pose is already at
 * the window's corner here, and the hovered item's tooltip is drawn after, so it covers
 * anything added here. Fabric's afterExtract comes after the tooltip and would draw on top.
 */
@Mixin(AbstractContainerScreen.class)
abstract class ContainerLabelsMixin {
    @Inject(method = "extractLabels", at = @At("TAIL"))
    private void endsight$labels(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo ci) {
        AuctionTotal.drawLabels((AbstractContainerScreen<?>) (Object) this, g);
        com.endsight.dungeon.EssenceShop.drawLabels((AbstractContainerScreen<?>) (Object) this, g);
    }
}
