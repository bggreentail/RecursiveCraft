package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.FluidDrainGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.FlowingFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FlowingFluid.class)
public abstract class FlowingFluidDrainMixin {
    @Inject(method="canSpreadTo",at=@At("HEAD"),cancellable=true,require=1)
    private void recursivecraft$holdClearedCell(BlockGetter world,BlockPos from,BlockState fromState,
            Direction direction,BlockPos to,BlockState toState,FluidState toFluid,Fluid fluid,CallbackInfoReturnable<Boolean> result) {
        if(world instanceof ServerLevel level && FluidDrainGuard.blocks(level,to,fluid)) {
            // Resume normal flow if the player leaves or disables the upgrade.
            FluidState origin=level.getFluidState(from);
            if(!origin.isEmpty())level.scheduleTick(from,origin.getType(),Math.max(8,origin.getType().getTickDelay(level)));
            result.setReturnValue(false);
        }
    }
    @Inject(method="getNewLiquid",at=@At("HEAD"),cancellable=true,require=1)
    private void recursivecraft$preventSourceRegrowth(net.minecraft.world.level.Level world,BlockPos pos,
            BlockState state,CallbackInfoReturnable<FluidState> result){
        if(world instanceof ServerLevel level&&dev.recursivecraft.runtime.MiningJobs.blocksFluid(level,pos))
            result.setReturnValue(net.minecraft.world.level.material.Fluids.EMPTY.defaultFluidState());
    }

}
