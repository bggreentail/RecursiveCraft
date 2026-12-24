package dev.recursivecraft.runtime;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

/** Persistent evidence for one dispatched ritual, independent of displayed recipe items. */
final class RitualReceipt {
    final CompoundTag data;
    RitualReceipt(CompoundTag data) { this.data = data; }
    static RitualReceipt start(UUID owner, String recipe, boolean entity, int spawnGoal, long amount) {
        var tag = new CompoundTag();
        tag.putUUID("owner", owner);
        tag.putString("recipe", recipe);
        tag.putBoolean("entity", entity);
        tag.putInt("spawnGoal", Math.max(1, spawnGoal));
        tag.putLong("amount", amount);
        tag.put("spawned", new ListTag());
        tag.put("items", new ListTag());
        return new RitualReceipt(tag);
    }
    boolean ownedBy(UUID owner) { return data.hasUUID("owner") && data.getUUID("owner").equals(owner); }
    boolean entity() { return data.getBoolean("entity"); }
    boolean finished() { return data.getBoolean("finished"); }
    void finish() { data.putBoolean("finished", true); }
    void spawned(UUID id) {
        var list = data.getList("spawned", Tag.TAG_STRING);
        var value = StringTag.valueOf(id.toString());
        if (!list.contains(value)) list.add(value);
        data.put("spawned", list);
    }
    boolean spawnedEnough() {
        return finished() && data.getList("spawned", Tag.TAG_STRING).size() >= data.getInt("spawnGoal");
    }
    ListTag items() { return data.getList("items", Tag.TAG_COMPOUND); }
}
