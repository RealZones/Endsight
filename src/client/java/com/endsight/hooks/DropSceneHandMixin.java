package com.endsight.hooks;

import com.endsight.qol.DropAlertVisuals;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No hand or held item while a drop scene plays; see DropSceneHudMixin. */
@Mixin(GameRenderer.class)
abstract class DropSceneHandMixin {
    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true)
    private void endsight$noHand(CallbackInfo ci) {
        if (DropAlertVisuals.sceneShowing()) ci.cancel();
    }
}
