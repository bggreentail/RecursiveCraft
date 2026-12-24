package dev.recursivecraft.runtime;

import java.util.Collection;
import net.minecraft.core.BlockPos;

/** A bowl on an ownership boundary is deliberately shared by neither circle. */
final class RitualBowlScope {
    private RitualBowlScope() {}
    static boolean owns(BlockPos center, BlockPos bowl, int radius, int below, int above,
            Collection<BlockPos> centers) {
        int x = Math.abs(bowl.getX() - center.getX());
        int z = Math.abs(bowl.getZ() - center.getZ());
        int y = bowl.getY() - center.getY();
        if (x > radius || z > radius || y < -below || y > above) return false;
        double distance = center.distSqr(bowl);
        return centers.stream().noneMatch(other -> !other.equals(center) && other.distSqr(bowl) <= distance);
    }
}
