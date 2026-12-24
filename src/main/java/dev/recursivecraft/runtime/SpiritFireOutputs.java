package dev.recursivecraft.runtime;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** Persist instant spirit-fire outputs until the owning order can return them to ME. */
final class SpiritFireOutputs extends SavedData {
    private final Map<GlobalPos, Entry> entries = new HashMap<>();
    static SpiritFireOutputs get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(SpiritFireOutputs::new, SpiritFireOutputs::load), "recursivecraft_spirit_fire");
    }
    static SpiritFireOutputs load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new SpiritFireOutputs();
        var list = tag.getList("outputs", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var row = list.getCompound(i);
            var dimension = ResourceLocation.tryParse(row.getString("dimension"));
            var stack = ItemStack.parseOptional(registries, row.getCompound("stack"));
            if (dimension == null || stack.isEmpty() || !row.hasUUID("owner")) continue;
            data.entries.put(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(row.getLong("pos"))), new Entry(row.getUUID("owner"), stack));
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        entries.forEach((pos, entry) -> {
            var row = new CompoundTag();
            row.putString("dimension", pos.dimension().location().toString());
            row.putLong("pos", pos.pos().asLong());
            row.putUUID("owner", entry.owner());
            row.put("stack", entry.stack().save(registries));
            list.add(row);
        });
        tag.put("outputs", list);
        return tag;
    }
    Entry entry(GlobalPos pos) { return entries.get(pos); }
    void put(GlobalPos pos, UUID owner, ItemStack stack) {
        if (entries.containsKey(pos)) throw new IllegalStateException("Spirit fire output not collected");
        entries.put(pos, new Entry(owner, stack.copy()));
        setDirty();
    }
    void remove(GlobalPos pos, int amount) {
        var entry = entries.get(pos);
        if (entry == null || amount <= 0) return;
        entry.stack().shrink(amount);
        if (entry.stack().isEmpty()) entries.remove(pos);
        setDirty();
    }
    record Entry(UUID owner, ItemStack stack) {}
}
