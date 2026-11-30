package com.endsight.hooks;

import com.endsight.custom.Customize;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The armour layer's view of the helmet, swapped to the same head copy WornHeadMixin gives
 * the head layer. A player head is not armour, so the helmet's own model is not drawn
 * under the head.
 */
@Mixin(HumanoidMobRenderer.class)
abstract class HumanoidHeadMixin {

    @Inject(method = "extractHumanoidRenderState", at = @At("TAIL"))
    private static void endsight$head(LivingEntity entity, HumanoidRenderState state, float partial,
                                      ItemModelResolver resolver, CallbackInfo ci) {
        var head = Customize.wornHead(state.headEquipment);
        if (head != null) state.headEquipment = head;
    }
}
