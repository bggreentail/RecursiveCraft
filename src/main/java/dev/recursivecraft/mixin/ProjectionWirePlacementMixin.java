package dev.recursivecraft.mixin;

import dev.recursivecraft.schematic.ProjectionWirePlacement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RedStoneWireBlock.class)
public abstract class ProjectionWirePlacementMixin {
    @Inject(method = "onPlace", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$deferProjectionWire(BlockState state, Level level, BlockPos pos,
            BlockState oldState, boolean moving, CallbackInfo ci) {
        if (!level.isClientSide && ProjectionWirePlacement.defersInitialization()) ci.cancel();
    }
}
