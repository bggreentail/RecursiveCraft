package dev.recursivecraft.runtime;

import appeng.api.stacks.*;
import dev.recursivecraft.content.*;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.schematic.ProjectionNetworkProtection;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/** Durable per-region tools and outputs; only synchronous mining drops enter the capture scope. */
@EventBusSubscriber(modid="recursivecraft")
public final class MiningJobs extends SavedData {
    public static final class Job {
        public final UUID id,owner;public final SimpleContainer tool=new SimpleContainer(1);
        final ArrayDeque<ItemStack> items=new ArrayDeque<>();final Map<ResourceLocation,Long> fluids=new LinkedHashMap<>();
        long cursor,fluidCursor;String bounds="",status="已暂停";
        Job(UUID id,UUID owner){this.id=id;this.owner=owner;}
        public boolean empty(){return items.isEmpty()&&fluids.isEmpty();}
        public long completed(){return cursor;}
    }
    private record Capture(ServerLevel level,Job job,ServerPlayer owner) { }
    private record Active(ServerLevel level,BlockPos min,BlockPos max,Job job,long expires) { }
    private static final ThreadLocal<Capture> CAPTURE=new ThreadLocal<>();
    private static final List<Active> ACTIVE=new ArrayList<>();
    private final Map<UUID,Integer> nextRegions=new HashMap<>();
    private final Map<UUID,Job> jobs=new LinkedHashMap<>();
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event){ACTIVE.clear();CAPTURE.remove();}
    public static MiningJobs get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(MiningJobs::new,MiningJobs::load),"recursivecraft_mining_regions");}
    public Job job(UUID owner,CompoundTag region){
        if(!region.hasUUID("id"))region.putUUID("id",UUID.randomUUID());
        UUID id=region.getUUID("id");var found=jobs.get(id);
        if(found!=null&&!found.owner.equals(owner)){id=UUID.randomUUID();region.putUUID("id",id);found=null;}
        if(found==null){found=new Job(id,owner);found.tool.addListener(c->setDirty());jobs.put(id,found);setDirty();}
        return found;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void collect(EntityJoinLevelEvent event){
        var capture=CAPTURE.get();if(capture==null||capture.level!=event.getLevel())return;
        if(event.getEntity() instanceof ItemEntity item){if(!item.getItem().isEmpty())capture.job.items.add(item.getItem().copy());event.setCanceled(true);}
        else if(event.getEntity() instanceof ExperienceOrb orb){capture.owner.giveExperiencePoints(orb.getValue());event.setCanceled(true);}
    }
    public static boolean blocksFluid(ServerLevel level,BlockPos pos){
        for(var a:ACTIVE)if(a.level==level&&a.expires>=level.getGameTime()&&pos.getX()>=a.min.getX()&&pos.getX()<=a.max.getX()
                &&pos.getY()>=a.min.getY()&&pos.getY()<=a.max.getY()&&pos.getZ()>=a.min.getZ()&&pos.getZ()<=a.max.getZ()){
            long w=(long)a.max.getX()-a.min.getX()+1,d=(long)a.max.getZ()-a.min.getZ()+1;
            long index=(((long)a.max.getY()-pos.getY())*d+pos.getZ()-a.min.getZ())*w+pos.getX()-a.min.getX();
            if(index<=a.job.cursor)return true;
        }return false;
    }
    public static void tick(MinecraftServer server){
        ACTIVE.removeIf(a->a.expires<server.overworld().getGameTime());
        var saved=get(server);long deadline=System.nanoTime()+6_000_000;
        for(var player:server.getPlayerList().getPlayers()){
            var handle=NetworkLinkerAccess.first(player);if(handle==null)continue;
            var data=NetworkLinkerUpgradeRuntime.get(player,handle.stack());if(!data.has(NetworkLinkerUpgradeData.Upgrade.MINING))continue;
            var network=AeNetworkLink.resolve(server,handle.stack()).filter(n->AeNetworkLink.canAccess(player,n.grid())).orElse(null);
            var regions=data.miningRegions();int remaining=8192;String progressName="";long done=0,total=0;boolean running=false;
            int start=regions.isEmpty()?0:Math.floorMod(saved.nextRegions.getOrDefault(player.getUUID(),0),regions.size());
            for(int offset=0;offset<regions.size();offset++){
                int regionIndex=(start+offset)%regions.size();
                if(remaining<=0||System.nanoTime()>=deadline)break;
                saved.nextRegions.put(player.getUUID(),(regionIndex+1)%regions.size());
                var region=regions.getCompound(regionIndex);var job=saved.job(player.getUUID(),region);
                if(network!=null)saved.flush(job,network.grid(),player);
                if(!region.getBoolean("enabled")||!region.getString("dimension").equals(player.level().dimension().location().toString()))continue;
                var a=BlockPos.of(region.getLong("a"));var b=BlockPos.of(region.getLong("b"));
                var min=new BlockPos(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()));
                var max=new BlockPos(Math.max(a.getX(),b.getX()),Math.max(a.getY(),b.getY()),Math.max(a.getZ(),b.getZ()));
                long w=(long)max.getX()-min.getX()+1,h=(long)max.getY()-min.getY()+1,d=(long)max.getZ()-min.getZ()+1;
                if(w<1||h<1||d<1||player.level().isOutsideBuildHeight(min)||player.level().isOutsideBuildHeight(max))continue;
                String signature=region.getString("dimension")+":"+a.asLong()+":"+b.asLong();
                if(!signature.equals(job.bounds)){job.bounds=signature;job.cursor=0;job.fluidCursor=0;saved.setDirty();}
                long count=Math.multiplyExact(Math.multiplyExact(w,h),d);
                var filter=new HashSet<String>();for(var entry:region.getList("filter",Tag.TAG_STRING))filter.add(entry.getAsString());
                if(network!=null){ACTIVE.removeIf(v->v.level==player.serverLevel()&&v.min.equals(min)&&v.max.equals(max));ACTIVE.add(new Active(player.serverLevel(),min,max,job,player.level().getGameTime()+2));}
                if(network==null)job.status="等待 AE 网络";
                else if(!job.items.isEmpty())job.status="等待 AE 接收物品";
                else if(player.containerMenu instanceof MiningRegionMenu menu&&menu.jobId().equals(job.id))job.status="正在配置";
                else {
                    job.status="挖掘中";
                    int speed=Math.clamp(region.getInt("speed"),1,256);
                    long rowEnd=Math.min(count,(job.cursor/w+speed)*w);
                    boolean rowHasBlock=false;int sinceFlush=0;
                    for(;remaining>0&&job.cursor<rowEnd&&System.nanoTime()<deadline;remaining--){
                        long index=job.cursor;var pos=new BlockPos((int)(min.getX()+index%w),(int)(max.getY()-index/(w*d)),(int)(min.getZ()+index/w%d));
                        if(!player.serverLevel().hasChunkAt(pos)){job.status="等待区块加载";break;}
                        var state=player.serverLevel().getBlockState(pos);
                        boolean air=state.isAir()&&state.getFluidState().isEmpty();
                        rowHasBlock|=!air;
                        // Empty sections can be skipped to the next section/row boundary in one visit.
                        if(air&&player.serverLevel().getChunkAt(pos).getSection(player.serverLevel().getSectionIndex(pos.getY())).hasOnlyAir()) {
                            job.cursor+=Math.min(16-(pos.getX()&15),w-job.cursor%w);
                        } else {
                        try{if(!air&&!saved.mine(player,job,region,filter,pos,state))break;}
                        catch(RuntimeException error){job.status="方块执行异常，已暂停";dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("挖掘选区保留缓存并暂停：{}",pos,error);break;}
                        job.cursor++;
                        }
                        if(job.cursor%w==0){if(!rowHasBlock)rowEnd=Math.min(count,rowEnd+w);rowHasBlock=false;}
                        saved.setDirty();
                        if(++sinceFlush>=64||job.items.size()>=128){sinceFlush=0;saved.flush(job,network.grid(),player);if(!job.items.isEmpty())break;}
                    }
                    if(!job.empty())saved.flush(job,network.grid(),player);
                    // A durable final fluid pass also repairs regions completed by older versions.
                    if(job.cursor==count&&job.items.isEmpty()){
                        job.status="清理残留流体";
                        for(;remaining>0&&job.fluidCursor<count&&System.nanoTime()<deadline;remaining--){
                            long index=job.fluidCursor;
                            var pos=new BlockPos((int)(min.getX()+index%w),(int)(max.getY()-index/(w*d)),(int)(min.getZ()+index/w%d));
                            if(!player.serverLevel().hasChunkAt(pos)){job.status="等待区块加载";break;}
                            var state=player.serverLevel().getBlockState(pos);
                            if(state.getBlock() instanceof LiquidBlock){
                                if(!saved.mine(player,job,region,filter,pos,state))break;
                            }
                            if(state.isAir()&&player.serverLevel().getChunkAt(pos).getSection(player.serverLevel().getSectionIndex(pos.getY())).hasOnlyAir())
                                job.fluidCursor+=Math.min(16-(pos.getX()&15),w-job.fluidCursor%w);
                            else job.fluidCursor++;
                            saved.setDirty();
                            if(++sinceFlush>=64){sinceFlush=0;saved.flush(job,network.grid(),player);if(!job.items.isEmpty())break;}
                        }
                        if(!job.empty())saved.flush(job,network.grid(),player);
                    }
                }
                boolean complete=job.cursor==count&&job.fluidCursor==count&&job.items.isEmpty();
                if(complete)job.status="已完成";
                if(!running&&(!complete||!job.fluids.isEmpty())){
                    progressName=region.getString("name")+" · "+job.status+fluidNotice(job);
                    done=job.cursor;total=count;running=true;
                }
            }
            if(player.tickCount%5==0)dev.recursivecraft.network.MiningProgressPayload.send(player,progressName,done,total,running);
        }
    }
    private static String fluidNotice(Job job){
        if(job.fluids.isEmpty())return "";
        long amount=0;
        for(long value:job.fluids.values())amount+=Math.min(value,Long.MAX_VALUE-amount);
        return " · 存在液体滞留 "+amount+" mB";
    }
    private void flush(Job job,appeng.api.networking.IGrid grid,ServerPlayer player){
        int budget=128;
        while(!job.items.isEmpty()&&budget-->0){var stack=job.items.peek();int sent=(int)AeStorageAccess.insert(grid,stack,stack.getCount(),false,player);if(sent<=0)return;stack.shrink(sent);if(stack.isEmpty())job.items.remove();setDirty();}
        var iterator=job.fluids.entrySet().iterator();while(iterator.hasNext()&&budget-->0){var fluid=iterator.next();long sent=AeStorageAccess.insert(grid,AEFluidKey.of(BuiltInRegistries.FLUID.get(fluid.getKey())),fluid.getValue(),false,player);if(sent<=0)continue;if(sent>=fluid.getValue())iterator.remove();else fluid.setValue(fluid.getValue()-sent);setDirty();}
    }
    private boolean mine(ServerPlayer owner,Job job,CompoundTag region,Set<String> filter,BlockPos pos,net.minecraft.world.level.block.state.BlockState state){
        var level=owner.serverLevel();var fluid=state.getFluidState();
        if(state.isAir()&&fluid.isEmpty())return true;
        if(!owner.mayBuild()||!level.mayInteract(owner,pos)||state.getDestroySpeed(level,pos)<0||ProjectionNetworkProtection.mustKeep(level,pos))return true;
        String block=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        boolean matched=filter.contains(block);
        if(!(state.getBlock() instanceof LiquidBlock)&&(region.getBoolean("whitelist")?!matched:matched))return true;
        if(state.getBlock() instanceof LiquidBlock){
            if(!level.setBlock(pos,Blocks.AIR.defaultBlockState(),3)||!level.getFluidState(pos).isEmpty()){job.status="等待流体清理";return false;}
            if(fluid.isSource())job.fluids.merge(BuiltInRegistries.FLUID.getKey(fluid.getType()),1000L,Long::sum);
            return true;
        }
        var original=job.tool.getItem(0);var used=original.copy();boolean fallback=used.isEmpty()||state.requiresCorrectToolForDrops()&&!used.isCorrectToolForDrops(state);
        if(fallback){used=Items.NETHERITE_PICKAXE.getDefaultInstance();used.set(DataComponents.TOOL,new Tool(List.of(Tool.Rule.minesAndDrops(List.of(state.getBlock()),8F)),1F,1));
            if(!original.isEmpty())used.set(DataComponents.ENCHANTMENTS,original.getOrDefault(DataComponents.ENCHANTMENTS,net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY));}
        var enchantments=used.get(DataComponents.ENCHANTMENTS);
        var fake=FakePlayerFactory.get(level,owner.getGameProfile());
        fake.getInventory().clearContent();if(fake.gameMode.getGameModeForPlayer()!=GameType.SURVIVAL)fake.gameMode.changeGameModeForPlayer(GameType.SURVIVAL);fake.setPos(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);fake.setItemInHand(InteractionHand.MAIN_HAND,used);
        var held=state.hasBlockEntity()?level.getBlockEntity(pos):null;
        // Vanilla containers empty through their normal removal/drop path, captured below.
        // Capability-only inventories are drained before removal so their block item cannot also serialize the contents.
        var contents=new ArrayList<ItemStack>();net.neoforged.neoforge.items.IItemHandler handler=null;
        if(held!=null&&!(held instanceof Container))handler=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,pos,null);
        if(handler!=null){if(handler.getSlots()>512)return true;for(int i=0;i<handler.getSlots();i++){var out=handler.extractItem(i,Integer.MAX_VALUE,false);contents.add(out);if(!out.isEmpty()){job.items.add(out);setDirty();}}}
        boolean broken=false;CAPTURE.set(new Capture(level,job,owner));
        try{broken=fake.gameMode.destroyBlock(pos);}
        catch(RuntimeException error){broken=!level.getBlockState(pos).equals(state);job.status="工具执行异常";dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("挖掘工具执行失败，保留已捕获产物：{}",pos,error);}
        finally{CAPTURE.remove();}
        if(broken){
            if(fallback&&!original.isEmpty())original.mineBlock(level,state,pos,fake);
            else if(!fallback){var remainder=fake.getMainHandItem();if(!remainder.isEmpty()){if(enchantments==null)remainder.remove(DataComponents.ENCHANTMENTS);else remainder.set(DataComponents.ENCHANTMENTS,enchantments);}job.tool.setItem(0,remainder.copy());}
            if(!fluid.isEmpty()){if(fluid.isSource())job.fluids.merge(BuiltInRegistries.FLUID.getKey(fluid.getType()),1000L,Long::sum);if(level.getBlockState(pos).getBlock() instanceof LiquidBlock)level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);}
            for(int i=0;i<fake.getInventory().getContainerSize();i++)if(i!=fake.getInventory().selected){var stack=fake.getInventory().getItem(i);if(!stack.isEmpty())job.items.add(stack.copy());}
        }else if(handler!=null){for(int i=0;i<contents.size();i++){var item=contents.get(i);if(item.isEmpty())continue;var rest=handler.insertItem(i,item,false);job.items.remove(item);if(!rest.isEmpty())job.items.add(rest);}}
        fake.getInventory().clearContent();setDirty();return true;
    }
    private static MiningJobs load(CompoundTag tag,HolderLookup.Provider registries){
        var data=new MiningJobs();for(var value:tag.getList("jobs",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)value;if(!entry.hasUUID("id")||!entry.hasUUID("owner"))continue;
            var job=new Job(entry.getUUID("id"),entry.getUUID("owner"));job.cursor=Math.max(0,entry.getLong("cursor"));job.fluidCursor=Math.max(0,entry.getLong("fluid_cursor"));job.bounds=entry.getString("bounds");
            job.tool.setItem(0,ItemStack.parseOptional(registries,entry.getCompound("tool")));job.tool.addListener(c->data.setDirty());
            for(var stack:entry.getList("items",Tag.TAG_COMPOUND)){var item=ItemStack.parseOptional(registries,(CompoundTag)stack);if(!item.isEmpty())job.items.add(item);}
            for(var f:entry.getList("fluids",Tag.TAG_COMPOUND)){var fluid=(CompoundTag)f;var id=ResourceLocation.tryParse(fluid.getString("id"));if(id!=null&&fluid.getLong("amount")>0)job.fluids.put(id,fluid.getLong("amount"));}
            data.jobs.put(job.id,job);
        }return data;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        var entries=new ListTag();for(var job:jobs.values()){
            var entry=new CompoundTag();entry.putUUID("id",job.id);entry.putUUID("owner",job.owner);entry.putLong("cursor",job.cursor);entry.putLong("fluid_cursor",job.fluidCursor);entry.putString("bounds",job.bounds);
            if(!job.tool.getItem(0).isEmpty())entry.put("tool",job.tool.getItem(0).save(registries));
            var stacks=new ListTag();for(var stack:job.items)if(!stack.isEmpty())stacks.add(stack.save(registries));entry.put("items",stacks);
            var fluids=new ListTag();job.fluids.forEach((id,amount)->{var f=new CompoundTag();f.putString("id",id.toString());f.putLong("amount",amount);fluids.add(f);});entry.put("fluids",fluids);entries.add(entry);
        }tag.put("jobs",entries);return tag;
    }
}
