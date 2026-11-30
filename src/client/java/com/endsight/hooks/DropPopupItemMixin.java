package com.endsight.hooks;

import com.endsight.qol.LootAlerts;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class DropPopupItemMixin {
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void endsight$dropActivation(ItemStack stack, CallbackInfo ci) {
        if (LootAlerts.serverItem(stack)) ci.cancel();
    }
}
