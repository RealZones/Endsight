package com.endsight.hooks;

import com.endsight.qol.DropAlertVisuals;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While a drop scene plays, the scene is the whole screen: no hotbar, chat, scoreboard or other
 * readouts. Fear asked for it so a clip of a drop shows nothing else (DropSceneHandMixin hides
 * the hand).
 *
 * The whole HUD pass is skipped rather than each element hidden: every HUD element, vanilla's,
 * Fabric's and other mods', is drawn inside Gui.extractRenderState, so skipping it there hides
 * them all at once, and the scene is drawn in its place.
 */
@Mixin(Gui.class)
abstract class DropSceneHudMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void endsight$sceneOnly(GuiGraphicsExtractor g, DeltaTracker delta, CallbackInfo ci) {
        if (!DropAlertVisuals.sceneShowing()) return;
        DropAlertVisuals.draw(g);
        ci.cancel();
    }
}
