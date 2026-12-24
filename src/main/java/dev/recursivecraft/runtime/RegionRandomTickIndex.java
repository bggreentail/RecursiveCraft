package dev.recursivecraft.runtime;

import java.util.LinkedHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Incremental discovery of loaded random-tick blocks; never loads chunks or scans 128^3 at once. */
final class RegionRandomTickIndex {
    static final int MAX_CACHED_TARGETS=65_536;
    final LinkedHashSet<BlockPos> positions=new LinkedHashSet<>();
    private int sectionCursor,cellCursor;

    static final class Budget {
        int cells=8192;
        final long deadline=System.nanoTime()+2_000_000;
        boolean available(){return cells>0&&System.nanoTime()<deadline;}
    }

    void discover(ServerLevel level,BlockPos min,BlockPos max,Budget budget) {
        int firstY=Math.max(level.getMinSection(),min.getY()>>4),lastY=Math.min(level.getMaxSection()-1,max.getY()>>4);
        if(firstY>lastY)return;
        int xs=(max.getX()>>4)-(min.getX()>>4)+1,zs=(max.getZ()>>4)-(min.getZ()>>4)+1;
        int sections=xs*zs*(lastY-firstY+1),completed=0;
        var pos=new BlockPos.MutableBlockPos();
        while(completed<sections&&budget.available()) {
            sectionCursor=Math.floorMod(sectionCursor,sections);
            int cx=(min.getX()>>4)+sectionCursor%xs,cz=(min.getZ()>>4)+sectionCursor/xs%zs,sy=firstY+sectionCursor/(xs*zs);
            var chunk=level.getChunkSource().getChunkNow(cx,cz);
            var section=chunk==null?null:chunk.getSection(level.getSectionIndex(sy<<4));
            if(section==null||section.hasOnlyAir()||!section.isRandomlyTicking()
                    &&!section.maybeHas(RegionHarvestService::harvestable)) {
                budget.cells--;sectionCursor++;cellCursor=0;completed++;continue;
            }
            while(cellCursor<4096&&budget.available()) {
                int cell=cellCursor++;budget.cells--;
                int x=cell&15,z=(cell>>4)&15,y=(cell>>8)&15;
                pos.set((cx<<4)+x,(sy<<4)+y,(cz<<4)+z);
                if(pos.getX()<min.getX()||pos.getX()>max.getX()||pos.getY()<min.getY()||pos.getY()>max.getY()
                        ||pos.getZ()<min.getZ()||pos.getZ()>max.getZ())continue;
                var state=section.getBlockState(x,y,z);
                if(RegionHarvestService.candidate(state)&&!state.hasBlockEntity()) {
                    if(!positions.contains(pos)) {
                        if(positions.size()>=MAX_CACHED_TARGETS)positions.removeFirst();
                        positions.add(pos.immutable());
                    }
                } else positions.remove(pos);
            }
            if(cellCursor==4096){sectionCursor++;cellCursor=0;completed++;}
        }
    }
}
