package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * H1 自迭代模拟室：16 路模型并行 + 按等级自动分派「训练 / 产出」+ 智能回传 AE。
 *
 * <p>外观直接复用 HNN 的模拟室模型（{@code models/block/self_iterating_sim_chamber.json}
 * 以 {@code hostilenetworks:block/sim_chamber} 为父模型），不复制任何贴图文件。
 */
public final class SelfIteratingSimChamberBlock extends SmallMachineBlock {
    public static final MapCodec<SelfIteratingSimChamberBlock> CODEC =
            simpleCodec(SelfIteratingSimChamberBlock::new);

    public SelfIteratingSimChamberBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SelfIteratingSimChamberBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(
                type, HnnMachineContent.SIM_CHAMBER_ENTITY.get(),
                SelfIteratingSimChamberBlockEntity::serverTick);
    }
}
