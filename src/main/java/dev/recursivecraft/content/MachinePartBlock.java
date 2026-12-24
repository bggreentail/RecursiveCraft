package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;

/** Invisible solid envelope; only the controller renders the complete machine. */
public final class MachinePartBlock extends net.minecraft.world.level.block.BaseEntityBlock {
    @Override protected com.mojang.serialization.MapCodec<? extends net.minecraft.world.level.block.BaseEntityBlock> codec() {return simpleCodec(MachinePartBlock::new);}
    @Override public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos,BlockState state) {return new MachinePartBlockEntity(pos,state);}
    public static final IntegerProperty X=IntegerProperty.create("part_x",0,2),Y=IntegerProperty.create("part_y",0,2),Z=IntegerProperty.create("part_z",0,2);
    public MachinePartBlock(Properties p) {super(p.noLootTable().noOcclusion().pushReaction(PushReaction.BLOCK));}
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) {b.add(X,Y,Z);}

    @Override
    public float getDestroyProgress(BlockState state, Player player,
                                    net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        return LargeMachineBlock.BREAK_PROGRESS_PER_TICK;
    }

    public static BlockPos controller(BlockPos p,BlockState s) {return p.offset(1-s.getValue(X),-s.getValue(Y),1-s.getValue(Z));}
    @Override public ItemStack getCloneItemStack(BlockState state, net.minecraft.world.phys.HitResult hit,
            net.minecraft.world.level.LevelReader level, BlockPos pos, Player player) {
        BlockPos core = controller(pos, state);
        return level.hasChunkAt(core) ? new ItemStack(level.getBlockState(core).getBlock()) : ItemStack.EMPTY;
    }
    @Override protected RenderShape getRenderShape(BlockState s) {return RenderShape.INVISIBLE;}
    @Override protected void onPlace(BlockState s,Level l,BlockPos p,BlockState old,boolean moved) {if(!l.isClientSide)l.scheduleTick(p,this,20);}
    @Override protected void tick(BlockState s,ServerLevel l,BlockPos p,RandomSource random) {
        BlockPos core=controller(p,s);
        if(!l.hasChunkAt(core)) {l.scheduleTick(p,this,200);return;}
        if(!(l.getBlockState(core).getBlock() instanceof LargeMachineBlock)) l.removeBlock(p,false);
        else {
            if(l.getBlockEntity(p) instanceof MachinePartBlockEntity part)part.connect();
        }
    }
    @Override public BlockState playerWillDestroy(Level l,BlockPos p,BlockState s,Player player) {
        if(player.isCreative()) LargeMachineStructure.brokenPart(l,controller(p,s),false);
        return super.playerWillDestroy(l,p,s,player);
    }
    @Override protected void onRemove(BlockState s,Level l,BlockPos p,BlockState next,boolean moved) {
        if(!s.is(next.getBlock()))LargeMachineStructure.brokenPart(l,controller(p,s),true);
        super.onRemove(s,l,p,next,moved);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState s,Level l,BlockPos p,Player player,InteractionHand hand,BlockHitResult hit) {
        BlockPos core=controller(p,s);
        if(!l.hasChunkAt(core))return ItemInteractionResult.FAIL;
        return l.getBlockState(core).useItemOn(stack,l,player,hand,new BlockHitResult(hit.getLocation(),hit.getDirection(),core,hit.isInside()));
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult hit) {
        BlockPos core=controller(p,s);
        if(!l.hasChunkAt(core))return InteractionResult.FAIL;
        return l.getBlockState(core).useWithoutItem(l,player,new BlockHitResult(hit.getLocation(),hit.getDirection(),core,hit.isInside()));
    }
}
