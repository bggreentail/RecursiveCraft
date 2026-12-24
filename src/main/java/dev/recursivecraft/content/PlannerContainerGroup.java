package dev.recursivecraft.content;

import java.lang.reflect.Method;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;

/** Shared physical inventory identity and outline. Never loads chunks or serializes inventory NBT. */
public final class PlannerContainerGroup {
    public record Group(BlockPos anchor,AABB bounds,boolean complete) {}
    public static final int SEARCH_BLOCKS=512, LIMIT=64;
    private record VaultMethods(Method controller,Method width,Method length,Method axis) {}
    private static final ClassValue<Optional<VaultMethods>> VAULT=new ClassValue<>(){
        @Override protected Optional<VaultMethods> computeValue(Class<?> type){
            boolean vault=false;for(Class<?> c=type;c!=null;c=c.getSuperclass())
                if(c.getName().equals("com.simibubi.create.content.logistics.vault.ItemVaultBlockEntity"))vault=true;
            if(!vault)return Optional.empty();
            try{return Optional.of(new VaultMethods(type.getMethod("getController"),type.getMethod("getWidth"),type.getMethod("getHeight"),type.getMethod("getMainConnectionAxis")));}
            catch(ReflectiveOperationException ignored){return Optional.empty();}
        }
    };
    private PlannerContainerGroup(){}
    public static boolean destroyed(boolean loaded,java.util.function.BooleanSupplier sameBlock){return loaded&&!sameBlock.getAsBoolean();}
    public static Group single(BlockPos pos,boolean complete){return new Group(pos.immutable(),new AABB(pos),complete);}
    public static Group chest(BlockPos a,BlockPos b,boolean complete){
        return new Group(a.compareTo(b)<=0?a.immutable():b.immutable(),new AABB(a).minmax(new AABB(b)),complete);
    }
    public static Group vault(BlockPos root,int width,int length,Direction.Axis axis,boolean complete){
        if(width<1||length<1||width>64||length>512||(long)width*width*length>4096||axis==Direction.Axis.Y)
            return single(root,false);
        int x=axis==Direction.Axis.X?length:width,z=axis==Direction.Axis.Z?length:width;
        return new Group(root.immutable(),new AABB(root.getX(),root.getY(),root.getZ(),root.getX()+x,root.getY()+width,root.getZ()+z),complete);
    }
    public static Group resolve(Level level,BlockPos pos){
        if(!level.hasChunkAt(pos))return single(pos,false);
        var state=level.getBlockState(pos);
        if(state.getBlock() instanceof ChestBlock&&state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE){
            var other=pos.relative(ChestBlock.getConnectedDirection(state));
            if(!level.hasChunkAt(other))return chest(pos,other,false);
            var partner=level.getBlockState(other);
            if(partner.is(state.getBlock())&&partner.getValue(ChestBlock.TYPE)!=ChestType.SINGLE
                    &&other.relative(ChestBlock.getConnectedDirection(partner)).equals(pos))return chest(pos,other,true);
            return single(pos,false);
        }
        BlockEntity be=level.getBlockEntity(pos);if(be==null)return single(pos,true);
        var methods=VAULT.get(be.getClass());if(methods.isEmpty())return single(pos,true);
        try{
            var api=methods.get();var root=(BlockPos)api.controller.invoke(be);
            if(root==null||!level.hasChunkAt(root))return single(pos,false);
            var controller=level.getBlockEntity(root);
            if(controller==null||!be.getClass().isInstance(controller))return single(pos,false);
            var group=vault(root,(Integer)api.width.invoke(controller),(Integer)api.length.invoke(controller),(Direction.Axis)api.axis.invoke(controller),true);
            if(!group.bounds.contains(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)||!group.complete)return single(pos,false);
            var box=group.bounds;
            for(int x=(int)box.minX>>4;x<=((int)box.maxX-1)>>4;x++)
                for(int z=(int)box.minZ>>4;z<=((int)box.maxZ-1)>>4;z++)
                    if(!level.hasChunk(x,z))return new Group(group.anchor,box,false);
            return group;
        }catch(ReflectiveOperationException|RuntimeException ignored){return single(pos,false);}
    }
    /** One representative per whole inventory, while traversing through every member of a large vault. */
    public static List<BlockPos> chain(BlockPos origin,Function<BlockPos,Group> accepted){
        var queue=new ArrayDeque<BlockPos>();var seen=new HashSet<BlockPos>();var result=new LinkedHashMap<BlockPos,BlockPos>();
        queue.add(origin.immutable());seen.add(origin);int examined=0;
        while(!queue.isEmpty()&&examined++<SEARCH_BLOCKS&&result.size()<LIMIT){
            var pos=queue.removeFirst();var group=accepted.apply(pos);if(group==null||!group.complete)continue;
            result.putIfAbsent(group.anchor,pos);
            for(var face:Direction.values()){var next=pos.relative(face);if(seen.add(next))queue.addLast(next);}
        }
        return List.copyOf(result.values());
    }
    public static List<BlockPos> chain(Level level,BlockPos origin,BlockPos player){
        if(!level.hasChunkAt(origin))return List.of();var block=level.getBlockState(origin).getBlock();
        return chain(origin,pos->player.distSqr(pos)<=64&&level.hasChunkAt(pos)&&level.getBlockState(pos).is(block)?resolve(level,pos):null);
    }
}
