package com.endsight.hooks;

import com.endsight.custom.GlintCarrier;
import com.endsight.custom.Customize;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where every item drawn - in a slot, in a hand, on the ground, on an item frame - turns
 * its stack into a model. Swapping in the customized copy here is what makes the dye,
 * glint and look show everywhere at once, while the real stack is never touched.
 * Worn armour does not come through here; EquipmentCustomizeMixin covers that.
 */
@Mixin(ItemModelResolver.class)
abstract class ItemCustomizeMixin {

    @ModifyVariable(method = "updateForTopItem", at = @At("HEAD"), argsOnly = true)
    private ItemStack endsight$styled(ItemStack stack) {
        return Customize.forRender(stack);
    }

    /**
     * The glint colour rides on the render state. It also goes into the model identity:
     * the GUI caches drawn items by that identity, and two items alike but for the glint
     * colour would otherwise share one cached picture.
     */
    @Inject(method = "updateForTopItem", at = @At("TAIL"))
    private void endsight$glint(ItemStackRenderState state, ItemStack stack, ItemDisplayContext context,
                                Level level, ItemOwner owner, int seed, CallbackInfo ci) {
        int glint = Customize.glintOf(stack);
        ((GlintCarrier) state).endsight$glint(glint);
        if (glint != 0) state.appendModelIdentityElement(glint);
    }
}
