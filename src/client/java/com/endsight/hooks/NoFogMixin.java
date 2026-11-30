package com.endsight.hooks;

import com.endsight.visual.NoFog;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.environment.AtmosphericFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The Rift's haze is the atmospheric fog the server's environment sets, not a mob
 * effect, so it is cleared here rather than in FogRenderer: that keeps water, lava
 * and blindness fog, which come from their own environments. The render-distance
 * fog is a separate pair of fields and is left alone, so chunks still fade at the
 * edge instead of popping.
 */
@Mixin(AtmosphericFogEnvironment.class)
abstract class NoFogMixin {

    @Inject(method = "setupFog", at = @At("TAIL"))
    private void endsight$noFog(FogData data, Camera camera, ClientLevel level, float renderDistance,
                                DeltaTracker delta, CallbackInfo ci) {
        if (!NoFog.on()) return;
        data.environmentalStart = Float.MAX_VALUE;
        data.environmentalEnd = Float.MAX_VALUE;
    }
}
