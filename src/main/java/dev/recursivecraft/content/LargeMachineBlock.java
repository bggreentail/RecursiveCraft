package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;

/** Controller is the bottom-centre block of the 3x3x3 model. */
public abstract class LargeMachineBlock extends BaseEntityBlock {
    public static final BooleanProperty FORMED=BooleanProperty.create("formed");

    public static final float BREAK_PROGRESS_PER_TICK = 0.5F;

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return BREAK_PROGRESS_PER_TICK;
    }

    public int structureSize() { return 3; }
    protected LargeMachineBlock(Properties properties) {
        super(properties.pushReaction(PushReaction.BLOCK));
        registerDefaultState(stateDefinition.any().setValue(FORMED,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(FORMED);
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity placer,ItemStack stack) {
        super.setPlacedBy(level,pos,state,placer,stack);
        if(level instanceof ServerLevel server) LargeMachineStructure.form(server,pos);
    }
    @Override protected void onPlace(BlockState state,Level level,BlockPos pos,BlockState old,boolean moved) {
        super.onPlace(state,level,pos,old,moved);
        if(!level.isClientSide) level.scheduleTick(pos,this,1);
    }
    @Override protected void tick(BlockState state,ServerLevel level,BlockPos pos,RandomSource random) {
        if(!LargeMachineStructure.loaded(level,pos)) {level.scheduleTick(pos,this,20);return;}
        if(!state.getValue(FORMED)) LargeMachineStructure.form(level,pos);
        else if(!LargeMachineStructure.complete(level,pos)) level.destroyBlock(pos,true);
        if(level.getBlockState(pos).is(this)) {
            level.scheduleTick(pos,this,200);
        }
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved) {
        if(!state.is(next.getBlock()) && !level.isClientSide) LargeMachineStructure.removeParts(level,pos);
        super.onRemove(state,level,pos,next,moved);
    }
}
