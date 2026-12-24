package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;

/** Certus-style growth; the existing moss_mother_rock ID is the permanent source. */
public final class MossBuddingBlock extends Block {
    private final int quality;

    public MossBuddingBlock(int quality, Properties properties) {
        super(properties.randomTicks());
        this.quality = quality;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (random.nextInt(5) != 0) return;
        Direction direction = Direction.values()[random.nextInt(6)];
        BlockPos next = pos.relative(direction);
        BlockState target = level.getBlockState(next);
        Block grown;
        if (target.isAir() || target.is(Blocks.WATER) && target.getFluidState().getAmount() == 8) {
            grown = ModContent.SMALL_MOSS_BUD.get();
        } else if (target.is(ModContent.SMALL_MOSS_BUD.get()) && target.getValue(AmethystClusterBlock.FACING) == direction) {
            grown = ModContent.MEDIUM_MOSS_BUD.get();
        } else if (target.is(ModContent.MEDIUM_MOSS_BUD.get()) && target.getValue(AmethystClusterBlock.FACING) == direction) {
            grown = ModContent.LARGE_MOSS_BUD.get();
        } else if (target.is(ModContent.LARGE_MOSS_BUD.get()) && target.getValue(AmethystClusterBlock.FACING) == direction) {
            grown = ModContent.MOSS_CLUSTER.get();
        } else {
            return;
        }
        level.setBlockAndUpdate(next, grown.defaultBlockState()
                .setValue(AmethystClusterBlock.FACING, direction)
                .setValue(AmethystClusterBlock.WATERLOGGED, target.getFluidState().getType() == Fluids.WATER));
        if (quality != 3 && random.nextInt(12) == 0) {
            Block degraded = switch (quality) {
                case 2 -> ModContent.CHIPPED_MOSS_MOTHER_ROCK.get();
                case 1 -> ModContent.DAMAGED_MOSS_MOTHER_ROCK.get();
                default -> ModContent.MOSS_BLOCK.get();
            };
            level.setBlockAndUpdate(pos, degraded.defaultBlockState());
        }
    }

    @Override
    public PushReaction getPistonPushReaction(BlockState state) {
        return PushReaction.DESTROY;
    }
}
