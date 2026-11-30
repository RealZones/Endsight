package com.endsight.hooks;

import com.endsight.qol.LootAlerts;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slows the item flight for drop pop-ups only.
 *
 * Vanilla works the flight out as (40 - ticks + partialTick) / 40 and counts the ticks down
 * once per game tick. Skipping some decrements would slow it but make it stutter (each held
 * tick, then a jump), so instead both ends are taken over while the animation is ours: the
 * progress comes from a smooth clock, and the ticks are kept above zero until that clock
 * finishes, since the renderer stops drawing at zero.
 */
@Mixin(ScreenEffectRenderer.class)
abstract class DropPopupPaceMixin {
    @Shadow private int itemActivationTicks;
    @Shadow private ItemStack itemActivationItem;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void endsight$paceTicks(CallbackInfo ci) {
        float p = LootAlerts.activationProgress();
        if (p < 0 || itemActivationTicks <= 0) return;
        if (p >= 1f) { itemActivationTicks = 0; itemActivationItem = null; }
        else itemActivationTicks = Math.max(1, 40 - (int) (p * 40));
        ci.cancel();
    }

    /** A drop scene draws its item itself, landing on its own beat, so vanilla's is not drawn. */
    @Inject(method = "renderItemActivationAnimation", at = @At("HEAD"), cancellable = true)
    private void endsight$sceneItem(CallbackInfo ci) {
        if (LootAlerts.sceneDrawsItem()) ci.cancel();
    }

    // Local 5 is the progress: slots 0-4 are this, the pose stack, partialTick, the collector and 40 - ticks.
    @ModifyVariable(method = "renderItemActivationAnimation", at = @At(value = "STORE", ordinal = 0), index = 5)
    private float endsight$paceProgress(float progress) {
        float p = LootAlerts.activationProgress();
        return p < 0 ? progress : Math.min(p, 1f);
    }
}
