package dev.recursivecraft.content;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Stable per-stack identity for JEI material checklists. */
public final class MaterialChecklistMarker {
    public static final String PROJECTION = "projection";
    public static final String PLANNING = "planning";
    private static final String ROOT = "recursivecraft_material_checklist";
    private static final String KIND = "kind";
    private static final String KEY = "key";
    private static final String SUBJECT = "subject";
    private static final String COUNT = "count";
    private static final String GOALS = "goals";
    private static final String RESOURCE = "resource";
    private static final String AMOUNT = "amount";

    private MaterialChecklistMarker() {
    }

    public static void write(ItemStack stack, String kind, String key, String subject, long count) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            CompoundTag marker = new CompoundTag();
            marker.putString(KIND, kind);
            marker.putString(KEY, key);
            marker.putString(SUBJECT, subject);
            marker.putLong(COUNT, Math.max(0, count));
            tag.put(ROOT, marker);
        });
    }

    public static Optional<Marker> read(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) return Optional.empty();
        CompoundTag root = customData.copyTag();
        if (!root.contains(ROOT, Tag.TAG_COMPOUND)) return Optional.empty();
        CompoundTag marker = root.getCompound(ROOT);
        String kind = marker.getString(KIND);
        String key = marker.getString(KEY);
        String subject = marker.getString(SUBJECT);
        if (kind.isBlank() || key.isBlank() || subject.isBlank()) return Optional.empty();
        return Optional.of(new Marker(kind, key, subject, marker.getLong(COUNT)));
    }

    /** Persists fixed material targets inside JEI's serialized bookmark stack. */
    public static void writeGoals(ItemStack stack, Map<String, Long> goals) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (!tag.contains(ROOT, Tag.TAG_COMPOUND)) return;
            CompoundTag marker = tag.getCompound(ROOT);
            ListTag values = new ListTag();
            goals.entrySet().stream()
                    .filter(entry -> entry.getKey() != null && !entry.getKey().isBlank()
                            && entry.getValue() != null && entry.getValue() > 0)
                    .limit(4_096)
                    .forEach(entry -> {
                        CompoundTag value = new CompoundTag();
                        value.putString(RESOURCE, entry.getKey());
                        value.putLong(AMOUNT, entry.getValue());
                        values.add(value);
                    });
            marker.put(GOALS, values);
            tag.put(ROOT, marker);
        });
    }

    public static Map<String, Long> readGoals(ItemStack stack) {
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) return Map.of();
        CompoundTag root = customData.copyTag();
        if (!root.contains(ROOT, Tag.TAG_COMPOUND)) return Map.of();
        ListTag values = root.getCompound(ROOT).getList(GOALS, Tag.TAG_COMPOUND);
        Map<String, Long> goals = new LinkedHashMap<>();
        for (int index = 0; index < values.size() && index < 4_096; index++) {
            CompoundTag value = values.getCompound(index);
            String resource = value.getString(RESOURCE);
            long amount = value.getLong(AMOUNT);
            if (!resource.isBlank() && amount > 0) goals.merge(resource, amount, Math::max);
        }
        return Map.copyOf(goals);
    }

    public record Marker(String kind, String key, String subject, long count) {
    }
}
