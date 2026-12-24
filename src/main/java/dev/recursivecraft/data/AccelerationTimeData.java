package dev.recursivecraft.data;

import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Milliseconds of additional machine work, persisted separately from the terminal item. */
public final class AccelerationTimeData extends SavedData {
    private final Map<UUID,Long> balances=new HashMap<>();
    public static AccelerationTimeData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(AccelerationTimeData::new,AccelerationTimeData::load),"recursivecraft_acceleration_time");
    }
    public long balance(UUID player){return balances.getOrDefault(player,0L);}
    public void credit(UUID player,long milliseconds){if(milliseconds<=0)return;long old=balance(player);balances.put(player,old+Math.min(Long.MAX_VALUE-old,milliseconds));setDirty();}
    public boolean spend(UUID player,long milliseconds){if(milliseconds<0 || balance(player)<milliseconds)return false;balances.put(player,balance(player)-milliseconds);setDirty();return true;}
    public static AccelerationTimeData load(CompoundTag tag,HolderLookup.Provider registries) {
        var result=new AccelerationTimeData();for(String key:tag.getAllKeys())try{result.balances.put(UUID.fromString(key),Math.max(0,tag.getLong(key)));}catch(IllegalArgumentException ignored){}
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){balances.forEach((id,time)->tag.putLong(id.toString(),time));return tag;}
}
