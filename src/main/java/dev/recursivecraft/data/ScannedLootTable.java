package dev.recursivecraft.data;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Persistent structure-container loot table captured by the handheld scanner. */
public record ScannedLootTable(
        String key, ResourceLocation sourceBlock, String displayName,
        ResourceLocation lootTable, ItemStack icon, List<ScannedEntity.LootEntry> loot) {

    public ScannedLootTable {
        icon = icon.copyWithCount(1);
        loot = List.copyOf(loot);
    }

    public CompoundTag save(net.minecraft.core.HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("key", key);
        tag.putString("source_block", sourceBlock.toString());
        tag.putString("name", displayName);
        tag.putString("loot_table", lootTable.toString());
        if (!icon.isEmpty()) tag.put("icon", icon.save(registries));
        ListTag drops = new ListTag();
        for (ScannedEntity.LootEntry value : loot) {
            CompoundTag encoded = new CompoundTag();
            encoded.put("stack", value.stack().save(registries));
            encoded.putInt("probability", value.probabilityPpm());
            drops.add(encoded);
        }
        tag.put("loot", drops);
        return tag;
    }

    public static ScannedLootTable load(
            CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ResourceLocation source = ResourceLocation.tryParse(tag.getString("source_block"));
        ResourceLocation table = ResourceLocation.tryParse(tag.getString("loot_table"));
        if (source == null || table == null) throw new IllegalArgumentException("Invalid loot scan");
        ItemStack icon = ItemStack.parseOptional(registries, tag.getCompound("icon"));
        java.util.ArrayList<ScannedEntity.LootEntry> drops = new java.util.ArrayList<>();
        ListTag list = tag.getList("loot", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag encoded = list.getCompound(index);
            ItemStack stack = ItemStack.parseOptional(registries, encoded.getCompound("stack"));
            if (!stack.isEmpty()) {
                drops.add(new ScannedEntity.LootEntry(stack, encoded.getInt("probability")));
            }
        }
        return new ScannedLootTable(tag.getString("key"), source, tag.getString("name"),
                table, icon, drops);
    }
}
