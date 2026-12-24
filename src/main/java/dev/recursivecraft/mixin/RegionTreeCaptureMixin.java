package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.RegionHarvestService;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Records only writes made synchronously inside a region-accelerated sapling tick. */
@Mixin(Level.class)
public abstract class RegionTreeCaptureMixin {
    @Inject(method="setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",at=@At("HEAD"),require=1)
    private void recursivecraft$captureTree(BlockPos pos,BlockState state,int flags,int recursion,CallbackInfoReturnable<Boolean> ci) {
        RegionHarvestService.beforeTreeWrite((Level)(Object)this,pos);
    }
}
