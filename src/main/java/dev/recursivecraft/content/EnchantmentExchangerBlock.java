package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** AE-linked machine that stores enchantments as mergeable binary points. */
/** A one-block machine.  Older releases used the large-machine controller here;
 * keeping the block id means existing blocks still load while the new state has
 * no formed/part volume to maintain. */
public final class EnchantmentExchangerBlock extends SmallMachineBlock {
    public static final MapCodec<EnchantmentExchangerBlock> CODEC = simpleCodec(EnchantmentExchangerBlock::new);

    public EnchantmentExchangerBlock(BlockBehaviour.Properties properties) { super(properties); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnchantmentExchangerBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(
            BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer
                && level.getBlockEntity(pos) instanceof EnchantmentExchangerBlockEntity exchanger) {
            serverPlayer.openMenu(exchanger, pos);
            dev.recursivecraft.network.EnchantmentExchangerPayloads.send(serverPlayer, pos);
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
                && level.getBlockEntity(pos) instanceof EnchantmentExchangerBlockEntity exchanger) {
            exchanger.setOwner(player.getUUID());
        }
    }

    @Override
    protected void onRemove(
            BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel
                && level.getBlockEntity(pos) instanceof EnchantmentExchangerBlockEntity exchanger) {
            exchanger.dropContents(serverLevel);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
