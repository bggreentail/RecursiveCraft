package dev.recursivecraft.data;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable evidence for uncertain external calls, retained even if the offending block is removed. */
public final class ContainerPlannerRecoveryData extends SavedData {
    private final Map<UUID,CompoundTag> records=new LinkedHashMap<>();
    private CompoundTag unreadable=new CompoundTag();
    public static ContainerPlannerRecoveryData get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(ContainerPlannerRecoveryData::new,ContainerPlannerRecoveryData::load),"recursivecraft_container_planner_recovery");}
    public void keep(UUID id,CompoundTag evidence){records.put(id,evidence.copy());setDirty();}
    private static ContainerPlannerRecoveryData load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new ContainerPlannerRecoveryData();
        data.unreadable=tag.getCompound("unreadable").copy();
        if(tag.contains("records")&&(!(tag.get("records") instanceof ListTag list)||!list.isEmpty()&&list.getElementType()!=Tag.TAG_COMPOUND)){
            data.unreadable=tag.copy();return data;
        }
        for(var raw:tag.getList("records",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;UUID key=entry.hasUUID("identity")?entry.getUUID("identity"):UUID.randomUUID();if(data.records.containsKey(key))key=UUID.randomUUID();data.records.put(key,entry.copy());}
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){var list=new ListTag();records.values().forEach(e->list.add(e.copy()));tag.put("records",list);if(!unreadable.isEmpty())tag.put("unreadable",unreadable.copy());return tag;}
}
