package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;

/** Stable supply positions, excluding glyphs, decorations and required air cells. */
final class PentacleBowlLayout {
    static List<BlockPos> positions(Set<BlockPos> reserved, int radius, int count) {
        var free = new ArrayList<BlockPos>();
        for (int x=-radius; x<=radius; x++) for (int z=-radius; z<=radius; z++) {
            var pos = new BlockPos(x,0,z);
            if (!reserved.contains(pos) && !pos.equals(BlockPos.ZERO)) free.add(pos);
        }
        free.sort(Comparator.comparingDouble((BlockPos p) -> p.distSqr(BlockPos.ZERO)).thenComparingLong(BlockPos::asLong));
        if (count < 0 || free.size() < count) throw new IllegalArgumentException("Not enough input bowl positions");
        return List.copyOf(free.subList(0,count));
    }
}
