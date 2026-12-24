package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

public final class ManualPatternProviderBlock extends BaseEntityBlock {
    public static final MapCodec<ManualPatternProviderBlock> CODEC = simpleCodec(ManualPatternProviderBlock::new);
    public ManualPatternProviderBlock(BlockBehaviour.Properties properties) { super(properties); registerDefaultState(defaultBlockState().setValue(BlockStateProperties.FACING, Direction.NORTH)); }
    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return CODEC; }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) { b.add(BlockStateProperties.FACING); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) { return defaultBlockState().setValue(BlockStateProperties.FACING, c.getNearestLookingDirection()); }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState s) { return new ManualPatternProviderBlockEntity(p, s); }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && placer instanceof Player player && level.getBlockEntity(pos) instanceof ManualPatternProviderBlockEntity be) be.setOwner(player);
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l, BlockState s, BlockEntityType<T> t) {
        return l.isClientSide ? null : createTickerHelper(t, ModContent.MANUAL_PROVIDER_ENTITY.get(), ManualPatternProviderBlockEntity::tick);
    }
    @Override protected InteractionResult useWithoutItem(BlockState s, Level l, BlockPos p, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer server && l.getBlockEntity(p) instanceof ManualPatternProviderBlockEntity be && be.canUse(player)) server.openMenu(be, p);
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
    @Override protected void onRemove(BlockState s, Level l, BlockPos p, BlockState next, boolean moving) {
        if (!s.is(next.getBlock()) && !l.isClientSide && l.getBlockEntity(p) instanceof ManualPatternProviderBlockEntity be) be.dropContents();
        super.onRemove(s, l, p, next, moving);
    }
}
