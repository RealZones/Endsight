package com.endsight.hooks;

import com.endsight.custom.GlintCarrier;
import com.endsight.custom.GlintTint;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds the glint colour, and hands it to the submits this state records. */
@Mixin(ItemStackRenderState.class)
abstract class GlintStateMixin implements GlintCarrier {

    @Unique
    private int endsight$glint;

    @Override
    public int endsight$glint() {
        return endsight$glint;
    }

    @Override
    public void endsight$glint(int argb) {
        endsight$glint = argb;
    }

    @Inject(method = "clear", at = @At("TAIL"))
    private void endsight$clear(CallbackInfo ci) {
        endsight$glint = 0;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void endsight$submitStart(CallbackInfo ci) {
        GlintTint.submitting = endsight$glint;
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void endsight$submitEnd(CallbackInfo ci) {
        GlintTint.submitting = 0;
    }
}
