package dev.recursivecraft.mycelium;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Identical host surface acceptance on the server and client, without an optional-mod class link. */
public final class MycelialSurfaceSupport {
    public static boolean supports(BlockGetter level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return supports(BuiltInRegistries.BLOCK.getKey(state.getBlock()), state.hasBlockEntity(),
                state.getCollisionShape(level, pos));
    }

    static boolean supports(ResourceLocation id, boolean blockEntity, VoxelShape shape) {
        if (Block.isShapeFullBlock(shape)) return true;
        // MEK factories have recessed shells, but their corners still span exactly one block.
        // Do not turn pipes, tanks or arbitrary partial blocks into cube-shaped route supports.
        if (shape.isEmpty() || !blockEntity || !id.getNamespace().equals("mekanism")
                || !id.getPath().endsWith("_factory")) return false;
        var bounds = shape.bounds();
        return bounds.minX == 0 && bounds.minY == 0 && bounds.minZ == 0
                && bounds.maxX == 1 && bounds.maxY == 1 && bounds.maxZ == 1;
    }

    private MycelialSurfaceSupport() {}
}
