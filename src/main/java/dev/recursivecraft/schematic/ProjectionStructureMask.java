package dev.recursivecraft.schematic;

import dev.recursivecraft.mixin.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pools.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;

/** Template occupancy, not a bounding box heuristic. Preparing it is tick-budgeted too. */
public final class ProjectionStructureMask {
    private record Part(List<StructureTemplate.StructureBlockInfo> blocks,BlockPos origin,StructurePlaceSettings settings) {}
    private final ArrayDeque<Part> parts=new ArrayDeque<>();
    private final BitSet solids=new BitSet(),air=new BitSet(),fluids=new BitSet();
    private final BoundingBox bounds;
    private int cursor;
    private ProjectionStructureMask(BoundingBox bounds) { this.bounds=bounds; }

    public static ProjectionStructureMask create(ServerLevel level,StructureStart start,BoundingBox bounds) {
        var mask=new ProjectionStructureMask(bounds);
        for(var piece:start.getPieces()) {
            if(piece instanceof net.minecraft.world.level.levelgen.structure.structures.DesertPyramidPiece
                    ||piece instanceof net.minecraft.world.level.levelgen.structure.structures.JungleTemplePiece) {
                mask.parts.add(new Part(ProjectionTempleRecorder.record(level,piece),BlockPos.ZERO,new StructurePlaceSettings()));
            } else if(piece instanceof appeng.worldgen.meteorite.MeteoriteStructurePiece meteor) {
                var settings=meteor.getSettings();var center=settings.getPos();
                var cells=new ArrayList<StructureTemplate.StructureBlockInfo>();
                double radius=settings.getMeteoriteRadius();
                for(int y=-8;y<8;y++)for(int z=-8;z<=8;z++)for(int x=-8;x<=8;x++) {
                    if(x*x*.7+y*y*(y>0?1.4:.8)+z*z*.7<radius*radius) {
                        var state=Math.abs(x)<=1&&Math.abs(z)<=1&&y>=0&&y<=1&&!(x==0&&y==0&&z==0)?Blocks.AIR.defaultBlockState():Blocks.STONE.defaultBlockState();
                        cells.add(new StructureTemplate.StructureBlockInfo(center.offset(x,y,z),state,null));
                    }
                }
                mask.parts.add(new Part(cells,BlockPos.ZERO,new StructurePlaceSettings()));
                mask.meteorBounds.add(ProjectionStructureGeometry.bounds(piece));
            } else if(piece instanceof TemplateStructurePiece template) {
                mask.add(template.template(),template.templatePosition(),template.placeSettings().copy());
            } else if(piece instanceof PoolElementStructurePiece pool) {
                mask.addPool(level,pool.getElement(),pool.getPosition(),pool.getRotation());
            } else throw unsupported();
        }
        if(mask.parts.isEmpty())throw unsupported();
        return mask;
    }
    private static IllegalStateException unsupported() {
        return new IllegalStateException("该结构暂不支持本体识别，请选择完整范围（原模式）");
    }
    private void addPool(ServerLevel level,StructurePoolElement element,BlockPos origin,Rotation rotation) {
        if(element instanceof EmptyPoolElement)return;
        if(element instanceof ListPoolElement list) {
            for(var child:((ProjectionPoolListAccessor)list).recursivecraft$elements())addPool(level,child,origin,rotation);
        } else if(element instanceof SinglePoolElement single) {
            // Terrain-matching processors move individual blocks vertically; a rigid mask
            // would silently capture the wrong positions. Keep the explicit legacy choice.
            if(single.getProjection()!=StructureTemplatePool.Projection.RIGID)throw unsupported();
            add(((ProjectionPoolAccessor)single).recursivecraft$template(level.getStructureManager()),origin,new StructurePlaceSettings().setRotation(rotation));
        } else throw unsupported();
    }
    private void add(StructureTemplate template,BlockPos origin,StructurePlaceSettings settings) {
        for(var palette:((ProjectionTemplateAccessor)template).recursivecraft$palettes())
            parts.add(new Part(palette.blocks(),origin.immutable(),settings));
    }
    public boolean advance(long deadline) {
        int examined=0;
        while(!parts.isEmpty()&&examined++<4096) {
            if((examined&31)==0&&System.nanoTime()>=deadline)return false;
            var part=parts.peek();
            if(cursor>=part.blocks().size()){parts.remove();cursor=0;continue;}
            var block=part.blocks().get(cursor++);
            var pos=StructureTemplate.calculateRelativePosition(part.settings(),block.pos()).offset(part.origin());
            if(!bounds.isInside(pos))continue;
            int index=((pos.getY()-bounds.minY())*bounds.getZSpan()+pos.getZ()-bounds.minZ())*bounds.getXSpan()+pos.getX()-bounds.minX();
            var state=block.state();
            if(state.is(Blocks.STRUCTURE_VOID)||state.is(Blocks.STRUCTURE_BLOCK))continue;
            if(state.is(Blocks.JIGSAW)) {
                String target=block.nbt()==null?"minecraft:air":block.nbt().getString("final_state");
                if(target.isBlank()||target.equals("minecraft:air")||target.equals("minecraft:structure_void"))continue;
            }
            if(state.isAir())air.set(index);
            else {solids.set(index);if(!state.getFluidState().isEmpty())fluids.set(index);}
        }
        return parts.isEmpty();
    }
    public boolean captures(int index,BlockState current) {
        if(!meteorBounds.isEmpty()) {
            var pos=new BlockPos(bounds.minX()+index%bounds.getXSpan(),bounds.minY()+index/(bounds.getXSpan()*bounds.getZSpan()),bounds.minZ()+index/bounds.getXSpan()%bounds.getZSpan());
            if(meteorBounds.stream().anyMatch(b->b.isInside(pos))) {
                // Actual AE core and its quartz buds; terrain/water in the crater is not the meteor.
                var id=net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(current.getBlock());
                return current.isAir()?solids.get(index)||air.get(index):id.getNamespace().equals("ae2")&&(solids.get(index)||air.get(index));
            }
        }
        if(solids.get(index))return !(current.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)||fluids.get(index);
        return air.get(index)&&current.isAir();
    }
    private final List<BoundingBox> meteorBounds=new ArrayList<>();
}
