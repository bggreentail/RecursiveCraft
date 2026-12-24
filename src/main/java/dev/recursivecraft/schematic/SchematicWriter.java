package dev.recursivecraft.schematic;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Captures a world AABB and serializes it to a Sponge-style v2 schematic. */
public final class SchematicWriter {
    private SchematicWriter() {
    }

    public static Schematic capture(ServerLevel level, BlockPos a, BlockPos b) {
        int minX = Math.min(a.getX(), b.getX());
        int minY = Math.min(a.getY(), b.getY());
        int minZ = Math.min(a.getZ(), b.getZ());
        int width = Math.abs(a.getX() - b.getX()) + 1;
        int height = Math.abs(a.getY() - b.getY()) + 1;
        int length = Math.abs(a.getZ() - b.getZ()) + 1;

        List<BlockState> palette = new ArrayList<>();
        palette.add(Blocks.AIR.defaultBlockState());
        Map<BlockState, Integer> paletteIndex = new HashMap<>();
        paletteIndex.put(Blocks.AIR.defaultBlockState(), 0);

        int[] blocks = new int[width * height * length];
        Map<Item, Long> materials = new LinkedHashMap<>();
        List<Schematic.BlockEntity> blockEntities = new ArrayList<>();

        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    BlockPos pos = new BlockPos(minX + x, minY + y, minZ + z);
                    BlockState state = ProjectionLootrCapture.block(level.getBlockState(pos));
                    int index = paletteIndex.computeIfAbsent(state, ignored -> {
                        palette.add(state);
                        return palette.size() - 1;
                    });
                    blocks[(y * length + z) * width + x] = index;
                    if (state.isAir()) continue;
                    Item item = state.getBlock().asItem();
                    if (!new ItemStack(item).isEmpty()) materials.merge(item, 1L, Long::sum);
                    BlockEntity blockEntity = level.getBlockEntity(pos);
                    if (blockEntity != null) {
                        CompoundTag nbt = ProjectionLootrCapture.blockEntity(
                                blockEntity.saveWithFullMetadata(level.registryAccess()), state);
                        nbt.putInt("x", x);
                        nbt.putInt("y", y);
                        nbt.putInt("z", z);
                        blockEntities.add(new Schematic.BlockEntity(new BlockPos(x, y, z), nbt));
                    }
                }
            }
        }
        return new Schematic(width, height, length, List.copyOf(palette), blocks,
                Map.copyOf(materials), List.copyOf(blockEntities));
    }

    /**
     * Captures the generated result of a structure, but only inside its actual
     * piece boxes. StructureStart#getBoundingBox may be enlarged for terrain
     * adaptation and also includes empty gaps between distant pieces; treating
     * that whole AABB as blueprint air would erase unrelated terrain later.
     * STRUCTURE_VOID is therefore used as an internal "outside the structure"
     * sentinel while genuine air inside a piece remains meaningful blueprint air.
     */
    public static Schematic captureStructure(ServerLevel level, List<net.minecraft.world.level.levelgen.structure.BoundingBox> pieces) {
        if (pieces == null || pieces.isEmpty()) {
            throw new IllegalArgumentException("结构没有可捕获的 Piece");
        }
        int minX = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::minX).min().orElseThrow();
        int minY = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::minY).min().orElseThrow();
        int minZ = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::minZ).min().orElseThrow();
        int maxX = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::maxX).max().orElseThrow();
        int maxY = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::maxY).max().orElseThrow();
        int maxZ = pieces.stream().mapToInt(net.minecraft.world.level.levelgen.structure.BoundingBox::maxZ).max().orElseThrow();
        int width = maxX - minX + 1;
        int height = maxY - minY + 1;
        int length = maxZ - minZ + 1;
        int total = Math.toIntExact((long) width * height * length);

        List<BlockState> palette = new ArrayList<>();
        palette.add(Blocks.AIR.defaultBlockState());
        palette.add(Blocks.STRUCTURE_VOID.defaultBlockState());
        Map<BlockState, Integer> paletteIndex = new HashMap<>();
        paletteIndex.put(Blocks.AIR.defaultBlockState(), 0);
        paletteIndex.put(Blocks.STRUCTURE_VOID.defaultBlockState(), 1);

        int[] blocks = new int[total];
        java.util.Arrays.fill(blocks, 1);
        boolean[] included = new boolean[total];
        for (var piece : pieces) {
            for (int y = Math.max(minY, piece.minY()); y <= Math.min(maxY, piece.maxY()); y++) {
                for (int z = Math.max(minZ, piece.minZ()); z <= Math.min(maxZ, piece.maxZ()); z++) {
                    for (int x = Math.max(minX, piece.minX()); x <= Math.min(maxX, piece.maxX()); x++) {
                        included[((y - minY) * length + (z - minZ)) * width + (x - minX)] = true;
                    }
                }
            }
        }

        Map<Item, Long> materials = new LinkedHashMap<>();
        List<Schematic.BlockEntity> blockEntities = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            for (int z = 0; z < length; z++) {
                for (int x = 0; x < width; x++) {
                    int flatIndex = (y * length + z) * width + x;
                    if (!included[flatIndex]) continue;
                    BlockPos pos = new BlockPos(minX + x, minY + y, minZ + z);
                    BlockState state = ProjectionLootrCapture.block(level.getBlockState(pos));
                    int paletteValue = paletteIndex.computeIfAbsent(state, ignored -> {
                        palette.add(state);
                        return palette.size() - 1;
                    });
                    blocks[flatIndex] = paletteValue;
                    if (state.isAir()) continue;
                    Item item = state.getBlock().asItem();
                    if (!new ItemStack(item).isEmpty()) materials.merge(item, 1L, Long::sum);
                    BlockEntity blockEntity = level.getBlockEntity(pos);
                    if (blockEntity != null) {
                        CompoundTag nbt = ProjectionLootrCapture.blockEntity(
                                blockEntity.saveWithFullMetadata(level.registryAccess()), state);
                        nbt.putInt("x", x);
                        nbt.putInt("y", y);
                        nbt.putInt("z", z);
                        blockEntities.add(new Schematic.BlockEntity(new BlockPos(x, y, z), nbt));
                    }
                }
            }
        }
        return new Schematic(width, height, length, List.copyOf(palette), blocks,
                Map.copyOf(materials), List.copyOf(blockEntities));
    }

    public static void write(Schematic schematic, Path path) throws IOException {
        CompoundTag root = new CompoundTag();
        root.putInt("Version", 2);
        root.putInt("DataVersion",
                SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        root.putShort("Width", (short) schematic.width());
        root.putShort("Height", (short) schematic.height());
        root.putShort("Length", (short) schematic.length());
        root.putIntArray("Offset", new int[]{0, 0, 0});

        CompoundTag palette = new CompoundTag();
        for (int i = 0; i < schematic.palette().size(); i++) {
            palette.putInt(BlockStateParser.serialize(schematic.palette().get(i)), i);
        }
        root.put("Palette", palette);

        root.putByteArray("BlockData", SchematicBitPacking.packVarInts(schematic.blocks()));

        root.put("BlockEntities", encodeBlockEntities(schematic.blockEntities()));
        NbtIo.writeCompressed(root, path);
    }

    static ListTag encodeBlockEntities(List<Schematic.BlockEntity> entries) {
        ListTag blockEntities = new ListTag();
        for (Schematic.BlockEntity blockEntity : entries) {
            CompoundTag nbt = blockEntity.nbt().copy();
            nbt.putIntArray("Pos", new int[]{
                    blockEntity.pos().getX(), blockEntity.pos().getY(), blockEntity.pos().getZ()});
            blockEntities.add(nbt);
        }
        return blockEntities;
    }
}
