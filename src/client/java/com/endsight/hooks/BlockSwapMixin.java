package com.endsight.hooks;

import com.endsight.custom.BlockSwaps;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Where a block in the world finds its model. A swapped block asks for the other block's
 * model instead; everything else about it (shape, culling, the server's idea of it) stays.
 * Swapping the argument rather than the result means a chain (A to B, B to C) stops after
 * one step instead of looping.
 */
@Mixin(BlockStateModelSet.class)
abstract class BlockSwapMixin {

    @ModifyVariable(method = "get", at = @At("HEAD"), argsOnly = true)
    private BlockState endsight$swap(BlockState state) {
        Block to = BlockSwaps.to(state.getBlock());
        return to == null ? state : to.defaultBlockState();
    }
}
