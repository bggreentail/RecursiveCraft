package dev.recursivecraft.content;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

/** One machine face. Position alone must never identify an automation target. */
public record MossBusEndpoint(BlockPos pos, Direction face, ResourceLocation block) {
    public static final int LIMIT=64;
    public MossBusEndpoint {pos=pos.immutable();Objects.requireNonNull(face);Objects.requireNonNull(block);}
    public record Socket(BlockPos pos,Direction face){}
    public Socket socket(){return new Socket(pos,face);}
    public static MossBusEndpoint at(Level level,BlockPos pos,Direction face){return new MossBusEndpoint(pos,face,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()));}
    public boolean available(Level level){return level.hasChunkAt(pos)&&BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).equals(block);}
    public Vec3 center(){return Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.505));}
    public AABB faceBox(){
        var c=center();double x=face.getAxis()==Direction.Axis.X?.005:.495,y=face.getAxis()==Direction.Axis.Y?.005:.495,z=face.getAxis()==Direction.Axis.Z?.005:.495;
        return new AABB(c.x-x,c.y-y,c.z-z,c.x+x,c.y+y,c.z+z);
    }
    public static Vec3 pulse(Vec3 start,Vec3 end,long time,int index){return start.lerp(end,Math.floorMod(time+index*7L,80)/80.0);}
    public CompoundTag save(){var tag=new CompoundTag();tag.putLong("pos",pos.asLong());tag.putInt("face",face.ordinal());tag.putString("block",block.toString());return tag;}
    public static ListTag saveAll(Collection<MossBusEndpoint> endpoints){var list=new ListTag();endpoints.stream().limit(LIMIT).forEach(e->list.add(e.save()));return list;}
    public static List<MossBusEndpoint> loadAll(ListTag tags){
        var result=new LinkedHashMap<Socket,MossBusEndpoint>();
        for(int i=0;i<Math.min(tags.size(),LIMIT);i++){var tag=tags.getCompound(i);int side=tag.getInt("face");var id=ResourceLocation.tryParse(tag.getString("block"));
            if(!tag.contains("pos",Tag.TAG_LONG)||!tag.contains("face",Tag.TAG_INT)||side<0||side>=6||id==null)continue;
            var endpoint=new MossBusEndpoint(BlockPos.of(tag.getLong("pos")),Direction.values()[side],id);result.putIfAbsent(endpoint.socket(),endpoint);
        }return List.copyOf(result.values());
    }
    public static List<MossBusEndpoint> distinct(Collection<MossBusEndpoint> local,Collection<MossBusEndpoint> remote,int first){
        var map=new LinkedHashMap<Socket,MossBusEndpoint>();local.forEach(e->map.put(e.socket(),e));remote.forEach(e->map.putIfAbsent(e.socket(),e));
        var ordered=new ArrayList<>(map.values());if(!ordered.isEmpty())Collections.rotate(ordered,-Math.floorMod(first,ordered.size()));return ordered;
    }
    /** Same bounded adjacency for client preview and authoritative server selection. */
    public static List<BlockPos> chain(BlockPos origin,Predicate<BlockPos> accepted){
        var queue=new ArrayDeque<BlockPos>();var seen=new HashSet<BlockPos>();var result=new ArrayList<BlockPos>();queue.add(origin);seen.add(origin);
        while(!queue.isEmpty()&&result.size()<LIMIT){var pos=queue.removeFirst();if(!accepted.test(pos))continue;result.add(pos);
            for(var face:Direction.values()){var next=pos.relative(face);if(seen.size()<384&&seen.add(next))queue.addLast(next);}
        }return List.copyOf(result);
    }
}
