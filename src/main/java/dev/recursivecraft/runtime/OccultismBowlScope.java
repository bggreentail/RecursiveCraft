package dev.recursivecraft.runtime;

import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.blockentity.SacrificialBowlBlockEntity;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

public final class OccultismBowlScope {
    private OccultismBowlScope() {}
    public static List<SacrificialBowlBlockEntity> bowls(ServerLevel level, BlockPos center, RitualRecipe recipe) {
        var pentacle = recipe.getPentacle();
        if (pentacle == null) return List.of();
        var offset = pentacle.getOffset();
        var size = pentacle.getSize();
        // Include one ring outside the actual shape, respecting rotated/asymmetric patterns.
        int radius = Math.min(8, Math.max(Math.max(offset.getX(), size.getX() - offset.getX() - 1),
                Math.max(offset.getZ(), size.getZ() - offset.getZ() - 1)) + 1);
        int below = offset.getY() + 1;
        int above = size.getY() - offset.getY();
        int search = 2 * (radius + Math.max(below, above));
        var centers = new ArrayList<BlockPos>();
        var candidates = new ArrayList<SacrificialBowlBlockEntity>();
        // Read loaded block entities instead of scanning every block or loading neighboring chunks.
        for (int x = (center.getX() - search) >> 4; x <= (center.getX() + search) >> 4; x++) {
            for (int z = (center.getZ() - search) >> 4; z <= (center.getZ() + search) >> 4; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (var entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof GoldenSacrificialBowlBlockEntity) centers.add(entity.getBlockPos());
                    else if (entity instanceof SacrificialBowlBlockEntity bowl) candidates.add(bowl);
                }
            }
        }
        var outcomes = OccultismRitualOutcomes.get(level.getServer());
        var pos = GlobalPos.of(level.dimension(), center);
        var assigned = outcomes.assignedBowls(pos);
        return candidates.stream().filter(bowl -> {
            var state = bowl.getBlockState();
            if (state.hasProperty(BlockStateProperties.FACING)
                    && state.getValue(BlockStateProperties.FACING) == Direction.DOWN) return false;
            if (outcomes.reservedByOther(pos, bowl.getBlockPos())) return false;
            if (assigned != null) return assigned.contains(bowl.getBlockPos());
            return RitualBowlScope.owns(center, bowl.getBlockPos(), radius, below, above, centers);
        }).sorted(Comparator.comparingDouble((SacrificialBowlBlockEntity bowl) -> center.distSqr(bowl.getBlockPos()))
                .thenComparingLong(bowl -> bowl.getBlockPos().asLong())).toList();
    }
}
