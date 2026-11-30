package com.endsight.hooks;

import com.endsight.custom.GlintCarrier;
import com.endsight.custom.GlintTint;
import net.minecraft.client.renderer.SubmitNodeStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The recorded item keeps the colour it was submitted with, since it is drawn later from
 * a queue. A field on the record rather than a side map: a map keyed by the submit would
 * hash its quad list, and would need clearing every frame to not leak.
 */
@Mixin(SubmitNodeStorage.ItemSubmit.class)
abstract class GlintSubmitMixin implements GlintCarrier {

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

    @Inject(method = "<init>", at = @At("RETURN"))
    private void endsight$capture(CallbackInfo ci) {
        endsight$glint = GlintTint.submitting;
    }
}
