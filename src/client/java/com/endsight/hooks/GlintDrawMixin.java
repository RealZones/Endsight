package com.endsight.hooks;

import com.endsight.custom.GlintCarrier;
import com.endsight.custom.GlintTint;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OutlineBufferSource;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The last hop: while an item with a glint colour is drawn, its glint type is the tinted one. */
@Mixin(ItemFeatureRenderer.class)
abstract class GlintDrawMixin {

    @Inject(method = "renderItem", at = @At("HEAD"))
    private void endsight$start(MultiBufferSource.BufferSource buffers, OutlineBufferSource outlines,
                                SubmitNodeStorage.ItemSubmit submit, CallbackInfo ci) {
        GlintTint.drawing = ((GlintCarrier) (Object) submit).endsight$glint();
    }

    /**
     * Draw this item and its tinted glint now, in that order. Our glint types have their own
     * buffers like vanilla's (see GlintTint), but vanilla's are also flushed by name in places
     * that do not know ours, and a glint flushed after the depth it is tested against (it
     * draws only where depth is EQUAL to the item's) is gone draws nothing.
     */
    @Inject(method = "renderItem", at = @At("RETURN"))
    private void endsight$end(MultiBufferSource.BufferSource buffers, OutlineBufferSource outlines,
                              SubmitNodeStorage.ItemSubmit submit, CallbackInfo ci) {
        if (GlintTint.used != null) {
            if (GlintTint.base != null) buffers.endBatch(GlintTint.base);
            buffers.endBatch(GlintTint.used);
        }
        GlintTint.used = null;
        GlintTint.base = null;
        GlintTint.drawing = 0;
    }

    @Inject(method = "getFoilRenderType", at = @At("RETURN"), cancellable = true)
    private static void endsight$tint(RenderType base, boolean decal, CallbackInfoReturnable<RenderType> cir) {
        if (GlintTint.drawing == 0) return;
        RenderType tinted = GlintTint.swap(cir.getReturnValue(), GlintTint.drawing);
        if (tinted != cir.getReturnValue()) GlintTint.base = base;
        cir.setReturnValue(tinted);
    }
}
