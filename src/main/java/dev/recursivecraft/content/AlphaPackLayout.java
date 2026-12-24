package dev.recursivecraft.content;

import appeng.api.orientation.IOrientationStrategy;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Shared targeting/orientation for the client ghost and server placement. */
public record AlphaPackLayout(BlockPos controller, BlockPos drive, Direction front) {
    public record Cell(BlockPos pos, BlockState state) { }
    public static AlphaPackLayout of(BlockPos anchor, Direction look) {
        if (!look.getAxis().isHorizontal()) throw new IllegalArgumentException("Horizontal facing required");
        return new AlphaPackLayout(anchor.immutable(), anchor.relative(look.getClockWise()), look.getOpposite());
    }
    public static AlphaPackLayout at(Level level, BlockHitResult hit, Direction look) {
        var pos = hit.getBlockPos();
        if (!level.getBlockState(pos).canBeReplaced()) pos = pos.relative(hit.getDirection());
        return of(pos, look);
    }
    public List<Cell> cells() {
        var controllerState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:controller")).defaultBlockState();
        var driveState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("ae2:drive")).defaultBlockState();
        driveState = IOrientationStrategy.get(driveState).setFacing(driveState, front);
        return List.of(new Cell(controller, controllerState), new Cell(drive, driveState));
    }
    public static boolean free(Level level, Cell cell) {
        var pos = cell.pos();
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos) && level.hasChunkAt(pos)
                && level.getBlockEntity(pos) == null && level.getBlockState(pos).canBeReplaced()
                && level.getFluidState(pos).isEmpty() && cell.state().canSurvive(level, pos)
                && level.isUnobstructed(cell.state(), pos, net.minecraft.world.phys.shapes.CollisionContext.empty());
    }
}
