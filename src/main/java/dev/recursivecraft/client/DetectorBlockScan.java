package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** World reads stay on the client thread, bounded by both cell count and time per frame. */
final class DetectorBlockScan {
    private static final int CELLS_PER_STEP=8192;
    private static final long NANOS_PER_STEP=2_000_000L;
    private record Section(int x,int y,int z,LevelChunkSection state) { }
    private final ClientLevel level;
    private final BlockPos center;
    private final int radius;
    private final Map<ResourceLocation,Integer> targets;
    private final Map<Long,LevelChunk> chunks=new HashMap<>();
    private final List<Section> sections=new ArrayList<>();
    private final Map<Integer,DetectorBlockOutline.Builder> builders=new HashMap<>();
    private final Map<Long,Integer> uniform=new HashMap<>();
    private int sectionIndex,cellIndex;
    private boolean checkedSection;
    private CompletableFuture<List<DetectorBlockOutline.Segment>> merging;

    DetectorBlockScan(ClientLevel level,BlockPos center,int radius,Map<ResourceLocation,Integer> targets) {
        this.level=level;this.center=center.immutable();this.radius=radius;this.targets=targets;
        if(targets.isEmpty())return;
        for(int z=(center.getZ()-radius)>>4;z<=(center.getZ()+radius)>>4;z++)
            for(int x=(center.getX()-radius)>>4;x<=(center.getX()+radius)>>4;x++) {
                var chunk=level.getChunkSource().getChunk(x,z,ChunkStatus.FULL,false);
                if(chunk==null)continue;
                chunks.put(ChunkPos.asLong(x,z),chunk);
                var all=chunk.getSections();
                for(int i=0;i<all.length;i++) {
                    int y=level.getSectionYFromSectionIndex(i)<<4;
                    if(y>center.getY()+radius||y+15<center.getY()-radius||all[i].hasOnlyAir())continue;
                    sections.add(new Section(x<<4,y,z<<4,all[i]));
                }
            }
        sections.sort(Comparator.comparingLong(s->distance(s.x+8,s.y+8,s.z+8)));
    }
    private long distance(int x,int y,int z){long dx=x-center.getX(),dy=y-center.getY(),dz=z-center.getZ();return dx*dx+dy*dy+dz*dz;}
    private boolean contains(int x,int y,int z){return DetectorRange.contains(center.getX(),center.getY(),center.getZ(),x,y,z,radius);}
    private Integer color(net.minecraft.world.level.block.state.BlockState state){return targets.get(BuiltInRegistries.BLOCK.getKey(state.getBlock()));}
    private Integer at(int x,int y,int z) {
        if(!contains(x,y,z)||y<level.getMinBuildHeight()||y>=level.getMaxBuildHeight())return null;
        var chunk=chunks.get(ChunkPos.asLong(x>>4,z>>4));
        if(chunk==null)return null;
        return color(chunk.getSections()[level.getSectionIndex(y)].getBlockState(x&15,y&15,z&15));
    }
    private int uniformColor(int x,int y,int z) {
        long key=BlockPos.asLong(x>>4,y>>4,z>>4);
        return uniform.computeIfAbsent(key,ignored->{
            var chunk=chunks.get(ChunkPos.asLong(x>>4,z>>4));
            if(chunk==null||y<level.getMinBuildHeight()||y>=level.getMaxBuildHeight())return -1;
            var section=chunk.getSections()[level.getSectionIndex(y)];
            Integer first=color(section.getBlockState(0,0,0));
            return first!=null&&!section.maybeHas(state->!first.equals(color(state)))?first:-1;
        });
    }
    private boolean interior(Section s) {
        int color=uniformColor(s.x,s.y,s.z);
        if(color<0)return false;
        // The entire one-block neighborhood must be inside the radius, including diagonals.
        for(int x:new int[]{s.x-1,s.x+16})for(int y:new int[]{s.y-1,s.y+16})for(int z:new int[]{s.z-1,s.z+16})
            if(!contains(x,y,z))return false;
        for(int dx=-16;dx<=16;dx+=16)for(int dy=-16;dy<=16;dy+=16)for(int dz=-16;dz<=16;dz+=16)
            if(uniformColor(s.x+dx,s.y+dy,s.z+dz)!=color)return false;
        return true;
    }
    boolean advance() {
        if(merging!=null)return merging.isDone();
        long deadline=System.nanoTime()+NANOS_PER_STEP;
        int visited=0;
        while(sectionIndex<sections.size()&&visited<CELLS_PER_STEP&&System.nanoTime()<deadline) {
            Section section=sections.get(sectionIndex);
            if(!checkedSection) {
                checkedSection=true;
                if(!section.state.maybeHas(state->color(state)!=null)||interior(section)) {nextSection();continue;}
            }
            int index=cellIndex++,x=section.x+(index&15),y=section.y+(index>>8),z=section.z+((index>>4)&15);
            visited++;
            if(contains(x,y,z)) {
                Integer color=color(section.state.getBlockState(x&15,y&15,z&15));
                if(color!=null)builders.computeIfAbsent(color,DetectorBlockOutline.Builder::new).add(x,y,z,
                        packed->color.equals(at(BlockPos.getX(packed),BlockPos.getY(packed),BlockPos.getZ(packed))));
            }
            if(cellIndex==4096)nextSection();
        }
        if(sectionIndex<sections.size())return false;
        // Only immutable geometry is processed by the worker; it never reads the world.
        merging=CompletableFuture.supplyAsync(()->builders.values().stream().flatMap(b->b.finish().stream()).toList(),net.minecraft.Util.backgroundExecutor());
        return merging.isDone();
    }
    private void nextSection(){sectionIndex++;cellIndex=0;checkedSection=false;}
    List<DetectorBlockOutline.Segment> result(){return merging.join();}
}
