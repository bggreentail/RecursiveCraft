package dev.recursivecraft.data;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Persistent identity and sampled loot information captured by the ME entity scanner. */
public record ScannedEntity(
        String key, ResourceLocation entityType, String displayName,
        String variant, ResourceLocation lootTable, ItemStack icon,
        List<LootEntry> loot) {

    public ScannedEntity {
        icon = icon.copyWithCount(1);
        loot = List.copyOf(loot);
    }

    public CompoundTag save(net.minecraft.core.HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("key", key);
        tag.putString("type", entityType.toString());
        tag.putString("name", displayName);
        tag.putString("variant", variant);
        tag.putString("loot_table", lootTable.toString());
        if (!icon.isEmpty()) tag.put("icon", icon.save(registries));
        ListTag drops = new ListTag();
        for (LootEntry value : loot) {
            CompoundTag encoded = new CompoundTag();
            encoded.put("stack", value.stack().save(registries));
            encoded.putInt("probability", value.probabilityPpm());
            drops.add(encoded);
        }
        tag.put("loot", drops);
        return tag;
    }

    public static ScannedEntity load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        ResourceLocation type = ResourceLocation.tryParse(tag.getString("type"));
        ResourceLocation lootTable = ResourceLocation.tryParse(tag.getString("loot_table"));
        if (type == null || lootTable == null) throw new IllegalArgumentException("Invalid entity scan");
        ItemStack icon = ItemStack.parseOptional(registries, tag.getCompound("icon"));
        java.util.ArrayList<LootEntry> drops = new java.util.ArrayList<>();
        ListTag list = tag.getList("loot", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag encoded = list.getCompound(index);
            ItemStack stack = ItemStack.parseOptional(registries, encoded.getCompound("stack"));
            if (!stack.isEmpty()) drops.add(new LootEntry(stack, encoded.getInt("probability")));
        }
        return new ScannedEntity(tag.getString("key"), type, tag.getString("name"),
                tag.getString("variant"), lootTable, icon, drops);
    }

    public record LootEntry(ItemStack stack, int probabilityPpm) {
        public LootEntry { stack = stack.copyWithCount(1); }
    }
}
