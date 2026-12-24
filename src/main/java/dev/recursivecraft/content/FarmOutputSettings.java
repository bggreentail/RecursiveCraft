package dev.recursivecraft.content;

import java.util.function.BooleanSupplier;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Persisted output policy; disabling export must not pause cultivation. */
final class FarmOutputSettings {
    private boolean automatic = true;
    private int reserveCursor;

    boolean automatic() { return automatic; }
    void toggle() { automatic = !automatic; }
    void load(CompoundTag tag) {
        automatic = !tag.contains("auto_export") || tag.getBoolean("auto_export");
    }
    void save(CompoundTag tag) { tag.putBoolean("auto_export", automatic); }

    /** False means enabled export is blocked; disabled export leaves cultivation free to proceed. */
    boolean flush(BooleanSupplier exporter) { return !automatic || exporter.getAsBoolean(); }

    /** Bounded round-robin scan: ordinary cached produce cannot starve later seed reserves. */
    void retain(List<ItemStack> buffer, SeedRetentionInventory retention, Container templates, int budget) {
        for (int visited = 0, limit = Math.min(buffer.size(), Math.max(0, budget)); visited < limit; visited++) {
            if (reserveCursor >= buffer.size()) reserveCursor = 0;
            retention.retain(buffer.get(reserveCursor++), templates);
        }
        buffer.removeIf(ItemStack::isEmpty);
    }
}
