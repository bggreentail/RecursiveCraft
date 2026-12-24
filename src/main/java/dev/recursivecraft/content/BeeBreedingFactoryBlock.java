package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 蜜蜂繁殖工厂的方块。
 *
 * <p>单方块基座，上方 DNA 与工作蜂为 3×3×3 范围内的客户端装饰，
 * 水平朝向 + 运行态发光 + 潜行右键插升级卡都由基类负责，这里只补「绑网络」这一条。
 */
public final class BeeBreedingFactoryBlock extends SmallMachineBlock {
    public static final MapCodec<BeeBreedingFactoryBlock> CODEC =
            simpleCodec(BeeBreedingFactoryBlock::new);

    public BeeBreedingFactoryBlock(BlockBehaviour.Properties properties) {
        super(lightWhenRunning(properties));
    }

    @Override protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state,
            net.minecraft.world.level.BlockGetter level,BlockPos pos,net.minecraft.world.phys.shapes.CollisionContext context) {
        return net.minecraft.world.level.block.Block.box(0,0,0,16,12,16);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BeeBreedingFactoryBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, BeeFactoryContent.BEE_BREEDING_FACTORY_ENTITY.get(),
                level.isClientSide
                        ? BeeBreedingFactoryBlockEntity::clientTick
                        : BeeBreedingFactoryBlockEntity::serverTick);
    }

    /**
     * 潜行右键拿「绑过网络的物品」（终端的网络链接数据）时绑一次网络。
     *
     * <p>其它潜行右键留给基类去插升级卡，所以这里只在手上物品真的带锚点时吞掉事件。
     */
    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.isShiftKeyDown()
                || !(level.getBlockEntity(pos) instanceof BeeBreedingFactoryBlockEntity machine)) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        Optional<GlobalPos> anchor = AeNetworkLink.read(stack);
        if (anchor.isEmpty()) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.isClientSide) {
            machine.bindNetwork(anchor.get());
            player.displayClientMessage(
                    Component.translatable("message.recursivecraft.bee_factory.bound"), true);
        }
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return super.useWithoutItem(state, level, pos, player, hit);
    }
}
