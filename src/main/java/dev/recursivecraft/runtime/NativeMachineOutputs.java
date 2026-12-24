package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable ownership for native drops. Only the native tick's spawn call supplies products. */
public final class NativeMachineOutputs extends SavedData {
    final Map<GlobalPos,CompoundTag> entries=new HashMap<>();
    static NativeMachineOutputs get(MinecraftServer s){return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(NativeMachineOutputs::new,NativeMachineOutputs::load),"recursivecraft_native_machine_outputs");}
    static NativeMachineOutputs load(CompoundTag tag,HolderLookup.Provider registries){var out=new NativeMachineOutputs();for(var e:tag.getList("entries",Tag.TAG_COMPOUND)){var row=(CompoundTag)e;var dim=ResourceLocation.tryParse(row.getString("dimension"));if(dim!=null&&row.hasUUID("owner"))out.entries.put(GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dim),BlockPos.of(row.getLong("position"))),row.copy());}return out;}
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider p){var list=new ListTag();entries.forEach((pos,row)->{var r=row.copy();r.putString("dimension",pos.dimension().location().toString());r.putLong("position",pos.pos().asLong());list.add(r);});tag.put("entries",list);return tag;}
    CompoundTag entry(ServerLevel l,BlockPos p){return entries.get(GlobalPos.of(l.dimension(),p));}
    void begin(ServerPlayer player,ServerLevel level,BlockPos root,BlockPos center,List<BlockPos> parts,CraftResource output,boolean tree){var row=new CompoundTag();row.putUUID("owner",player.getUUID());row.putLong("center",center.asLong());row.putLongArray("parts",parts.stream().mapToLong(BlockPos::asLong).toArray());row.putBoolean("tree",tree);row.put("output",output.itemStack(level.registryAccess()).save(level.registryAccess()));row.put("items",new ListTag());entries.put(GlobalPos.of(level.dimension(),root),row);setDirty();}
    void remove(ServerLevel l,BlockPos p){entries.remove(GlobalPos.of(l.dimension(),p));setDirty();}
    /** Called only at the exact original Level.addFreshEntity invocation in a native machine tick. */
    public static boolean capture(Level level,BlockPos machine,Entity entity){
        if(!(level instanceof ServerLevel l)||!(entity instanceof ItemEntity item)||item.getItem().isEmpty())return false;
        var store=get(l.getServer());for(var e:store.entries.entrySet())if(e.getKey().dimension().equals(l.dimension())&&(e.getKey().pos().equals(machine)||Arrays.stream(e.getValue().getLongArray("parts")).anyMatch(p->p==machine.asLong()))){var row=e.getValue();var output=CraftResource.item(ItemStack.parseOptional(l.registryAccess(),row.getCompound("output")));if(row.getBoolean("tree")&&!output.equals(CraftResource.item(item.getItem())))return false;var list=row.getList("items",Tag.TAG_COMPOUND);list.add(item.getItem().copy().save(l.registryAccess()));row.put("items",list);if(output.equals(CraftResource.item(item.getItem())))row.putBoolean("finished",true);store.setDirty();return true;}return false;
    }
    MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p,CraftResource target,long expected,long limit){
        var row=entry(l,p);if(row==null)return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");if(!row.getUUID("owner").equals(player.getUUID()))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_materials_blocked");
        var list=row.getList("items",Tag.TAG_COMPOUND);long count=0;boolean blocked=false;
        for(int i=0;i<list.size();){var stack=ItemStack.parseOptional(l.registryAccess(),list.getCompound(i));boolean primary=target.equals(CraftResource.item(stack));long offered=primary?Math.min(stack.getCount(),Math.max(0,limit-count)):stack.getCount();long amount=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.item(stack),l.registryAccess()),offered,false,player);if(target.equals(CraftResource.item(stack)))count+=amount;stack.shrink((int)amount);if(stack.isEmpty())list.remove(i);else{list.set(i,stack.save(l.registryAccess()));blocked|=offered>amount;i++;}}
        row.put("items",list);setDirty();if(row.getBoolean("finished")&&list.isEmpty()){remove(l,p);return MachineExecutor.CollectResult.collected(count,count>=expected);}if(count>0)return MachineExecutor.CollectResult.collected(count,false);return blocked?MachineExecutor.CollectResult.failed("order.recursivecraft.network_full"):MachineExecutor.CollectResult.waiting();
    }
}
