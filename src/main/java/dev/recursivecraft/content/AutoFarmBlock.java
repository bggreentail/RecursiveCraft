package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import dev.recursivecraft.compat.AuiCompat;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** AE-backed virtual 4x4 planting station. */
public final class AutoFarmBlock extends DirectionalMachineBlock {
    public static final MapCodec<AutoFarmBlock> CODEC = simpleCodec(AutoFarmBlock::new);

    public AutoFarmBlock(BlockBehaviour.Properties properties) { super(properties); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AutoFarmBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return createTickerHelper(type, ModContent.AUTO_FARM_ENTITY.get(),
                level.isClientSide ? AutoFarmBlockEntity::clientTick : AutoFarmBlockEntity::serverTick);
    }

    @Override
    protected ItemInteractionResult useItemOn(
            ItemStack stack, BlockState state, Level level, BlockPos pos,
            Player player, InteractionHand hand, BlockHitResult hit) {
        if (!player.isShiftKeyDown()
                || !(level.getBlockEntity(pos) instanceof AutoFarmBlockEntity farm)
                || !farm.acceptsUpgrade(stack)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide) {
            boolean inserted = farm.tryInsertUpgrade(player, stack);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    inserted ? "message.recursivecraft.card_inserted"
                            : "message.recursivecraft.card_slot_unavailable"), true);
        }
        return ItemInteractionResult.SUCCESS;
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof AutoFarmBlockEntity farm) {
            // 装了晴雪UI 就开 HTML 版界面（AUI 容器菜单，真实槽位走机器自己的
            // ItemHandler 能力）；没装（比如 ATM10）回退原生 AutoFarmMenu，
            // 两条路的库存、权限、距离校验完全一致。
            if (AuiCompat.openAutoFarm(serverPlayer, pos)) return InteractionResult.CONSUME;
            serverPlayer.openMenu(farm, pos);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void setPlacedBy(
            Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player
                && level.getBlockEntity(pos) instanceof AutoFarmBlockEntity farm) {
            farm.setOwner(player.getUUID());
        }
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide
                && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof AutoFarmBlockEntity farm) {
            farm.dropContents(serverLevel);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
