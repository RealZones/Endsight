package com.endsight.hooks;

import com.endsight.custom.Paint;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Adds the painted-items folder (Paint) to the client's resource packs every time the list
 * is rebuilt. It is required, so it is always selected; only the client's repository gets
 * it, not the integrated server's data packs.
 */
@Mixin(PackRepository.class)
abstract class PaintPackMixin {

    @ModifyReturnValue(method = "discoverAvailable", at = @At("RETURN"))
    private Map<String, Pack> endsight$paint(Map<String, Pack> found) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourcePackRepository() != (Object) this) return found;
        Pack pack = Paint.pack();
        if (pack == null) return found;
        Map<String, Pack> out = new LinkedHashMap<>(found);
        out.put(Paint.packId(), pack);
        return out;
    }
}
