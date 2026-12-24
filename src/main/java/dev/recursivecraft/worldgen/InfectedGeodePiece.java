package dev.recursivecraft.worldgen;

import java.lang.reflect.Proxy;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/** Plans the actual vanilla GeodeFeature once, then persists its palette and places only each chunk's slice. */
public final class InfectedGeodePiece extends StructurePiece {
    private final Map<BlockPos,BlockState> blocks;
    private InfectedGeodePiece(BlockPos origin,Map<BlockPos,BlockState> blocks){
        super(InfectedIsland.GEODE_PIECE.get(),0,new BoundingBox(origin.getX()-17,origin.getY()-17,origin.getZ()-17,origin.getX()+17,origin.getY()+17,origin.getZ()+17));
        this.blocks=Collections.unmodifiableMap(new LinkedHashMap<>(blocks));
    }
    public InfectedGeodePiece(StructurePieceSerializationContext context,CompoundTag tag){
        super(InfectedIsland.GEODE_PIECE.get(),tag);
        var palette=new ArrayList<BlockState>();var list=tag.getList("Palette",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++)palette.add(NbtUtils.readBlockState(context.registryAccess().lookupOrThrow(Registries.BLOCK),list.getCompound(i)));
        long[] positions=tag.getLongArray("Positions");int[] states=tag.getIntArray("States");
        if(positions.length!=states.length||positions.length==0)throw new IllegalArgumentException("Invalid geode blueprint lengths");
        var loaded=new LinkedHashMap<BlockPos,BlockState>();
        for(int i=0;i<positions.length;i++){
            if(states[i]<0||states[i]>=palette.size())throw new IllegalArgumentException("Invalid geode palette index");
            var pos=BlockPos.of(positions[i]);if(!boundingBox.isInside(pos))throw new IllegalArgumentException("Geode block outside bounds");
            loaded.put(pos,palette.get(states[i]));
        }
        blocks=Collections.unmodifiableMap(loaded);
    }
    public Map<BlockPos,BlockState> blocks(){return blocks;}
    public static InfectedGeodePiece plan(Structure.GenerationContext c,BlockPos origin,GeodeConfiguration config){
        var writes=new LinkedHashMap<BlockPos,BlockState>();
        // The vanilla distribution-point validity probes use the underlying noise terrain.
        // After the first write, use the local blueprint over stone, so generation of adjacent
        // chunks cannot change the cavity or random sequence on a later load.
        java.util.function.Function<BlockPos,BlockState> read=p->{
            var state=writes.get(p);if(state!=null)return state;
            if(writes.isEmpty())return c.chunkGenerator().getBaseColumn(p.getX(),p.getZ(),c.heightAccessor(),c.randomState()).getBlock(p.getY());
            return Blocks.STONE.defaultBlockState();
        };
        var level=(WorldGenLevel)Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),new Class<?>[]{WorldGenLevel.class},(proxy,method,args)->switch(method.getName()){
            case "getSeed"->c.seed();
            case "getBlockState"->read.apply((BlockPos)args[0]);
            case "getFluidState"->read.apply((BlockPos)args[0]).getFluidState();
            case "setBlock"->{writes.put(((BlockPos)args[0]).immutable(),(BlockState)args[1]);yield true;}
            case "scheduleTick"->null;
            default->throw new UnsupportedOperationException("Unexpected native geode operation: "+method);
        });
        boolean placed=new GeodeFeature(GeodeConfiguration.CODEC).place(new FeaturePlaceContext<>(Optional.empty(),level,c.chunkGenerator(),c.random(),origin,config));
        if(!placed||writes.values().stream().noneMatch(s->s.is(InfectedIsland.GEODE_LINING.get())))return null;
        return new InfectedGeodePiece(origin,writes);
    }
    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag){
        var palette=new ArrayList<BlockState>();var ids=new HashMap<BlockState,Integer>();
        long[] positions=new long[blocks.size()];int[] states=new int[blocks.size()];int index=0;
        for(var entry:blocks.entrySet()){
            int id=ids.computeIfAbsent(entry.getValue(),s->{palette.add(s);return palette.size()-1;});
            positions[index]=entry.getKey().asLong();states[index++]=id;
        }
        var list=new ListTag();palette.forEach(s->list.add(NbtUtils.writeBlockState(s)));
        tag.put("Palette",list);tag.putLongArray("Positions",positions);tag.putIntArray("States",states);
    }
    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,RandomSource random,BoundingBox box,ChunkPos chunk,BlockPos pos){
        for(var entry:blocks.entrySet()){
            var p=entry.getKey();if(!box.isInside(p)||level.getBlockState(p).is(BlockTags.FEATURES_CANNOT_REPLACE))continue;
            level.setBlock(p,entry.getValue(),2);
        }
    }
}
