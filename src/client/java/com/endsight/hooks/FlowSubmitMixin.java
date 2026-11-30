package com.endsight.hooks;

import com.endsight.custom.Flow;
import com.endsight.custom.FlowCarrier;
import com.endsight.custom.FlowPaint;
import net.minecraft.client.renderer.SubmitNodeStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A recorded model keeps the flow it was submitted with, as GlintSubmitMixin does for items. */
@Mixin(SubmitNodeStorage.ModelSubmit.class)
abstract class FlowSubmitMixin implements FlowCarrier {

    @Unique
    private Flow endsight$flow;

    @Override
    public Flow endsight$flow() {
        return endsight$flow;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void endsight$capture(CallbackInfo ci) {
        endsight$flow = FlowPaint.submitting;
    }
}
