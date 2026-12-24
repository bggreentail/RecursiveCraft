package dev.recursivecraft.schematic;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Portable vanilla representation for Lootr chests in saved projections. */
final class ProjectionLootrCapture {
    private ProjectionLootrCapture() { }

    static String portableBlockId(String id) {
        return switch (id) {
            case "lootr:lootr_chest" -> "minecraft:chest";
            case "lootr:lootr_trapped_chest" -> "minecraft:trapped_chest";
            default -> id;
        };
    }

    static String portableBlockEntityId(String originalId, String savedBlockId) {
        return originalId.startsWith("lootr:lootr_")
                && (savedBlockId.equals("minecraft:chest") || savedBlockId.equals("minecraft:trapped_chest"))
                && (originalId.equals("lootr:lootr_chest") || originalId.equals("lootr:lootr_trapped_chest"))
                ? "minecraft:chest" : originalId;
    }

    static BlockState block(BlockState source) {
        var id = BuiltInRegistries.BLOCK.getKey(source.getBlock());
        if (!id.getNamespace().equals("lootr")) return source;
        BlockState target = switch (portableBlockId(id.toString())) {
            case "minecraft:chest" -> Blocks.CHEST.defaultBlockState();
            case "minecraft:trapped_chest" -> Blocks.TRAPPED_CHEST.defaultBlockState();
            default -> source;
        };
        if (target == source) return source;
        if (source.hasProperty(ChestBlock.FACING))
            target = target.setValue(ChestBlock.FACING, source.getValue(ChestBlock.FACING));
        if (source.hasProperty(ChestBlock.TYPE))
            target = target.setValue(ChestBlock.TYPE, source.getValue(ChestBlock.TYPE));
        if (source.hasProperty(ChestBlock.WATERLOGGED))
            target = target.setValue(ChestBlock.WATERLOGGED, source.getValue(ChestBlock.WATERLOGGED));
        return target;
    }

    static CompoundTag blockEntity(CompoundTag original, BlockState savedBlock) {
        CompoundTag result = original.copy();
        var savedId = BuiltInRegistries.BLOCK.getKey(savedBlock.getBlock()).toString();
        result.putString("id", portableBlockEntityId(result.getString("id"), savedId));
        return result;
    }
}
