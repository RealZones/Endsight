package com.endsight.hooks;

import com.endsight.qol.LootAlerts;
import com.endsight.starfall.StarfallTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class DropPopupTextMixin {
    @Inject(method = {"setTitle", "setSubtitle"}, at = @At("HEAD"), cancellable = true)
    private void endsight$dropTitle(Component text, CallbackInfo ci) {
        if (StarfallTracker.replaceCompletion(text) || LootAlerts.serverText(text)
                || com.endsight.slayers.VoidgloomHelper.hidesServerTitle()) ci.cancel();
    }

    @Inject(method = "setOverlayMessage", at = @At("HEAD"), cancellable = true)
    private void endsight$dropOverlay(Component text, boolean tinted, CallbackInfo ci) {
        if (LootAlerts.serverText(text)) ci.cancel();
    }
}
