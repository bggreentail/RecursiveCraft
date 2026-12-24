package dev.recursivecraft.schematic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Reader for vanilla structure-block {@code .nbt} files. */
final class VanillaStructureReader {
    private VanillaStructureReader() {
    }

    static Schematic read(CompoundTag root, HolderLookup.Provider registries) {
        int[] size = intList(root.getList("size", Tag.TAG_INT));
        if (size.length != 3) throw new IllegalArgumentException("原版结构文件缺少 size");
        int total = SchematicReader.checkedTotal(size[0], size[1], size[2]);

        ListTag paletteTag = root.getList("palette", Tag.TAG_COMPOUND);
        if (paletteTag.isEmpty() && root.contains("palettes", Tag.TAG_LIST)) {
            ListTag palettes = root.getList("palettes", Tag.TAG_LIST);
            if (!palettes.isEmpty() && palettes.get(0) instanceof ListTag first) paletteTag = first;
        }
        if (paletteTag.isEmpty()) throw new IllegalArgumentException("原版结构文件缺少 palette");
        List<BlockState> palette = new ArrayList<>(paletteTag.size());
        for (int i = 0; i < paletteTag.size(); i++) {
            palette.add(SchematicReader.readPaletteState(paletteTag.getCompound(i), registries));
        }

        int air = palette.indexOf(Blocks.AIR.defaultBlockState());
        if (air < 0) {
            air = palette.size();
            palette.add(Blocks.AIR.defaultBlockState());
        }
        int[] blocks = new int[total];
        Arrays.fill(blocks, air);
        List<Schematic.BlockEntity> blockEntities = new ArrayList<>();
        ListTag blockList = root.getList("blocks", Tag.TAG_COMPOUND);
        for (int i = 0; i < blockList.size(); i++) {
            CompoundTag entry = blockList.getCompound(i);
            int[] pos = intList(entry.getList("pos", Tag.TAG_INT));
            if (pos.length != 3 || pos[0] < 0 || pos[1] < 0 || pos[2] < 0
                    || pos[0] >= size[0] || pos[1] >= size[1] || pos[2] >= size[2]) continue;
            int state = entry.getInt("state");
            if (state < 0 || state >= palette.size()) continue;
            int index = (pos[1] * size[2] + pos[2]) * size[0] + pos[0];
            blocks[index] = state;
            if (entry.contains("nbt", Tag.TAG_COMPOUND)) {
                blockEntities.add(new Schematic.BlockEntity(
                        new BlockPos(pos[0], pos[1], pos[2]), entry.getCompound("nbt")));
            }
        }
        return SchematicReader.assemble(size[0], size[1], size[2], palette, blocks, blockEntities);
    }

    private static int[] intList(ListTag list) {
        int[] values = new int[list.size()];
        for (int i = 0; i < list.size(); i++) values[i] = list.getInt(i);
        return values;
    }
}
