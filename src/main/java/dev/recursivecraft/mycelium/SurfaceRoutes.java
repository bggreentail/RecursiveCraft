package dev.recursivecraft.mycelium;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** Face graph: every step traverses one unit via a shared block edge, never through a block. */
public final class SurfaceRoutes {
    public record Face(BlockPos block, Direction normal) {
        public Face { block=block.immutable(); }
        public Vec3 center(){return Vec3.atCenterOf(block).add(Vec3.atLowerCornerOf(normal.getNormal()).scale(.5));}
        public CompoundTag save(){var t=new CompoundTag();t.putLong("p",block.asLong());t.putInt("n",normal.ordinal());return t;}
        public static Face load(CompoundTag t){return new Face(BlockPos.of(t.getLong("p")),Direction.values()[Math.floorMod(t.getInt("n"),6)]);}
    }
    public static List<Face> neighbors(Face f,Predicate<Face> valid){
        var result=new ArrayList<Face>();
        for(var tangent:Direction.values()){
            if(tangent.getAxis()==f.normal.getAxis())continue;
            // Coplanar, convex edge, concave edge. Both endpoints must be exposed.
            for(var next:List.of(new Face(f.block.relative(tangent),f.normal),new Face(f.block,tangent),
                    new Face(f.block.relative(tangent).relative(f.normal),tangent.getOpposite())))
                if(valid.test(next))result.add(next);
        }
        return result;
    }
    public static Vec3 edge(Face a,Face b){
        if(a.normal==b.normal)return a.center().add(b.center()).scale(.5);
        if(a.block.equals(b.block))return Vec3.atCenterOf(a.block)
                .add(Vec3.atLowerCornerOf(a.normal.getNormal()).scale(.5)).add(Vec3.atLowerCornerOf(b.normal.getNormal()).scale(.5));
        return a.center().add(b.center()).scale(.5)
                .subtract(Vec3.atLowerCornerOf(a.normal.getNormal()).add(Vec3.atLowerCornerOf(b.normal.getNormal())).scale(.25));
    }
    /** Multi-source BFS; stable ties, bounded work. The returned order is machine -> tree. */
    public static List<Face> connect(List<Face> starts,Set<Face> targets,Predicate<Face> valid,BlockPos machine){
        var parent=new LinkedHashMap<Face,Face>();var depth=new HashMap<Face,Integer>();var queue=new ArrayDeque<Face>();
        for(var s:starts)if(valid.test(s)){parent.put(s,null);depth.put(s,0);queue.add(s);}
        while(!queue.isEmpty()&&parent.size()<8192){
            var face=queue.removeFirst();
            if(targets.contains(face)){
                var path=new ArrayList<Face>();for(var p=face;p!=null;p=parent.get(p))path.add(p);
                Collections.reverse(path);return path;
            }
            if(depth.get(face)>=24)continue;
            var candidates=neighbors(face,valid);
            // Continue straight first; shortest distance remains the primary criterion.
            candidates.sort(Comparator.comparingInt(n->n.normal==face.normal?0:1));
            for(var next:candidates){
                if(next.center().distanceToSqr(Vec3.atCenterOf(machine))>12*12||parent.containsKey(next))continue;
                parent.put(next,face);depth.put(next,depth.get(face)+1);queue.addLast(next);
            }
        }
        return List.of();
    }
    private SurfaceRoutes(){}
}
