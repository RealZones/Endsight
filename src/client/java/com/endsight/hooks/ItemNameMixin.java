package com.endsight.hooks;

import com.endsight.custom.Customize;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A custom name in the tooltip's first line, which comes from getStyledHoverName (the name
 * over the hotbar does not; see HeldNameMixin). getHoverName is left alone on purpose - drop
 * alerts, rarity and prices match the server's real name through it.
 */
@Mixin(ItemStack.class)
abstract class ItemNameMixin {

    @Inject(method = "getStyledHoverName", at = @At("RETURN"), cancellable = true)
    private void endsight$name(CallbackInfoReturnable<Component> cir) {
        Component name = Customize.name((ItemStack) (Object) this);
        if (name != null) cir.setReturnValue(name);
    }
}
