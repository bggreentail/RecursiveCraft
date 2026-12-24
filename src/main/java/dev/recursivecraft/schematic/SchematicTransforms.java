package dev.recursivecraft.schematic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/** Coordinate and block-state transforms shared by GUI preview, hologram and server placement. */
public final class SchematicTransforms {
    private SchematicTransforms() {
    }

    public static Schematic transform(Schematic source, int quarterTurns, boolean mirrorX, boolean mirrorZ) {
        int turns = Math.floorMod(quarterTurns, 4);
        if (turns == 0 && !mirrorX && !mirrorZ) return source;

        int targetWidth = (turns & 1) == 0 ? source.width() : source.length();
        int targetLength = (turns & 1) == 0 ? source.length() : source.width();
        int[] transformed = new int[targetWidth * source.height() * targetLength];

        List<BlockState> palette = new ArrayList<>();
        for (BlockState state : source.palette()) {
            BlockState next = state;
            if (mirrorX) next = next.mirror(Mirror.FRONT_BACK);
            if (mirrorZ) next = next.mirror(Mirror.LEFT_RIGHT);
            next = next.rotate(rotation(turns));
            palette.add(next);
        }

        for (int y = 0; y < source.height(); y++) {
            for (int z = 0; z < source.length(); z++) {
                for (int x = 0; x < source.width(); x++) {
                    BlockPos next = position(source, x, y, z, turns, mirrorX, mirrorZ);
                    int index = (next.getY() * targetLength + next.getZ()) * targetWidth + next.getX();
                    transformed[index] = source.blockAt(x, y, z);
                }
            }
        }

        List<Schematic.BlockEntity> blockEntities = new ArrayList<>();
        for (Schematic.BlockEntity entry : source.blockEntities()) {
            BlockPos pos = entry.pos();
            blockEntities.add(new Schematic.BlockEntity(
                    position(source, pos.getX(), pos.getY(), pos.getZ(), turns, mirrorX, mirrorZ),
                    entry.nbt()));
        }
        return new Schematic(targetWidth, source.height(), targetLength, palette, transformed,
                source.materials(), blockEntities);
    }

    private static BlockPos position(
            Schematic source, int x, int y, int z, int turns, boolean mirrorX, boolean mirrorZ) {
        int mx = mirrorX ? source.width() - 1 - x : x;
        int mz = mirrorZ ? source.length() - 1 - z : z;
        return switch (turns) {
            case 1 -> new BlockPos(source.length() - 1 - mz, y, mx);
            case 2 -> new BlockPos(source.width() - 1 - mx, y, source.length() - 1 - mz);
            case 3 -> new BlockPos(mz, y, source.width() - 1 - mx);
            default -> new BlockPos(mx, y, mz);
        };
    }

    private static Rotation rotation(int turns) {
        return switch (turns) {
            case 1 -> Rotation.CLOCKWISE_90;
            case 2 -> Rotation.CLOCKWISE_180;
            case 3 -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }
}
