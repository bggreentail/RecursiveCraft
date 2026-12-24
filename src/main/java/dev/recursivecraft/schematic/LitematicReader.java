package dev.recursivecraft.schematic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Merges every region of a Litematica file, including negative-size regions. */
public final class LitematicReader {
    private LitematicReader() {
    }

    public static Schematic read(CompoundTag root, HolderLookup.Provider registries) {
        CompoundTag regionsTag = root.getCompound("Regions");
        if (regionsTag.isEmpty()) return null;
        List<Region> regions = new ArrayList<>();
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;

        for (String key : regionsTag.getAllKeys().stream().sorted().toList()) {
            CompoundTag tag = regionsTag.getCompound(key);
            int[] size = vector(tag, "Size");
            if (size.length != 3 || size[0] == 0 || size[1] == 0 || size[2] == 0) continue;
            int[] position = vector(tag, "Position");
            if (position.length != 3) position = new int[]{0, 0, 0};
            Region region = new Region(tag, position, size);
            regions.add(region);
            minX = Math.min(minX, region.minX());
            minY = Math.min(minY, region.minY());
            minZ = Math.min(minZ, region.minZ());
            maxX = Math.max(maxX, region.maxX());
            maxY = Math.max(maxY, region.maxY());
            maxZ = Math.max(maxZ, region.maxZ());
        }
        if (regions.isEmpty()) return null;

        int width = maxX - minX + 1;
        int height = maxY - minY + 1;
        int length = maxZ - minZ + 1;
        int total = SchematicReader.checkedTotal(width, height, length);
        List<BlockState> palette = new ArrayList<>();
        palette.add(Blocks.AIR.defaultBlockState());
        Map<BlockState, Integer> paletteIndices = new HashMap<>();
        paletteIndices.put(Blocks.AIR.defaultBlockState(), 0);
        int[] blocks = new int[total];
        Arrays.fill(blocks, 0);
        List<Schematic.BlockEntity> blockEntities = new ArrayList<>();
        for (Region region : regions) {
            ListTag paletteTag = region.tag().getList("BlockStatePalette", Tag.TAG_COMPOUND);
            if (paletteTag.isEmpty()) continue;
            List<BlockState> localPalette = new ArrayList<>(paletteTag.size());
            for (int i = 0; i < paletteTag.size(); i++) {
                localPalette.add(SchematicReader.readPaletteState(
                        paletteTag.getCompound(i), registries));
            }
            int localWidth = Math.abs(region.size()[0]);
            int localHeight = Math.abs(region.size()[1]);
            int localLength = Math.abs(region.size()[2]);
            int[] local = SchematicBitPacking.unpackLong(
                    region.tag().getLongArray("BlockStates"),
                    localWidth * localHeight * localLength, localPalette.size());
            for (int y = 0; y < localHeight; y++) {
                for (int z = 0; z < localLength; z++) {
                    for (int x = 0; x < localWidth; x++) {
                        int localIndex = (y * localLength + z) * localWidth + x;
                        int paletteIndex = local[localIndex];
                        BlockState state = paletteIndex >= 0 && paletteIndex < localPalette.size()
                                ? localPalette.get(paletteIndex) : Blocks.AIR.defaultBlockState();
                        int worldX = region.coordinate(0, x) - minX;
                        int worldY = region.coordinate(1, y) - minY;
                        int worldZ = region.coordinate(2, z) - minZ;
                        int target = (worldY * length + worldZ) * width + worldX;
                        blocks[target] = paletteIndices.computeIfAbsent(state, ignored -> {
                            palette.add(state);
                            return palette.size() - 1;
                        });
                    }
                }
            }
            readBlockEntities(region, minX, minY, minZ, blockEntities);
        }
        return SchematicReader.assemble(width, height, length, palette, blocks, blockEntities);
    }

    private static void readBlockEntities(
            Region region, int minX, int minY, int minZ, List<Schematic.BlockEntity> output) {
        ListTag entries = region.tag().getList("TileEntities", Tag.TAG_COMPOUND);
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag nbt = entries.getCompound(i).copy();
            int[] pos = vector(nbt, "Pos");
            if (pos.length != 3) {
                pos = new int[]{nbt.getInt("x"), nbt.getInt("y"), nbt.getInt("z")};
            }
            int x = normalizeEntityCoordinate(region, 0, pos[0]) - minX;
            int y = normalizeEntityCoordinate(region, 1, pos[1]) - minY;
            int z = normalizeEntityCoordinate(region, 2, pos[2]) - minZ;
            output.add(new Schematic.BlockEntity(new BlockPos(x, y, z), nbt));
        }
    }

    private static int normalizeEntityCoordinate(Region region, int axis, int value) {
        int extent = Math.abs(region.size()[axis]);
        if (value >= 0 && value < extent) return region.coordinate(axis, value);
        return value;
    }

    /** Litematica 1.21 writes vectors as compounds; older builds may use int arrays. */
    private static int[] vector(CompoundTag parent, String key) {
        if (parent.contains(key, Tag.TAG_INT_ARRAY)) return parent.getIntArray(key);
        if (parent.contains(key, Tag.TAG_COMPOUND)) {
            CompoundTag vector = parent.getCompound(key);
            return new int[]{vector.getInt("x"), vector.getInt("y"), vector.getInt("z")};
        }
        return new int[0];
    }

    private record Region(CompoundTag tag, int[] position, int[] size) {
        int coordinate(int axis, int local) {
            return position[axis] + (size[axis] > 0 ? local : -local);
        }

        int minX() { return Math.min(position[0], coordinate(0, Math.abs(size[0]) - 1)); }
        int minY() { return Math.min(position[1], coordinate(1, Math.abs(size[1]) - 1)); }
        int minZ() { return Math.min(position[2], coordinate(2, Math.abs(size[2]) - 1)); }
        int maxX() { return Math.max(position[0], coordinate(0, Math.abs(size[0]) - 1)); }
        int maxY() { return Math.max(position[1], coordinate(1, Math.abs(size[1]) - 1)); }
        int maxZ() { return Math.max(position[2], coordinate(2, Math.abs(size[2]) - 1)); }
    }
}
