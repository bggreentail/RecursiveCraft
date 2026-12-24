package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import appeng.menu.*;
import appeng.menu.locator.MenuLocators;
import net.minecraft.core.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;

public final class MossInterfaceBlock extends BaseEntityBlock {
    public static final MapCodec<MossInterfaceBlock> CODEC=simpleCodec(MossInterfaceBlock::new);
    public MossInterfaceBlock(BlockBehaviour.Properties properties){super(properties);registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.NORTH));}
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override protected RenderShape getRenderShape(BlockState state){return RenderShape.MODEL;}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(BlockStateProperties.HORIZONTAL_FACING);}
    @Override public BlockState getStateForPlacement(BlockPlaceContext context){return defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,context.getHorizontalDirection().getOpposite());}
    @Override protected BlockState rotate(BlockState state,Rotation rotation){return state.setValue(BlockStateProperties.HORIZONTAL_FACING,rotation.rotate(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));}
    @Override protected BlockState mirror(BlockState state,Mirror mirror){return state.rotate(mirror.getRotation(state.getValue(BlockStateProperties.HORIZONTAL_FACING)));}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new MossIOInterfaceBlockEntity(pos,state);}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack){super.setPlacedBy(level,pos,state,placer,stack);if(!level.isClientSide&&placer instanceof Player player&&level.getBlockEntity(pos) instanceof MossIOInterfaceBlockEntity be)be.setOwner(player);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){return level.isClientSide?null:createTickerHelper(type,MossInterfaceContent.ENTITY.get(),(world,pos,block,be)->be.tick());}
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(!level.isClientSide&&level.getBlockEntity(pos) instanceof MossIOInterfaceBlockEntity be&&be.canUseIo(player))MenuOpener.open(MossInterfaceContent.MENU.get(),player,MenuLocators.forBlockEntity(be));
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moving){
        if(!state.is(next.getBlock())&&level.getBlockEntity(pos) instanceof MossIOInterfaceBlockEntity be)net.minecraft.world.Containers.dropContents(level,pos,be.getUpgrades().toContainer());
        // Only real upgrade cards drop; saved filter markers and network contents never do.
        super.onRemove(state,level,pos,next,moving);
    }
}
