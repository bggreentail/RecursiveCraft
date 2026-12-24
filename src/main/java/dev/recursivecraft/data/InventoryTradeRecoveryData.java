package dev.recursivecraft.data;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable output/rollback buffer for inventory trades, independent of a placed machine. */
public final class InventoryTradeRecoveryData extends SavedData {
    private record Pending(GlobalPos anchor, ItemStack stack) { }
    private final List<Pending> pending = new ArrayList<>();
    private int cursor;

    public static InventoryTradeRecoveryData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(
                InventoryTradeRecoveryData::new, InventoryTradeRecoveryData::load), "recursivecraft_inventory_trade_recovery");
    }

    public void add(GlobalPos anchor, ItemStack stack) {
        if (stack.isEmpty()) return;
        pending.add(new Pending(anchor, stack.copy()));
        setDirty();
    }

    public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre event) {
        MinecraftServer server = event.getServer();
        var data = get(server);
        int limit = Math.min(128, data.pending.size());
        for (int visited = 0; visited < limit && !data.pending.isEmpty(); visited++) {
            data.cursor %= data.pending.size();
            int index = data.cursor++;
            Pending entry = data.pending.get(index);
            var level = server.getLevel(entry.anchor().dimension());
            if (level == null || !level.hasChunkAt(entry.anchor().pos())) continue;
            IGrid grid = AeNetworkLink.resolve(server, entry.anchor()).map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
            if (grid == null) continue;
            AEItemKey key = AEItemKey.of(entry.stack());
            if (key == null) continue;
            long accepted = AeStorageAccess.insertUnpowered(grid, key, entry.stack().getCount(), false, IActionSource.empty());
            if (accepted > 0) {
                entry.stack().shrink((int) accepted);
                if (entry.stack().isEmpty()) {
                    data.pending.remove(index);
                    data.cursor = index;
                }
                data.setDirty();
            }
        }
    }

    private static InventoryTradeRecoveryData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new InventoryTradeRecoveryData();
        for (var value : tag.getList("pending", 10)) {
            CompoundTag entry = (CompoundTag) value;
            ResourceLocation dimension = ResourceLocation.tryParse(entry.getString("dimension"));
            ItemStack stack = ItemStack.parseOptional(registries, entry.getCompound("stack"));
            if (dimension != null && !stack.isEmpty()) data.pending.add(new Pending(GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(entry.getLong("position"))), stack));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Pending value : pending) {
            CompoundTag entry = new CompoundTag();
            entry.putString("dimension", value.anchor().dimension().location().toString());
            entry.putLong("position", value.anchor().pos().asLong());
            entry.put("stack", value.stack().save(registries));
            list.add(entry);
        }
        tag.put("pending", list);
        return tag;
    }
}
