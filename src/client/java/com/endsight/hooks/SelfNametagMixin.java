package com.endsight.hooks;

import com.endsight.custom.Nick;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.entity.Avatar;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Your own nametag in F5 (custom.Nick.selfTag). The game's check refuses the camera's
 * player outright, before any team rule, so answering it here is the only way through;
 * the name, rank and all, is then drawn the same way as everyone else's.
 */
@Mixin(AvatarRenderer.class)
abstract class SelfNametagMixin {

    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/Avatar;D)Z", at = @At("HEAD"), cancellable = true)
    private void endsight$selfTag(Avatar entity, double distance, CallbackInfoReturnable<Boolean> cir) {
        if (Nick.showSelfTag(entity)) cir.setReturnValue(true);
    }
}
