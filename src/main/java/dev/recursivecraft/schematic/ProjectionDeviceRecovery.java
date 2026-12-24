package dev.recursivecraft.schematic;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

/** Pack AE hosts and cell containers outside the grid they may be dismantling. */
public final class ProjectionDeviceRecovery {
    private ProjectionDeviceRecovery() {}

    public static boolean needsPacking(ServerLevel level, BlockPos pos) {
        return ProjectionNetworkProtection.mustKeep(level,pos);
    }

    /** Capture before removing the block entity; caller delivers after removal. */
    public static List<ItemStack> capture(ServerLevel level, BlockPos pos, ServerPlayer player) {
        var state=level.getBlockState(pos);
        ItemStack packed=new ItemStack(state.getBlock().asItem());
        var entity=level.getBlockEntity(pos);
        if (!packed.isEmpty()) {
            if(entity!=null) entity.saveToItem(packed,level.registryAccess());
            return List.of(packed);
        }
        // Cable buses have no block item: their native drops contain the individual parts.
        var drops=silkDrops(level,pos,player);
        if(drops.isEmpty()) throw new IllegalStateException("该设备没有可回收物品，已保留原方块");
        return drops;
    }

    /** Use the real loot table with Silk Touch, including double slabs and multi-block drop conditions. */
    public static List<ItemStack> silkDrops(ServerLevel level,BlockPos pos,ServerPlayer player) {
        ItemStack tool=new ItemStack(net.minecraft.world.item.Items.NETHERITE_PICKAXE);
        tool.enchant(level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH),1);
        return Block.getDrops(level.getBlockState(pos),level,pos,level.getBlockEntity(pos),player,tool);
    }

    public static void deliver(ServerLevel level,BlockPos pos,ServerPlayer player,List<ItemStack> stacks) {
        for(var stack:stacks) {
            if(player==null)throw new IllegalStateException("回收设备需要记录归属玩家");
            dev.recursivecraft.runtime.MachineRefunds.projectionReturn(player,stack.copy());
        }
    }
}
