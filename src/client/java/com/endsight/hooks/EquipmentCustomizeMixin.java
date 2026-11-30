package com.endsight.hooks;

import com.endsight.custom.Customize;
import com.endsight.custom.FlowPaint;
import com.endsight.custom.GlintTint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Worn armour reads its dye and glint straight off the stack here, not through the item model. */
@Mixin(EquipmentLayerRenderer.class)
abstract class EquipmentCustomizeMixin {

    @Unique
    private static final String LAYERS = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";

    @ModifyVariable(method = LAYERS, at = @At("HEAD"), argsOnly = true)
    private ItemStack endsight$styled(ItemStack stack) {
        ItemStack shown = Customize.forRender(stack);
        FlowPaint.submitting = shown == stack ? null : Customize.wornFlow(shown);
        return shown;
    }

    @Inject(method = LAYERS, at = @At("RETURN"))
    private void endsight$done(CallbackInfo ci) {
        FlowPaint.submitting = null;
    }

    /**
     * Vanilla's armour glint has its own texture about a third as bright as the item one,
     * and the glint blend squares it: on a worn piece the glint could not be seen at all, on
     * any armour. A piece you put a glint on gets one at the item's strength instead.
     */
    @ModifyExpressionValue(method = LAYERS, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorEntityGlint()Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private RenderType endsight$glint(RenderType vanilla, @Local(argsOnly = true) ItemStack stack) {
        int colour = Customize.wornGlintOf(stack);
        return colour == 0 ? vanilla : GlintTint.armour(vanilla, colour);
    }
}
