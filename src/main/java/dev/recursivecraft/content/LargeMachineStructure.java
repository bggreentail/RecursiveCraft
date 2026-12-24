package dev.recursivecraft.content;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public final class LargeMachineStructure {
    private record Key(Level level,BlockPos pos) {}
    private static final Set<Key> REMOVING=new HashSet<>();
    private LargeMachineStructure() {}
    public static Iterable<BlockPos> volume(BlockPos core) {
        return BlockPos.betweenClosed(core.offset(-1,0,-1),core.offset(1,2,1));
    }
    public static Iterable<BlockPos> volume(BlockPos core, int size) {
        return size == 2 ? BlockPos.betweenClosed(core,core.offset(1,1,1)) : volume(core);
    }
    private static Iterable<BlockPos> volume(Level level, BlockPos core) {
        return volume(core, level.getBlockState(core).getBlock() instanceof LargeMachineBlock b ? b.structureSize() : 3);
    }
    public static boolean loaded(Level level,BlockPos core) {
        return level.hasChunksAt(core.offset(-1,0,-1),core.offset(1,2,1));
    }
    public static BlockPos controller(Level level,BlockPos pos) {
        BlockState state=level.getBlockState(pos);
        return state.getBlock() instanceof MachinePartBlock ? MachinePartBlock.controller(pos,state) : pos;
    }
    public static boolean canPlace(BlockPlaceContext context) {
        Level level=context.getLevel(); BlockPos core=context.getClickedPos(); Player player=context.getPlayer();
        if(!loaded(level,core))return false;
        int size = context.getItemInHand().getItem() instanceof net.minecraft.world.item.BlockItem item
                && item.getBlock() instanceof LargeMachineBlock machine ? machine.structureSize() : 3;
        for(BlockPos p:volume(core,size)) {
            if(level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)
                    || !level.getBlockState(p).canBeReplaced(context) || level.getBlockEntity(p)!=null
                    || (player!=null && (!level.mayInteract(player,p) || !player.mayUseItemAt(p,context.getClickedFace(),context.getItemInHand())))) return false;
        }
        return level.getEntities((net.minecraft.world.entity.Entity)null,size == 2 ? new AABB(core.getX(),core.getY(),core.getZ(),core.getX()+2,core.getY()+2,core.getZ()+2) : new AABB(core.getX()-1,core.getY(),core.getZ()-1,core.getX()+2,core.getY()+3,core.getZ()+2),
                entity->entity.blocksBuilding && !entity.isSpectator()).isEmpty();
    }
    public static boolean ready(Level level,BlockPos core) {
        if(!loaded(level,core))return false;
        BlockState state=level.getBlockState(core);
        if(!(state.getBlock() instanceof LargeMachineBlock))return false;
        if(!state.getValue(LargeMachineBlock.FORMED) && level instanceof ServerLevel server) form(server,core);
        return level.getBlockState(core).getValue(LargeMachineBlock.FORMED);
    }
    public static boolean complete(Level level,BlockPos core) {
        for(BlockPos p:volume(level,core))if(!p.equals(core) && !isPart(level,p,core))return false;
        return true;
    }
    private static boolean isPart(Level level,BlockPos p,BlockPos core) {
        BlockState state=level.getBlockState(p);
        return state.getBlock() instanceof MachinePartBlock && MachinePartBlock.controller(p,state).equals(core);
    }
    public static boolean form(ServerLevel level,BlockPos core) {
        if(!loaded(level,core) || !(level.getBlockState(core).getBlock() instanceof LargeMachineBlock))return false;
        // Legacy machines never overwrite neighbours. They remain paused until there is room.
        for(BlockPos p:volume(level,core))if(!p.equals(core) && !isPart(level,p,core)
                && (!level.getBlockState(p).canBeReplaced() || level.getBlockEntity(p)!=null
                || level.isOutsideBuildHeight(p) || !level.getWorldBorder().isWithinBounds(p)))return false;
        for(BlockPos p:volume(level,core))if(!p.equals(core) && !isPart(level,p,core)) {
            BlockState part=ModContent.MACHINE_PART.get().defaultBlockState()
                    .setValue(MachinePartBlock.X,p.getX()-core.getX()+1)
                    .setValue(MachinePartBlock.Y,p.getY()-core.getY())
                    .setValue(MachinePartBlock.Z,p.getZ()-core.getZ()+1);
            if(!level.setBlock(p,part,3)) {removeParts(level,core);return false;}
        }
        level.setBlock(core,level.getBlockState(core).setValue(LargeMachineBlock.FORMED,true),3);
        level.scheduleTick(core,level.getBlockState(core).getBlock(),20);
        return true;
    }
    public static void brokenPart(Level level,BlockPos core,boolean drops) {
        if(level.isClientSide || REMOVING.contains(new Key(level,core)) || !level.hasChunkAt(core))return;
        if(level.getBlockState(core).getBlock() instanceof LargeMachineBlock)level.destroyBlock(core,drops);
    }
    public static void removeParts(Level level,BlockPos core) {
        Key key=new Key(level,core.immutable()); if(!REMOVING.add(key))return;
        try {for(BlockPos p:volume(core))if(!p.equals(core) && level.hasChunkAt(p) && isPart(level,p,core)) {
            level.setBlock(p,Blocks.AIR.defaultBlockState(),3);
            level.invalidateCapabilities(p);
        }} finally {REMOVING.remove(key);}
    }
}
