package dev.recursivecraft.schematic;

import appeng.worldgen.meteorite.MeteoriteStructurePiece;
import java.util.List;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.structures.*;

/** Saved generation boxes are routing metadata, not necessarily occupied geometry. */
public final class ProjectionStructureGeometry {
    private ProjectionStructureGeometry() {}
    public static BoundingBox bounds(StructurePiece piece) {
        var b=piece.getBoundingBox();
        if(piece instanceof MeteoriteStructurePiece meteor) {
            // AE2 19.2: core placement loops x/z [-8,8], y [-8,7]. The saved
            // 144x1x144 box routes crater generation and cannot identify the core.
            var p=meteor.getSettings().getPos();
            return new BoundingBox(p.getX()-8,p.getY()-8,p.getZ()-8,p.getX()+8,p.getY()+7,p.getZ()+8);
        }
        int below=piece instanceof DesertPyramidPiece?14:piece instanceof JungleTemplePiece?4:0;
        return new BoundingBox(b.minX(),b.minY()-below,b.minZ(),b.maxX(),b.maxY(),b.maxZ());
    }
    public static List<BoundingBox> pieces(StructureStart start) {
        return start.getPieces().stream().map(ProjectionStructureGeometry::bounds).toList();
    }
}
