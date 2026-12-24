package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.*;

public final class PowerNodeBlock extends BaseEntityBlock {
    private final boolean input;
    public PowerNodeBlock(BlockBehaviour.Properties p,boolean input){super(p);this.input=input;}
    public boolean input(){return input;}
    private static final MapCodec<PowerNodeBlock> CODEC=com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(i->i.group(
            propertiesCodec(),com.mojang.serialization.Codec.BOOL.fieldOf("input").forGetter(PowerNodeBlock::input)).apply(i,PowerNodeBlock::new));
    @Override protected MapCodec<? extends BaseEntityBlock> codec(){return CODEC;}
    @Override protected RenderShape getRenderShape(BlockState s){return RenderShape.MODEL;}
    @Override protected VoxelShape getShape(BlockState s,BlockGetter world,BlockPos pos,CollisionContext context){return PowerNodeShapes.of(input);}
    @Override protected VoxelShape getOcclusionShape(BlockState s,BlockGetter world,BlockPos pos){return Shapes.empty();}
    @Override public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new PowerNodeBlockEntity(p,s);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l,BlockState s,BlockEntityType<T> type){
        return l.isClientSide?null:createTickerHelper(type,PowerContent.NODE.get(),(level,pos,state,be)->be.tick());
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level l,BlockPos p,Player player,BlockHitResult h){
        if(!l.isClientSide&&player instanceof ServerPlayer sp&&l.getBlockEntity(p) instanceof PowerNodeBlockEntity be){
            if(be.canConfigure(sp))sp.openMenu(be,p);else sp.displayClientMessage(net.minecraft.network.chat.Component.literal("无权配置此节点"),true);
        }
        return InteractionResult.sidedSuccess(l.isClientSide);
    }
    @Override public void setPlacedBy(Level l,BlockPos p,BlockState s,LivingEntity placer,ItemStack stack){
        if(!l.isClientSide&&placer instanceof Player player&&l.getBlockEntity(p) instanceof PowerNodeBlockEntity be)be.setOwner(player);
    }
}
