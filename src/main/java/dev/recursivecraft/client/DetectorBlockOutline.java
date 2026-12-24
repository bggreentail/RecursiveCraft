package dev.recursivecraft.client;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;

/** Edges of the voxel union, not boxes around its individual members or its bounding cuboid. */
public final class DetectorBlockOutline {
    private DetectorBlockOutline() {}
    public record Segment(int x, int y, int z, int axis, int length, int color) {}

    public static List<Segment> build(Map<Integer, ? extends LongSet> colors) {
        var result = new ArrayList<Segment>();
        colors.forEach((color, occupied) -> buildColor(occupied, color, result));
        return List.copyOf(result);
    }

    private static void buildColor(LongSet occupied, int color, List<Segment> result) {
        var builder = new Builder(color);
        var iterator = occupied.iterator();
        while (iterator.hasNext()) {
            long packed = iterator.nextLong();
            int x = BlockPos.getX(packed), y = BlockPos.getY(packed), z = BlockPos.getZ(packed);
            builder.add(x, y, z, occupied::contains);
        }
        result.addAll(builder.finish());
    }

    /** Collect boundary edges directly; dense volumes need no per-block occupancy set. */
    static final class Builder {
        private final int color;
        private final LongSet[] edges = {new LongOpenHashSet(), new LongOpenHashSet(), new LongOpenHashSet()};
        Builder(int color) { this.color = color; }
        void add(int x, int y, int z, java.util.function.LongPredicate occupied) {
            long packed = BlockPos.asLong(x,y,z);
            boolean[] neighbors = {
                    occupied.test(BlockPos.asLong(x-1,y,z)), occupied.test(BlockPos.asLong(x+1,y,z)),
                    occupied.test(BlockPos.asLong(x,y-1,z)), occupied.test(BlockPos.asLong(x,y+1,z)),
                    occupied.test(BlockPos.asLong(x,y,z-1)), occupied.test(BlockPos.asLong(x,y,z+1))};
            for (int axis=0; axis<3; axis++) {
                int a=(axis+1)%3, b=(axis+2)%3;
                for (int sa=0;sa<2;sa++) for (int sb=0;sb<2;sb++) {
                    boolean na=neighbors[a*2+sa], nb=neighbors[b*2+sb];
                    // Two adjacent occupied quadrants form a flat face, not an outline edge.
                    if (na != nb) continue;
                    int da=sa*2-1, db=sb*2-1;
                    long diagonal=BlockPos.asLong(x+(a==0?da:0)+(b==0?db:0),
                            y+(a==1?da:0)+(b==1?db:0),z+(a==2?da:0)+(b==2?db:0));
                    boolean nd=occupied.test(diagonal);
                    // All four quadrants are interior. Diagonally touching blocks share one edge.
                    if (na && nd || !na && nd && packed>diagonal) continue;
                    edges[axis].add(BlockPos.asLong(x+(a==0?sa:0)+(b==0?sb:0),
                            y+(a==1?sa:0)+(b==1?sb:0),z+(a==2?sa:0)+(b==2?sb:0)));
                }
            }
        }
        List<Segment> finish() {
        var result = new ArrayList<Segment>();
        for (int axis=0;axis<3;axis++) {
            var units=edges[axis];var it=units.iterator();
            while(it.hasNext()) {
                long packed=it.nextLong();
                int x=BlockPos.getX(packed),y=BlockPos.getY(packed),z=BlockPos.getZ(packed);
                int dx=axis==0?1:0,dy=axis==1?1:0,dz=axis==2?1:0;
                if(units.contains(BlockPos.asLong(x-dx,y-dy,z-dz)))continue;
                int length=1;
                while(units.contains(BlockPos.asLong(x+dx*length,y+dy*length,z+dz*length)))length++;
                result.add(new Segment(x,y,z,axis,length,color));
            }
        }
        return result;
        }
    }
}
