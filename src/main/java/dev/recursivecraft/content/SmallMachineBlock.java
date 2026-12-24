package dev.recursivecraft.content;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 「单方块机器」的共用骨架 —— 与 {@link LargeMachineBlock}（3×3×3 大机器）平行的另一族。
 *
 * <p>为什么单方块：H1 / I1 的外观直接复用敌对神经网络（HNN）的方块模型，而 HNN 的模拟室与
 * 战利品制造器都是 1×1×1 的 Blockbench 模型；大机器族的外观由控制器的 3×3×3 OBJ 承担、
 * 外壳 {@code machine_part} 是「不可见碰撞块」（模型 elements 为空），把 1×1×1 模型塞进
 * 大机器只会缩在 3×3×3 空间的一角。因此这两台机器按设计文档 §1.1 / §2.1 采取单方块形态。
 *
 * <p>共用行为：水平朝向 + 运行态 {@code lit} + 潜行右键插升级卡 + 右键开界面 + 拆机掉落内容物。
 */
public abstract class SmallMachineBlock extends BaseEntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** 运行态，用于点亮方块（光照等级由 {@link #lightLevel} 决定）。 */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    protected SmallMachineBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(FACING, Direction.NORTH)
                .setValue(LIT, false));
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player,
                                    net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return LargeMachineBlock.BREAK_PROGRESS_PER_TICK;
    }

    /** 运行中点亮 7 级光，与原版机器「工作时发亮」的观感一致。 */
    public static BlockBehaviour.Properties lightWhenRunning(BlockBehaviour.Properties properties) {
        return properties.lightLevel(state -> state.hasProperty(LIT) && state.getValue(LIT) ? 7 : 0);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(LIT, false);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.isShiftKeyDown()
                || !(level.getBlockEntity(pos) instanceof Host host)
                || !host.acceptsUpgrade(stack)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            boolean inserted = host.insertUpgrade(player, stack);
            player.displayClientMessage(Component.translatable(inserted
                    ? "message.recursivecraft.card_inserted"
                    : "message.recursivecraft.card_slot_unavailable"), true);
        }
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof MenuProvider provider) {
            serverPlayer.openMenu(provider, pos);
            if (level.getBlockEntity(pos) instanceof Host host) host.onMenuOpened(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state,
            @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof Host host) {
            host.setOwner(player.getUUID());
        }
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof Host host) {
            host.dropContents(serverLevel);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** 供方块实体同步 {@code lit}：只在状态真的变化时写方块，避免无谓的客户端刷新。 */
    public static void setLit(Level level, BlockPos pos, boolean lit) {
        if (level == null || level.isClientSide) return;
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SmallMachineBlock) || !state.hasProperty(LIT)) return;
        if (state.getValue(LIT) == lit) return;
        level.setBlock(pos, state.setValue(LIT, lit), Block.UPDATE_CLIENTS);
    }

    /** 机器内容物掉落（拆机 / 被爆炸破坏时调用）。 */
    protected static void dropAll(Level level, BlockPos pos, net.minecraft.world.Container container) {
        Containers.dropContents(level, pos, container);
    }

    /** 方块实体侧需要为方块提供的少数钩子。 */
    public interface Host {
        void setOwner(java.util.UUID owner);

        boolean acceptsUpgrade(ItemStack stack);

        boolean insertUpgrade(Player player, ItemStack held);

        void dropContents(ServerLevel level);

        /** 打开界面后补发一次状态快照（列表类数据不走菜单槽位）。 */
        default void onMenuOpened(ServerPlayer player) {
        }
    }
}
