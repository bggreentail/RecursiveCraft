package dev.recursivecraft.worldgen;
import java.util.*;
import it.unimi.dsi.fastutil.longs.*;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.levelgen.RandomState;

/** Deterministic center of each connected surface biome region, sampled on Minecraft's own quart grid. */
public final class InfectedIslandCenters {
    public record Island(int x,int z,double radius,int cells) {
        public boolean inChunk(int cx,int cz){return x>>4==cx&&z>>4==cz;}
        public double strength(long seed,int px,int pz){
            double distance=Math.hypot(px-x,pz-z);
            if(distance<24)return 1;
            return Math.clamp(1-distance/Math.max(48,radius*.92)+InfectedIsland.patch(seed,px,pz)*.32,0,1);
        }
    }
    private static final Map<RandomState,Map<BiomeSource,Index>> INDEXES=new WeakHashMap<>();
    private static synchronized Index index(BiomeSource source,RandomState state){
        return INDEXES.computeIfAbsent(state,k->new IdentityHashMap<>()).computeIfAbsent(source,k->new Index(source,state.sampler()));
    }
    public static Island at(BiomeSource source,RandomState state,int x,int z){
        if(!(source instanceof MultiNoiseBiomeSource))return null;
        return index(source,state).at(x>>2,z>>2);
    }
    public static Island centerInChunk(BiomeSource source,RandomState state,int cx,int cz){
        if(!(source instanceof MultiNoiseBiomeSource))return null;
        var index=index(source,state);
        for(int dx=0;dx<4;dx++)for(int dz=0;dz<4;dz++){
            var island=index.at((cx<<2)+dx,(cz<<2)+dz);
            if(island!=null&&island.inChunk(cx,cz))return island;
        }
        return null;
    }
    private static final class Index {
        final BiomeSource source;final net.minecraft.world.level.biome.Climate.Sampler sampler;
        final Long2ObjectMap<Island> byCell=new Long2ObjectOpenHashMap<>();
        final LinkedHashMap<Island,LongArrayList> retained=new LinkedHashMap<>(16,.75F,true);
        Index(BiomeSource source,net.minecraft.world.level.biome.Climate.Sampler sampler){this.source=source;this.sampler=sampler;}
        boolean infected(int x,int z){return source.getNoiseBiome(x,20,z,sampler).is(InfectedIsland.BIOME);}
        synchronized Island at(int x,int z){
            long key=ChunkPos.asLong(x,z);var cached=byCell.get(key);
            if(cached!=null){retained.get(cached);return cached;}
            if(!infected(x,z))return null;
            var cells=new LongArrayList();var visited=new LongOpenHashSet();var queue=new LongArrayFIFOQueue();
            queue.enqueue(key);visited.add(key);long sumX=0,sumZ=0;
            while(!queue.isEmpty()){
                long cell=queue.dequeueLong();int qx=ChunkPos.getX(cell),qz=ChunkPos.getZ(cell);
                if(!infected(qx,qz))continue;
                cells.add(cell);sumX+=qx;sumZ+=qz;
                for(int direction=0;direction<4;direction++){
                    int nx=qx+(direction==0?1:direction==1?-1:0),nz=qz+(direction==2?1:direction==3?-1:0);
                    long neighbor=ChunkPos.asLong(nx,nz);if(visited.add(neighbor))queue.enqueue(neighbor);
                }
            }
            double meanX=(double)sumX/cells.size(),meanZ=(double)sumZ/cells.size(),best=Double.MAX_VALUE;
            long center=key;
            for(long cell:cells){double distance=Math.pow(ChunkPos.getX(cell)-meanX,2)+Math.pow(ChunkPos.getZ(cell)-meanZ,2);
                if(distance<best||distance==best&&cell<center){best=distance;center=cell;}}
            int bx=ChunkPos.getX(center)*4+2,bz=ChunkPos.getZ(center)*4+2;double radius=0;
            for(long cell:cells)radius=Math.max(radius,Math.hypot(ChunkPos.getX(cell)*4+2-bx,ChunkPos.getZ(cell)*4+2-bz));
            var island=new Island(bx,bz,radius,cells.size());
            for(long cell:cells)byCell.put(cell,island);retained.put(island,cells);
            while(retained.size()>64){var old=retained.entrySet().iterator().next();for(long cell:old.getValue())byCell.remove(cell);retained.remove(old.getKey());}
            return island;
        }
    }
}
