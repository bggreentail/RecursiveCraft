package dev.recursivecraft.schematic;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;

/** A decoded Sponge-style schematic with a block palette and a flattened block index. */
public record Schematic(
        int width,
        int height,
        int length,
        List<BlockState> palette,
        int[] blocks,
        Map<Item, Long> materials,
        List<BlockEntity> blockEntities) {

    public Schematic {
        if (width <= 0 || height <= 0 || length <= 0) {
            throw new IllegalArgumentException("蓝图尺寸必须为正数");
        }
        long expected = (long) width * height * length;
        if (expected > Integer.MAX_VALUE || blocks.length != (int) expected) {
            throw new IllegalArgumentException("蓝图方块数据与尺寸不匹配");
        }
        palette = List.copyOf(palette);
        if (palette.isEmpty()) throw new IllegalArgumentException("蓝图调色板为空");
        blocks = blocks.clone();
        materials = Map.copyOf(materials);
        blockEntities = List.copyOf(blockEntities);
    }

    public int index(int x, int y, int z) {
        return (y * length + z) * width + x;
    }

    public int blockAt(int x, int y, int z) {
        return blocks[index(x, y, z)];
    }

    @Override
    public int[] blocks() {
        return blocks.clone();
    }

    public record BlockEntity(BlockPos pos, CompoundTag nbt) {
        public BlockEntity {
            pos = pos.immutable();
            nbt = nbt.copy();
        }
    }
}
