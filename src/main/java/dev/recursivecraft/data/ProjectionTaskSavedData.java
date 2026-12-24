package dev.recursivecraft.data;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Live task checkpoints serialize with the world's normal save, without copying the volume every tick. */
public final class ProjectionTaskSavedData extends SavedData {
    private final Map<UUID, CompoundTag> recovered = new LinkedHashMap<>();
    private final Map<UUID, Supplier<CompoundTag>> active = new LinkedHashMap<>();

    public static ProjectionTaskSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(ProjectionTaskSavedData::new, ProjectionTaskSavedData::load),
                "recursivecraft_projection_tasks");
    }

    public static ProjectionTaskSavedData load(CompoundTag root, HolderLookup.Provider registries) {
        var data = new ProjectionTaskSavedData();
        var tasks = root.getList("tasks", Tag.TAG_COMPOUND);
        for (int i = 0; i < tasks.size(); i++) {
            var task = tasks.getCompound(i);
            data.recovered.put(task.getUUID("id"), task.copy());
        }
        return data;
    }

    public Map<UUID, CompoundTag> recovered() { return Map.copyOf(recovered); }
    public void track(UUID id, Supplier<CompoundTag> snapshot) {
        recovered.remove(id);
        active.put(id, snapshot);
        setDirty();
    }
    public void remove(UUID id) { recovered.remove(id); active.remove(id); setDirty(); }
    public void checkpoint() { if (!active.isEmpty()) setDirty(); }

    @Override public CompoundTag save(CompoundTag root, HolderLookup.Provider registries) {
        ListTag tasks = new ListTag();
        recovered.values().forEach(task -> tasks.add(task.copy()));
        active.forEach((id, snapshot) -> {
            CompoundTag task = snapshot.get(); task.putUUID("id", id); tasks.add(task);
        });
        root.put("tasks", tasks);
        return root;
    }
}
