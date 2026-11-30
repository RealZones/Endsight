package com.endsight.hooks;

import com.endsight.custom.Flow;
import com.endsight.custom.FlowCarrier;
import com.endsight.custom.FlowPaint;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Draws a flowing piece of armour through FlowPaint, which colours it by height. */
@Mixin(ModelFeatureRenderer.class)
abstract class FlowDrawMixin {

    /**
     * Only the dye layer: leather's overlay (the straps) is submitted untinted, and the
     * glint blends, so both are left alone.
     */
    @ModifyVariable(method = "renderModel", at = @At("HEAD"), argsOnly = true)
    private VertexConsumer endsight$paint(VertexConsumer out, SubmitNodeStorage.ModelSubmit<?> submit, RenderType type,
                                          VertexConsumer same, OutlineBufferSource outlines, MultiBufferSource.BufferSource crumbling) {
        Flow flow = ((FlowCarrier) (Object) submit).endsight$flow();
        if (flow == null || submit.tintedColor() == -1 || type.hasBlending()) return out;
        return new FlowPaint(out, flow, submit.pose());
    }
}
