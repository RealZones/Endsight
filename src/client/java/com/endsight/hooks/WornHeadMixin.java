package com.endsight.hooks;

import com.endsight.custom.Customize;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A head look on a helmet (a Skyblock head on a leather or diamond helmet) has to be drawn
 * by the head layer, which decides what is on your head from the stack it reads here. The
 * styled copy is a player head with the look's skin, so the head layer draws it and the
 * armour layer, asked about the same copy, steps aside (HumanoidHeadMixin).
 */
@Mixin(LivingEntityRenderer.class)
abstract class WornHeadMixin {

    @ModifyExpressionValue(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getItemBySlot(Lnet/minecraft/world/entity/EquipmentSlot;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack endsight$head(ItemStack worn) {
        ItemStack head = Customize.wornHead(worn);
        return head == null ? worn : head;
    }
}
