package dev.recursivecraft.runtime;

import appeng.api.stacks.AEKey;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/** Owned real resources; temporary world entities are never the durable inventory. */
final class WorldInteractionBuffer extends SavedData {
    final Map<GlobalPos,Job> jobs=new HashMap<>();
    final Map<GlobalPos,Long> lightningCooldowns=new HashMap<>();
    static final class Job {
        UUID owner;String recipe="",failure="";int operations,done;boolean triggered,blastOccurred,ritual,atomicLaser;
        /** Entity id of a real primed TNT waiting for its fuse to expire. */
        int effectEntityId = -1;
        /** Number of presentation ticks left after the world effect. */
        int visualTicks;
        /** Consecutive verified immersion ticks; no paid items are left in the world while waiting. */
        int immersionTicks;
        boolean fluid;
        String fluidSignature="";
        /** A storage call whose outcome has not been confirmed must never be blindly retried. */
        CompoundTag pendingTransfer=new CompoundTag();
        /** Durable ownership of native bee operations; actual cages stay in inputs/outputs or the chamber. */
        CompoundTag beeState=new CompoundTag();
        /** Real temporary item entities shown in the world before conversion. */
        final List<Integer> visualEntityIds = new ArrayList<>();
        final Map<BlockPos,net.minecraft.world.level.block.state.BlockState> ritualPlaced=new LinkedHashMap<>();
        CraftResource output,catalyst;long catalystAmount,created,worldCredit;
        GlobalPos site,network;
        final Map<AEKey,Long> inputs=new LinkedHashMap<>(),outputs=new LinkedHashMap<>();
    }
    static WorldInteractionBuffer get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(WorldInteractionBuffer::new,WorldInteractionBuffer::load),"recursivecraft_world_interactions");}
    static WorldInteractionBuffer load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new WorldInteractionBuffer();
        for(var value:tag.getList("cooldowns",Tag.TAG_COMPOUND)){var row=(CompoundTag)value;var pos=position(row);if(pos!=null)data.lightningCooldowns.put(pos,row.getLong("until"));}
        for(var value:tag.getList("jobs",Tag.TAG_COMPOUND)){
            var row=(CompoundTag)value;var pos=position(row.getCompound("machine"));var site=position(row.getCompound("site"));
            if(pos==null||site==null||!row.hasUUID("owner"))continue;
            var job=new Job();job.owner=row.getUUID("owner");job.site=site;job.recipe=row.getString("recipe");job.failure=row.getString("failure");job.operations=row.getInt("operations");job.done=row.getInt("done");job.triggered=row.getBoolean("triggered");job.blastOccurred=row.getBoolean("blast_occurred");job.effectEntityId=row.contains("effect_entity_id",Tag.TAG_INT)?row.getInt("effect_entity_id"):-1;job.visualTicks=row.getInt("visual_ticks");for(var id:row.getList("visual_entities",Tag.TAG_INT))job.visualEntityIds.add(((IntTag)id).getAsInt());job.output=CraftResource.parse(row.getString("output"));job.catalyst=CraftResource.parse(row.getString("catalyst"));job.catalystAmount=row.getLong("catalyst_amount");job.created=row.getLong("created");
            job.immersionTicks=Math.clamp(row.getInt("immersion_ticks"),0,61);
            job.fluid=row.getBoolean("fluid");job.fluidSignature=row.getString("fluid_signature");job.pendingTransfer=row.getCompound("pending_transfer").copy();
            if(!job.pendingTransfer.isEmpty())job.failure="order.recursivecraft.reservation_uncertain";
            job.ritual=row.getBoolean("ritual");job.worldCredit=row.getLong("world_credit");
            job.atomicLaser=row.getBoolean("atomic_laser");
            job.beeState=row.getCompound("bee_state").copy();
            for(var tagEntry:row.getList("ritual_placed",Tag.TAG_COMPOUND)){var entry=(CompoundTag)tagEntry;job.ritualPlaced.put(BlockPos.of(entry.getLong("pos")),NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK),entry.getCompound("state")));}
            read(row.getList("inputs",Tag.TAG_COMPOUND),job.inputs,registries);read(row.getList("outputs",Tag.TAG_COMPOUND),job.outputs,registries);
            job.network=position(row.getCompound("network"));if(job.network==null)job.network=pos;
            if(job.output!=null)data.jobs.put(pos,job);
        }return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var cooldowns=new ListTag();lightningCooldowns.forEach((pos,until)->{var row=position(pos);row.putLong("until",until);cooldowns.add(row);});tag.put("cooldowns",cooldowns);
        var list=new ListTag();jobs.forEach((pos,job)->{var row=new CompoundTag();row.put("machine",position(pos));row.put("site",position(job.site));row.put("network",position(job.network));row.putUUID("owner",job.owner);row.putString("recipe",job.recipe);row.putString("failure",job.failure);row.putInt("operations",job.operations);row.putInt("done",job.done);row.putBoolean("triggered",job.triggered);row.putBoolean("blast_occurred",job.blastOccurred);row.putInt("effect_entity_id",job.effectEntityId);row.putInt("visual_ticks",job.visualTicks);row.putInt("immersion_ticks",job.immersionTicks);row.putBoolean("fluid",job.fluid);row.putString("fluid_signature",job.fluidSignature);row.put("pending_transfer",job.pendingTransfer.copy());row.put("bee_state",job.beeState.copy());var visual=new ListTag();for(int id:job.visualEntityIds)visual.add(IntTag.valueOf(id));row.put("visual_entities",visual);row.putString("output",job.output.wire());if(job.catalyst!=null)row.putString("catalyst",job.catalyst.wire());row.putLong("catalyst_amount",job.catalystAmount);row.putLong("created",job.created);row.putLong("world_credit",job.worldCredit);row.putBoolean("ritual",job.ritual);row.putBoolean("atomic_laser",job.atomicLaser);var placed=new ListTag();job.ritualPlaced.forEach((block,state)->{var entry=new CompoundTag();entry.putLong("pos",block.asLong());entry.put("state",NbtUtils.writeBlockState(state));placed.add(entry);});row.put("ritual_placed",placed);row.put("inputs",write(job.inputs,registries));row.put("outputs",write(job.outputs,registries));list.add(row);});tag.put("jobs",list);return tag;
    }
    private static CompoundTag position(GlobalPos p){var n=new CompoundTag();n.putString("dimension",p.dimension().location().toString());n.putLong("pos",p.pos().asLong());return n;}
    private static GlobalPos position(CompoundTag n){if(n.getString("dimension").isBlank())return null;var id=ResourceLocation.tryParse(n.getString("dimension"));return id==null?null:GlobalPos.of(ResourceKey.create(Registries.DIMENSION,id),BlockPos.of(n.getLong("pos")));}
    private static ListTag write(Map<AEKey,Long> entries,HolderLookup.Provider registries){var list=new ListTag();entries.forEach((key,amount)->{if(amount>0){var row=new CompoundTag();row.put("key",key.toTagGeneric(registries));row.putLong("amount",amount);list.add(row);}});return list;}
    private static void read(ListTag list,Map<AEKey,Long> into,HolderLookup.Provider registries){for(var value:list){var row=(CompoundTag)value;var key=AEKey.fromTagGeneric(registries,row.getCompound("key"));if(key!=null&&row.getLong("amount")>0)into.merge(key,row.getLong("amount"),Long::sum);}}
}
