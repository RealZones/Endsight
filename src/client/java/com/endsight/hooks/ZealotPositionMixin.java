package com.endsight.hooks;

import com.endsight.zealots.ZealotTracker;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Wither Impact's blast is centred on the position the server actually chose. */
@Mixin(ClientPacketListener.class)
abstract class ZealotPositionMixin {
    @Inject(method = "handleMovePlayer", at = @At("TAIL"))
    private void endsight$zealotPosition(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
        ZealotTracker.onPlayerPosition();
    }
}
