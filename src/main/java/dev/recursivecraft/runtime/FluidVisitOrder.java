package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Nonoverlapping 3x3x3 tiles; resume the same tile after budget exhaustion. */
final class FluidVisitOrder {
    static final int EDGE=3, VOLUME=EDGE*EDGE*EDGE;
    private final int radius;
    private final List<BlockPos> seeds=new ArrayList<>();
    private final ArrayDeque<BlockPos> frontier=new ArrayDeque<>(), cells=new ArrayDeque<>();
    private final Set<BlockPos> queued=new HashSet<>(), visited=new HashSet<>();
    private BlockPos center, activeTile;
    private Object dimension;
    private int cursor;
    FluidVisitOrder(int radius){
        this.radius=radius;
        int extent=(radius+1)/EDGE;
        for(int x=-extent;x<=extent;x++)for(int y=-extent;y<=extent;y++)for(int z=-extent;z<=extent;z++)seeds.add(new BlockPos(x*EDGE,y*EDGE,z*EDGE));
        seeds.sort(Comparator.comparingInt(p->p.getX()*p.getX()+p.getY()*p.getY()+p.getZ()*p.getZ()));
    }
    void center(BlockPos position,Object dimension){
        if(!position.equals(center)||!Objects.equals(dimension,this.dimension)){
            center=position.immutable();this.dimension=dimension;frontier.clear();queued.clear();visited.clear();cells.clear();cursor=0;
        }
    }
    int remainingInBatch(){ensureBatch();return cells.size();}
    BlockPos next(){ensureBatch();return cells.removeFirst();}
    private void ensureBatch(){
        if(!cells.isEmpty())return;
        BlockPos tile=null;
        while(tile==null){
            BlockPos candidate;
            if(!frontier.isEmpty()){candidate=frontier.removeFirst();queued.remove(candidate);}
            else {
                if(cursor==seeds.size()){cursor=0;visited.clear();}
                candidate=seeds.get(cursor++);
            }
            if(visited.add(candidate))tile=candidate;
        }
        activeTile=tile;
        var points=new ArrayList<BlockPos>();
        for(int x=-1;x<=1;x++)for(int y=-1;y<=1;y++)for(int z=-1;z<=1;z++){
            var offset=tile.offset(x,y,z);
            if(Math.abs(offset.getX())<=radius&&Math.abs(offset.getY())<=radius&&Math.abs(offset.getZ())<=radius)points.add(center.offset(offset));
        }
        points.sort(Comparator.comparingInt(p->p.distManhattan(center.offset(activeTile))));
        cells.addAll(points);
    }
    void drained(BlockPos position){
        for(var face:Direction.values()){
            var tile=activeTile.relative(face,EDGE);
            if(Math.abs(tile.getX())<=radius+1&&Math.abs(tile.getY())<=radius+1&&Math.abs(tile.getZ())<=radius+1
                    &&!visited.contains(tile)&&queued.add(tile))frontier.addLast(tile);
        }
    }
}
