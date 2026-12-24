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
 * I1 多合一战利品制造器：4 通道并行，把怪物预测产物按「生物 × 掉落物」白名单转成掉落物。
 *
 * <p>外观直接复用 HNN 的战利品制造器模型，不复制任何贴图文件。
 */
public final class OmniLootFabricatorBlock extends SmallMachineBlock {
    public static final MapCodec<OmniLootFabricatorBlock> CODEC =
            simpleCodec(OmniLootFabricatorBlock::new);

    public OmniLootFabricatorBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OmniLootFabricatorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(
                type, HnnMachineContent.OMNI_FABRICATOR_ENTITY.get(),
                OmniLootFabricatorBlockEntity::serverTick);
    }
}
