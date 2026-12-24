package dev.recursivecraft.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/** Persistent per-player history of completed projection builds. */
public final class ProjectionHistorySavedData extends SavedData {
    private static final String NAME = "recursivecraft_projection_history";
    private static final int MAX_PER_PLAYER = 24;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final Map<UUID, Entry> redoEntries = new LinkedHashMap<>();

    public static ProjectionHistorySavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ProjectionHistorySavedData::new,
                        ProjectionHistorySavedData::load), NAME);
    }

    public static ProjectionHistorySavedData load(
            CompoundTag tag, HolderLookup.Provider registries) {
        ProjectionHistorySavedData data = new ProjectionHistorySavedData();
        ListTag list = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            try {
                Entry entry = Entry.load(list.getCompound(index), registries);
                if (!entry.changes().isEmpty()) data.entries.put(entry.id(), entry);
            } catch (RuntimeException ignored) {
            }
        }
        ListTag redo=tag.getList("redo",Tag.TAG_COMPOUND);
        for(int i=0;i<redo.size();i++)try {
            Entry entry=Entry.load(redo.getCompound(i),registries);
            if(!entry.changes().isEmpty())data.redoEntries.put(entry.owner(),entry);
        } catch(RuntimeException ignored) { }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        entries.values().forEach(entry -> list.add(entry.save()));
        tag.put("entries", list);
        ListTag redo=new ListTag();redoEntries.values().forEach(entry->redo.add(entry.save()));tag.put("redo",redo);
        return tag;
    }

    public void add(Entry entry) {
        entries.put(entry.id(), entry);
        List<Entry> owned = entries(entry.owner());
        for (int index = MAX_PER_PLAYER; index < owned.size(); index++) {
            entries.remove(owned.get(index).id());
        }
        setDirty();
    }

    public List<Entry> entries(UUID owner) {
        return entries.values().stream().filter(entry -> entry.owner().equals(owner))
                .sorted(Comparator.comparingLong(Entry::createdAt).reversed()).toList();
    }

    public Entry find(UUID owner, UUID id) {
        Entry entry = entries.get(id);
        return entry != null && entry.owner().equals(owner) ? entry : null;
    }

    public Entry latest(UUID owner) {
        List<Entry> owned = entries(owner);
        return owned.isEmpty() ? null : owned.getFirst();
    }

    public Entry redo(UUID owner) { return redoEntries.get(owner); }
    public void setRedo(Entry entry) { redoEntries.put(entry.owner(),entry);setDirty(); }
    public void clearRedo(UUID owner) { if(redoEntries.remove(owner)!=null)setDirty(); }

    /** Keep only unfinished undo cells; append successful retries to the same redo branch. */
    public void completeUndo(Entry source, List<Change> restored, List<Change> remaining) {
        if(remaining.isEmpty())remove(source.owner(),source.id());
        else add(new Entry(source.id(),source.owner(),source.name(),source.dimension(),source.anchor(),source.createdAt(),remaining));
        if(restored.isEmpty())return;
        Map<BlockPos,Change> merged=new LinkedHashMap<>();
        Entry previous=redo(source.owner());
        if(previous!=null && previous.id().equals(source.id()))
            previous.changes().forEach(change->merged.put(change.position(),change));
        restored.forEach(change->merged.put(change.position(),new Change(change.position(),change.before(),
                change.beforeBlockEntity(),change.after(),change.afterBlockEntity())));
        setRedo(new Entry(source.id(),source.owner(),source.name(),source.dimension(),source.anchor(),
                System.currentTimeMillis(),List.copyOf(merged.values())));
    }

    public void remove(UUID owner, UUID id) {
        Entry entry = find(owner, id);
        if (entry != null) {
            entries.remove(id);
            setDirty();
        }
    }

    public record Entry(
            UUID id, UUID owner, String name, ResourceKey<Level> dimension,
            BlockPos anchor, long createdAt, List<Change> changes) {
        public Entry {
            name = name == null || name.isBlank() ? "蓝图" : name;
            anchor = anchor.immutable();
            changes = List.copyOf(changes);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putUUID("id", id);
            tag.putUUID("owner", owner);
            tag.putString("name", name);
            tag.putString("dimension", dimension.location().toString());
            tag.putLong("anchor", anchor.asLong());
            tag.putLong("created", createdAt);
            ListTag encoded = new ListTag();
            for (Change change : changes) encoded.add(change.save());
            tag.put("changes", encoded);
            return tag;
        }

        public static Entry load(CompoundTag tag, HolderLookup.Provider registries) {
            ResourceLocation dimensionId = ResourceLocation.parse(tag.getString("dimension"));
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION, dimensionId);
            List<Change> changes = new ArrayList<>();
            ListTag encoded = tag.getList("changes", Tag.TAG_COMPOUND);
            for (int index = 0; index < encoded.size(); index++) {
                changes.add(Change.load(encoded.getCompound(index), registries));
            }
            return new Entry(tag.getUUID("id"), tag.getUUID("owner"), tag.getString("name"),
                    dimension, BlockPos.of(tag.getLong("anchor")), tag.getLong("created"), changes);
        }
    }

    public record Change(
            BlockPos position, BlockState before, CompoundTag beforeBlockEntity,
            BlockState after, CompoundTag afterBlockEntity, boolean evacuated) {
        public Change(BlockPos position,BlockState before,CompoundTag beforeBlockEntity,BlockState after,CompoundTag afterBlockEntity) {
            this(position,before,beforeBlockEntity,after,afterBlockEntity,false);
        }
        public Change(BlockPos position,BlockState before,CompoundTag beforeBlockEntity,BlockState after) {
            this(position,before,beforeBlockEntity,after,null);
        }
        public Change {
            position = position.immutable();
            beforeBlockEntity = beforeBlockEntity == null ? null : beforeBlockEntity.copy();
            afterBlockEntity = afterBlockEntity == null ? null : afterBlockEntity.copy();
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putLong("position", position.asLong());
            tag.put("before", NbtUtils.writeBlockState(before));
            tag.put("after", NbtUtils.writeBlockState(after));
            if (beforeBlockEntity != null) tag.put("block_entity", beforeBlockEntity.copy());
            if (afterBlockEntity != null) tag.put("after_block_entity",afterBlockEntity.copy());
            tag.putBoolean("evacuated",evacuated);
            return tag;
        }

        public static Change load(CompoundTag tag, HolderLookup.Provider registries) {
            BlockState before = NbtUtils.readBlockState(
                    registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("before"));
            BlockState after = NbtUtils.readBlockState(
                    registries.lookupOrThrow(Registries.BLOCK), tag.getCompound("after"));
            CompoundTag blockEntity = tag.contains("block_entity", Tag.TAG_COMPOUND)
                    ? tag.getCompound("block_entity") : null;
            CompoundTag afterEntity=tag.contains("after_block_entity",Tag.TAG_COMPOUND)?tag.getCompound("after_block_entity"):null;
            return new Change(BlockPos.of(tag.getLong("position")), before, blockEntity, after,afterEntity,tag.getBoolean("evacuated"));
        }
    }
}
