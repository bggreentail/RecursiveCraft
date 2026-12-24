package dev.recursivecraft.schematic;

import net.minecraft.core.BlockPos;

public final class ProjectionSelectionBounds {
    private ProjectionSelectionBounds() {}
    public static boolean valid(BlockPos a, BlockPos b) {
        long x = Math.abs((long)a.getX() - b.getX()) + 1;
        long y = Math.abs((long)a.getY() - b.getY()) + 1;
        long z = Math.abs((long)a.getZ() - b.getZ()) + 1;
        return x <= 128 && y <= 128 && z <= 128 && x*y*z <= 262144;
    }
}
