package com.endsight.hooks;

import com.endsight.custom.Customize;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The custom name over the hotbar when you switch to an item. In 26.1.2 that popup reads
 * getHoverName, not getStyledHoverName as ItemNameMixin assumed, so renamed items showed
 * their server name there. Redirected here only, because getHoverName elsewhere must stay
 * the server's name (drop matching, prices). The tick's "same item?" check is left alone so
 * the popup still times out normally.
 *
 * A wrap, not a redirect: two mods redirecting this one call stops the game from starting,
 * and mods that restyle the held item's name go for exactly this line.
 */
@Mixin(Gui.class)
abstract class HeldNameMixin {

    @WrapOperation(method = "extractSelectedItemName", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;getHoverName()Lnet/minecraft/network/chat/Component;"))
    private Component endsight$heldName(ItemStack stack, Operation<Component> original) {
        Component name = Customize.name(stack);
        return name != null ? name : original.call(stack);
    }
}
