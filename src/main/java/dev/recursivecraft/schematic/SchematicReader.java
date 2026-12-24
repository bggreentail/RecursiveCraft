package dev.recursivecraft.schematic;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;

/** Reads Sponge schematic v1-v3, Litematica and vanilla structure files. */
public final class SchematicReader {
    private static final int MAX_BLOCKS = 16_777_216;

    private SchematicReader() {
    }

    public static Schematic read(Path path, HolderLookup.Provider registries) throws IOException {
        try (InputStream in = Files.newInputStream(path)) {
            return read(NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()), registries);
        }
    }

    /** Reads a schematic by dispatching on extension and NBT structure. Returns null for invalid files. */
    public static Schematic readAny(Path path, HolderLookup.Provider registries) {
        try {
            return readAnyOrThrow(path, registries);
        } catch (IOException | RuntimeException error) {
            RecursiveCraftMod.LOGGER.warn("Unable to read schematic {}: {}", path, error.getMessage());
            return null;
        }
    }

    public static Schematic readAnyOrThrow(Path path, HolderLookup.Provider registries) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        try (InputStream in = Files.newInputStream(path)) {
            CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            if (name.endsWith(".litematic") || root.contains("Regions", Tag.TAG_COMPOUND)) {
                Schematic result = LitematicReader.read(root, registries);
                if (result == null) throw new IOException("Litematic 没有可读取的区域");
                return result;
            }
            if (name.endsWith(".nbt") || isVanillaStructure(root)) {
                return VanillaStructureReader.read(root, registries);
            }
            return read(root, registries);
        }
    }

    public static Schematic read(CompoundTag source, HolderLookup.Provider registries) {
        CompoundTag root = source.contains("Schematic", Tag.TAG_COMPOUND)
                ? source.getCompound("Schematic") : source;
        int version = root.getInt("Version");
        CompoundTag blocksRoot = version >= 3 && root.contains("Blocks", Tag.TAG_COMPOUND)
                ? root.getCompound("Blocks") : root;

        int width = root.getInt("Width");
        int height = root.getInt("Height");
        int length = root.getInt("Length");
        int total = checkedTotal(width, height, length);

        CompoundTag paletteTag = blocksRoot.getCompound("Palette");
        if (paletteTag.isEmpty()) {
            throw new IllegalArgumentException("Sponge 蓝图缺少调色板；旧 MCEdit .schematic 不受支持");
        }
        int paletteSize = paletteTag.size();
        for (String name : paletteTag.getAllKeys()) {
            paletteSize = Math.max(paletteSize, paletteTag.getInt(name) + 1);
        }
        List<BlockState> palette = new ArrayList<>(java.util.Collections.nCopies(
                Math.max(1, paletteSize), Blocks.AIR.defaultBlockState()));
        for (String name : paletteTag.getAllKeys()) {
            int index = paletteTag.getInt(name);
            if (index >= 0 && index < palette.size()) {
                palette.set(index, parseBlockState(name, registries));
            }
        }

        byte[] data = blocksRoot.contains("Data", Tag.TAG_BYTE_ARRAY)
                ? blocksRoot.getByteArray("Data") : blocksRoot.getByteArray("BlockData");
        int[] blocks = SchematicBitPacking.unpackVarInts(data, total);
        for (int index : blocks) {
            if (index < 0 || index >= palette.size()) {
                throw new IllegalArgumentException("蓝图引用了不存在的调色板索引 " + index);
            }
        }

        List<Schematic.BlockEntity> blockEntities = readBlockEntities(blocksRoot);
        return assemble(width, height, length, palette, blocks, blockEntities);
    }

    static Schematic assemble(
            int width, int height, int length, List<BlockState> palette, int[] blocks,
            List<Schematic.BlockEntity> blockEntities) {
        Map<Item, Long> materials = new LinkedHashMap<>();
        for (int paletteIndex : blocks) {
            BlockState state = paletteIndex >= 0 && paletteIndex < palette.size()
                    ? palette.get(paletteIndex) : Blocks.AIR.defaultBlockState();
            if (state.isAir() || state.is(Blocks.STRUCTURE_VOID)) continue;
            Item item = state.getBlock().asItem();
            if (!new ItemStack(item).isEmpty()) materials.merge(item, 1L, Long::sum);
        }
        return new Schematic(width, height, length, palette, blocks, materials, blockEntities);
    }

    static int checkedTotal(int width, int height, int length) {
        long total = (long) width * height * length;
        if (width <= 0 || height <= 0 || length <= 0 || total > MAX_BLOCKS) {
            throw new IllegalArgumentException(
                    "无效或过大的蓝图尺寸：" + width + "×" + height + "×" + length);
        }
        return (int) total;
    }

    private static List<Schematic.BlockEntity> readBlockEntities(CompoundTag root) {
        String key = root.contains("BlockEntities", Tag.TAG_LIST) ? "BlockEntities" : "TileEntities";
        ListTag list = root.getList(key, Tag.TAG_COMPOUND);
        List<Schematic.BlockEntity> result = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag nbt = list.getCompound(i).copy();
            int[] pos = nbt.getIntArray("Pos");
            BlockPos blockPos = pos.length == 3
                    ? new BlockPos(pos[0], pos[1], pos[2])
                    : new BlockPos(nbt.getInt("x"), nbt.getInt("y"), nbt.getInt("z"));
            result.add(new Schematic.BlockEntity(blockPos, nbt));
        }
        return List.copyOf(result);
    }

    public static BlockState parseBlockState(String name, HolderLookup.Provider registries) {
        try {
            String idText = name.contains("[") ? name.substring(0, name.indexOf('[')) : name;
            ResourceLocation id = ResourceLocation.tryParse(idText);
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return unmappedState();
            HolderLookup<net.minecraft.world.level.block.Block> blocks =
                    registries.lookupOrThrow(Registries.BLOCK);
            return BlockStateParser.parseForBlock(blocks, name, false).blockState();
        } catch (CommandSyntaxException | RuntimeException ignored) {
            return unmappedState();
        }
    }

    static BlockState readPaletteState(CompoundTag tag, HolderLookup.Provider registries) {
        ResourceLocation id = ResourceLocation.tryParse(tag.getString("Name"));
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return unmappedState();
        try {
            return NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), tag);
        } catch (RuntimeException ignored) {
            return unmappedState();
        }
    }

    private static BlockState unmappedState() {
        return ModContent.PROJECTION_AIR.get().defaultBlockState();
    }

    private static boolean isVanillaStructure(CompoundTag root) {
        return root.contains("palette", Tag.TAG_LIST) && root.contains("blocks", Tag.TAG_LIST);
    }
}
