package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Durable processing requests. Completion is a native operation receipt, never an AE item token. */
@EventBusSubscriber(modid="recursivecraft")
public final class NativeOperationJobs extends SavedData {
    final Map<GlobalPos,CompoundTag> entries=new LinkedHashMap<>();
    private int cursor;
    static final ThreadLocal<Boolean> FEED=ThreadLocal.withInitial(()->false);
    public static NativeOperationJobs get(MinecraftServer s){return s.overworld().getDataStorage().computeIfAbsent(new Factory<>(NativeOperationJobs::new,NativeOperationJobs::load),"recursivecraft_native_operations");}
    static NativeOperationJobs load(CompoundTag tag,HolderLookup.Provider registries){var store=new NativeOperationJobs();for(var t:tag.getList("entries",Tag.TAG_COMPOUND)){var r=(CompoundTag)t;var d=ResourceLocation.tryParse(r.getString("dimension"));if(d!=null&&r.hasUUID("owner"))store.entries.put(GlobalPos.of(ResourceKey.create(Registries.DIMENSION,d),BlockPos.of(r.getLong("position"))),r.copy());}return store;}
    public CompoundTag save(CompoundTag tag,HolderLookup.Provider p){var list=new ListTag();entries.forEach((pos,row)->{var r=row.copy();r.putString("dimension",pos.dimension().location().toString());r.putLong("position",pos.pos().asLong());list.add(r);});tag.put("entries",list);return tag;}
    public CompoundTag entry(ServerLevel l,BlockPos p){return entries.get(GlobalPos.of(l.dimension(),p));}
    static boolean reserved(ServerLevel l,BlockPos p){var r=get(l.getServer()).entry(l,p);return r!=null&&!r.getBoolean("completed");}
    public static boolean start(ServerPlayer player,IGrid grid,MachineBinding binding,String operation,ResourceLocation recipe,ItemStack sample,int count){
        if(dev.recursivecraft.data.CraftlineSavedData.get(player.server).recoveryBlocked(player.server,binding.networkAnchor()))return false;
        if(count<1||count>1024||!AeNetworkLink.canAccess(player,grid))return false;
        var l=player.server.getLevel(binding.dimension());if(l==null||!l.isLoaded(binding.position())||!l.mayInteract(player,binding.position())||!BuiltInRegistries.BLOCK.getKey(l.getBlockState(binding.position()).getBlock()).equals(binding.blockId()))return false;
        if(dev.recursivecraft.data.CraftlineSavedData.get(player.server).ordersToTick().stream().flatMap(o->o.machineWaits().stream()).anyMatch(w->w.dimension().equals(binding.dimension())&&w.position().equals(binding.position())))return false;
        var store=get(player.server);var existing=store.entry(l,binding.position());if(existing!=null&&!existing.getBoolean("completed"))return false;
        boolean valid=switch(operation){case "repair","disenchant","uncurse","reanimate","spirit_loot","capture"->ModList.get().isLoaded("evilcraft")&&EvilCraftNativeOperations.valid(l,binding.position(),operation,sample,recipe);case "altar"->ModList.get().isLoaded("touhou_little_maid")&&TouhouAltarAccess.valid(l,binding.position(),recipe);case "summon"->ModList.get().isLoaded("naturesaura")&&NaturesAuraSummoning.valid(l,binding.position(),recipe);case "ritual"->ModList.get().isLoaded("forbidden_arcanus")&&ForbiddenArcanusNativeOperation.valid(l,binding.position(),recipe,sample);default->false;};
        if(!valid)return false;
        if(operation.equals("altar")) {
            if(!TouhouAltarAccess.primary(l,binding.position()).equals(binding.position())||NativeMachineOutputs.get(player.server).entry(l,binding.position())!=null)return false;
            var altarRecipe=(com.github.tartaricacid.touhoulittlemaid.crafting.AltarRecipe)l.getRecipeManager().byKey(recipe).orElseThrow().value();
            if(!TouhouAltarAccess.gate(player,l,binding.position(),altarRecipe).isEmpty()||TouhouAltarAccess.power(player)<altarRecipe.getPower()*count)return false;
            sample=TouhouAltarAccess.sample(l,recipe,sample);if(sample==null)return false;
        }
        var row=new CompoundTag();row.putUUID("owner",player.getUUID());row.putString("block",binding.blockId().toString());row.putString("network_dimension",binding.networkAnchor().dimension().location().toString());row.putLong("network_position",binding.networkAnchor().pos().asLong());row.putString("operation",operation);row.putString("recipe",recipe.toString());row.putInt("requested",count);row.put("sample",sample.isEmpty()?new CompoundTag():sample.copyWithCount(1).save(l.registryAccess()));row.put("items",new ListTag());row.putString("state","waiting_inputs");store.entries.put(GlobalPos.of(l.dimension(),binding.position()),row);
        // A unique held tool is a usable sample too: retain the real stack in durable escrow.
        if(!operation.equals("capture")&&!operation.equals("summon")&&!sample.isEmpty()&&AeStorageAccess.extract(grid,AeStorageAccess.key(CraftResource.exactItem(sample),l.registryAccess()),1,true,player)==0&&ItemStack.isSameItemSameComponents(player.getMainHandItem(),sample)){
            var held=player.getInventory().removeItem(player.getInventory().selected,1);product(l,row,held);row.putBoolean("held_input_escrow",true);
        }
        store.setDirty();return true;
    }
    static MachineBinding binding(ServerPlayer p,ServerLevel l,BlockPos pos,CompoundTag row){return new MachineBinding(UUID.nameUUIDFromBytes((p.getUUID()+":"+pos).getBytes(java.nio.charset.StandardCharsets.UTF_8)),p.getUUID(),anchor(row),l.dimension(),pos,ResourceLocation.parse(row.getString("block")),Set.of(),Set.of(),List.of(),0);}
    static GlobalPos anchor(CompoundTag row){return GlobalPos.of(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(row.getString("network_dimension"))),BlockPos.of(row.getLong("network_position")));}
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();var store=get(server);var active=store.entries.entrySet().stream().filter(e->!e.getValue().getBoolean("completed")).toList();if(active.isEmpty())return;
        int start=Math.floorMod(store.cursor,active.size()),count=Math.min(32,active.size());
        for(int i=0;i<count;i++){var e=active.get((start+i)%active.size());var row=e.getValue();var player=server.getPlayerList().getPlayer(row.getUUID("owner"));var level=server.getLevel(e.getKey().dimension());if(player==null||level==null||!level.isLoaded(e.getKey().pos()))continue;var network=AeNetworkLink.resolve(server,anchor(row)).orElse(null);if(network!=null&&AeNetworkLink.canAccess(player,network.grid()))advance(player,network.grid(),level,e.getKey().pos());}store.cursor=(start+count)%active.size();
    }

    public static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos pos){
        var row=get(player.server).entry(l,pos);if(row==null||row.getBoolean("completed")||!row.getUUID("owner").equals(player.getUUID())||!l.isLoaded(pos)||!AeNetworkLink.canAccess(player,grid))return;
        if(!BuiltInRegistries.BLOCK.getKey(l.getBlockState(pos).getBlock()).toString().equals(row.getString("block"))){row.putString("state","machine_changed");get(player.server).setDirty();return;}
        if(row.contains("last_tick")&&row.getLong("last_tick")==l.getGameTime())return;row.putLong("last_tick",l.getGameTime());
        boolean drained=row.getString("operation").equals("altar")&&row.getBoolean("held_input_escrow")||drain(player,grid,l,row);if(!drained){row.putString("state","network_full");get(player.server).setDirty();return;}
        switch(row.getString("operation")){case "altar"->TouhouAltarAccess.advance(player,grid,l,pos,row);case "summon"->NaturesAuraSummoning.advance(player,grid,l,pos,row);case "ritual"->ForbiddenArcanusNativeOperation.advance(player,grid,l,pos,row);default->EvilCraftNativeOperations.advance(player,grid,l,pos,row);}
        get(player.server).setDirty();
    }
    public static boolean cancel(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos pos){var row=get(player.server).entry(l,pos);if(row==null)return true;if(!row.getUUID("owner").equals(player.getUUID()))return false;row.putBoolean("cancel",true);row.putString("state","cancelling");row.remove("last_tick");advance(player,grid,l,pos);return row.getBoolean("completed");}
    static void product(ServerLevel l,CompoundTag row,ItemStack stack){if(stack.isEmpty())return;var items=row.getList("items",Tag.TAG_COMPOUND);items.add(stack.copy().save(l.registryAccess()));row.put("items",items);get(l.getServer()).setDirty();}
    static boolean drain(ServerPlayer p,IGrid grid,ServerLevel l,CompoundTag row){var items=row.getList("items",Tag.TAG_COMPOUND);for(int i=0;i<items.size();){var s=ItemStack.parseOptional(l.registryAccess(),items.getCompound(i));if(s.isEmpty()){items.remove(i);continue;}long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.exactItem(s),l.registryAccess()),s.getCount(),false,p);s.shrink((int)n);if(s.isEmpty())items.remove(i);else{items.set(i,s.save(l.registryAccess()));row.put("items",items);return false;}}row.put("items",items);return true;}
    static ItemStack take(ServerPlayer p,IGrid grid,ServerLevel l,ItemStack stack){if(stack.isEmpty())return ItemStack.EMPTY;var key=AeStorageAccess.key(CraftResource.exactItem(stack),l.registryAccess());if(AeStorageAccess.extract(grid,key,stack.getCount(),true,p)!=stack.getCount())return ItemStack.EMPTY;long n=AeStorageAccess.extract(grid,key,stack.getCount(),false,p);if(n==stack.getCount())return stack.copy();if(n>0){long returned=AeStorageAccess.insert(grid,key,n,false,p);if(returned<n)p.getInventory().placeItemBackInInventory(stack.copyWithCount((int)(n-returned)));}return ItemStack.EMPTY;}
    static void finished(ServerPlayer p,IGrid grid,ServerLevel l,CompoundTag row){if(!drain(p,grid,l,row)){row.putString("state","network_full");return;}row.putBoolean("completed",true);row.putString("state",row.getBoolean("cancel")?"cancelled":"complete");}
    static void frameDone(CompoundTag row){row.putInt("done",row.getInt("done")+1);row.putBoolean("running",false);row.putString("state","waiting_inputs");}
    /** The exact native addFreshEntity call must have succeeded before this receipt is written. */
    public static void spawned(Level level,BlockPos machine,Entity entity){if(!(level instanceof ServerLevel l))return;var row=get(l.getServer()).entry(l,machine);if(row==null||!row.getBoolean("running")||!row.getString("operation").equals("summon"))return;row.putUUID("spawned_entity",entity.getUUID());row.putString("spawned_type",BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());row.putBoolean("native_finished",true);get(l.getServer()).setDirty();}
    private NativeOperationJobs(){}
}
