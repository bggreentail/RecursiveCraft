package dev.recursivecraft.content;

import appeng.api.config.*;
import appeng.api.networking.*;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.*;
import appeng.api.storage.*;
import appeng.api.upgrades.*;
import appeng.api.util.IConfigManager;
import appeng.menu.*;
import appeng.menu.locator.MenuLocators;
import appeng.util.ConfigManager;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.storage.LinkedContainerStorage;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.items.IItemHandler;

/** Isolated container-backed AE grid. No cable or item capability is exposed to other networks. */
public final class ContainerPlannerBlockEntity extends BlockEntity implements ITerminalHost, IActionHost, IAEPowerStorage, IStorageProvider, appeng.api.inventories.ISegmentedInventory, appeng.util.inv.InternalInventoryHost {
    private static final String MARKER="recursivecraft_container_planner";
    private final IManagedGridNode node=GridHelper.createManagedNode(this,(be,n)->be.setChanged())
            .setInWorldNode(false).setExposedOnSides(Set.of()).setIdlePowerUsage(0).setTagName("plannerNode");
    private final ConfigManager config=new ConfigManager(this::setChanged);
    private final appeng.util.inv.AppEngInternalInventory craftingGrid=new appeng.util.inv.AppEngInternalInventory(this,9);
    private final List<Endpoint> endpoints=new ArrayList<>();
    private final Map<BlockPos,BlockCapabilityCache<IItemHandler,Direction>> caches=new HashMap<>();
    private UUID owner, identity=UUID.randomUUID();
    private boolean unloaded;
    private String fault="";
    private CompoundTag rawInvalid=new CompoundTag(), intent=new CompoundTag();
    private final LinkedContainerStorage storage=new LinkedContainerStorage(this::ports,()->fault.isEmpty()&&!unloaded,
            ()->level==null?0:level.getGameTime(),this::inventoryChanged,new LinkedContainerStorage.Journal(){
        @Override public void before(LinkedContainerStorage.Port port,int slot,AEItemKey key,int amount,boolean insert,long confirmed){
            intent=new CompoundTag();intent.putString("endpoint",port.id());intent.putInt("slot",slot);
            intent.put("key",key.toTagGeneric(level.registryAccess()));intent.putInt("requested",amount);
            intent.putBoolean("insert",insert);intent.putLong("confirmedBefore",confirmed);setChanged();
        }
        @Override public void uncertain(RuntimeException failure){freeze(failure);}
        @Override public void done(){intent=new CompoundTag();setChanged();}
    });
    private record Endpoint(BlockPos pos,Direction face,String block) {}
    public ContainerPlannerBlockEntity(BlockPos pos,BlockState state){
        super(ContainerPlannerContent.ENTITY.get(),pos,state);
        config.registerSetting(Settings.SORT_BY,SortOrder.NAME);config.registerSetting(Settings.VIEW_MODE,ViewItems.ALL);
        config.registerSetting(Settings.SORT_DIRECTION,SortDir.ASCENDING);
        node.addService(IStorageProvider.class,this).addService(IAEPowerStorage.class,this).setVisualRepresentation(state.getBlock());
    }
    public UUID identity(){return identity;}
    public List<MossBusEndpoint> connectionVisuals(){return endpoints.stream().map(e->new MossBusEndpoint(e.pos,e.face,net.minecraft.resources.ResourceLocation.parse(e.block))).toList();}
    private void syncConnections(){setChanged();if(level!=null&&!level.isClientSide)level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),3);}
    @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket(){return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);}
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
        var tag=new CompoundTag();tag.putUUID("identity",identity);if(owner!=null)tag.putUUID("owner",owner);
        var list=new ListTag();for(var e:endpoints){var value=new CompoundTag();value.putLong("pos",e.pos.asLong());value.putInt("face",e.face.ordinal());value.putString("block",e.block);list.add(value);}tag.put("endpoints",list);return tag;
    }
    public boolean healthy(){return fault.isEmpty()&&!unloaded;}
    public boolean canUse(Player player){return healthy();}
    public void setOwner(Player player){owner=player.getUUID();node.setOwningPlayer(player);syncConnections();}
    public GlobalPos anchor(){return GlobalPos.of(level.dimension(),worldPosition);}
    public boolean inventoryReady(){return storage.ready();}
    private void freeze(RuntimeException failure){
        if(!fault.isEmpty())return;
        fault="容器访问异常，已冻结；请保留存档并核对库存";setChanged();inventoryChanged();
        retainRecoveryEvidence();
        dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Container planner frozen at {} with intent {}",worldPosition,intent,failure);
    }
    private void inventoryChanged(){var grid=node.getGrid();if(grid!=null){grid.getStorageService().invalidateCache();AeInventorySnapshotCache.invalidate(grid);}}
    private void retainRecoveryEvidence(){
        if(!(level instanceof ServerLevel server)||fault.isEmpty()&&intent.isEmpty())return;
        var evidence=saveWithoutMetadata(level.registryAccess());evidence.putString("dimension",level.dimension().location().toString());evidence.putLong("position",worldPosition.asLong());
        dev.recursivecraft.data.ContainerPlannerRecoveryData.get(server.getServer()).keep(identity,evidence);
    }
    public void tick(){
        if(!healthy())return;
        if(level.getGameTime()%20==Math.floorMod(worldPosition.asLong(),20)){
            int removed=removeDestroyedConnections();boolean normalized=normalizeConnections();
            if(removed>0||normalized)connectionsChanged();
            if(removed>0&&level instanceof ServerLevel server){
                for(var player:server.getServer().getPlayerList().getPlayers())
                    if(player.getUUID().equals(owner)||matches(MossBusLinkAccess.held(player)))
                        notice(player,"容器已被破坏或替换，已自动解绑 "+removed+" 个连接");
            }
        }
        if(storage.needsScan())dev.recursivecraft.runtime.ContainerPlannerRuntime.enqueue(this);
    }
    public void scanInventory(){if(healthy()&&!isRemoved())storage.scan(256);}
    private List<LinkedContainerStorage.Port> ports(){
        if(!(level instanceof ServerLevel server)||!healthy())return List.of();
        var result=new ArrayList<LinkedContainerStorage.Port>();var occupied=new HashSet<BlockPos>();
        for(var endpoint:endpoints){
            if(!server.hasChunkAt(endpoint.pos)||!BuiltInRegistries.BLOCK.getKey(server.getBlockState(endpoint.pos).getBlock()).toString().equals(endpoint.block))continue;
            var group=PlannerContainerGroup.resolve(server,endpoint.pos);if(!group.complete()||occupied.contains(group.anchor()))continue;
            // Virtual AE inventories would recurse into another network (or this planner).
            if(server.getCapability(appeng.api.AECapabilities.IN_WORLD_GRID_NODE_HOST,endpoint.pos,null)!=null
                    ||server.getBlockEntity(endpoint.pos) instanceof ContainerPlannerBlockEntity)continue;
            var cache=caches.computeIfAbsent(endpoint.pos,p->BlockCapabilityCache.create(Capabilities.ItemHandler.BLOCK,server,p,endpoint.face,
                    ()->!isRemoved()&&!unloaded,()->{storage.invalidate();inventoryChanged();}));
            var handler=cache.getCapability();
            if(handler!=null){occupied.add(group.anchor());result.add(new LinkedContainerStorage.Port(endpoint.pos.toShortString()+"/"+endpoint.face,handler));}
        }
        return result;
    }
    private boolean normalizeConnections(){
        var seen=new HashSet<BlockPos>();
        return endpoints.removeIf(e->{
            if(!level.hasChunkAt(e.pos)||!BuiltInRegistries.BLOCK.getKey(level.getBlockState(e.pos).getBlock()).toString().equals(e.block))return false;
            var group=PlannerContainerGroup.resolve(level,e.pos);return group.complete()&&!seen.add(group.anchor());
        });
    }
    private int removeDestroyedConnections(){
        int before=endpoints.size();
        endpoints.removeIf(e->PlannerContainerGroup.destroyed(level.hasChunkAt(e.pos),
                ()->BuiltInRegistries.BLOCK.getKey(level.getBlockState(e.pos).getBlock()).toString().equals(e.block)));
        return before-endpoints.size();
    }
    private void connectionsChanged(){caches.clear();storage.invalidate();syncConnections();}
    public void connect(ServerPlayer player,BlockPos pos,Direction face,boolean remove){
        if(!canUse(player)){notice(player,fault.isEmpty()?"无权操作此规划器":fault);return;}
        boolean normalized=normalizeConnections();String error=linkContainer(player,pos,face,remove);
        if(normalized||error.isEmpty())connectionsChanged();
        notice(player,error.isEmpty()?(remove?"已断开整个容器":"已连接容器（"+endpoints.size()+" / 64）"):error);
    }
    public void connectSimilar(ServerPlayer player,BlockPos pos,Direction face,boolean remove){
        if(!canUse(player)||player.level()!=level)return;
        boolean normalized=normalizeConnections();int changed=0;String error="没有可连接的同类容器";
        for(var target:PlannerContainerGroup.chain(level,pos,player.blockPosition())){
            String result=linkContainer(player,target,face,remove);if(result.isEmpty())changed++;else error=result;
        }
        if(normalized||changed>0)connectionsChanged();
        notice(player,changed>0?(remove?"已断开 ":"已连接 ")+changed+" 个同类容器（按整体计数）":error);
    }
    /** Empty error means an actual connection mutation. Batch calls sync only once. */
    private String linkContainer(ServerPlayer player,BlockPos pos,Direction face,boolean remove){
        if(player.level()!=level||!level.hasChunkAt(pos))return "只能连接同维度已加载的容器";
        if(!player.mayInteract(level,pos)||!player.serverLevel().mayInteract(player,pos)
                ||!player.mayUseItemAt(pos,face,MossBusLinkAccess.held(player)))return "无权连接此容器";
        var group=PlannerContainerGroup.resolve(level,pos);
        // A direct unlink still works while the far end of a multiblock is unloaded.
        var existing=endpoints.stream().filter(e->e.pos.equals(pos)||level.hasChunkAt(e.pos)
                &&BuiltInRegistries.BLOCK.getKey(level.getBlockState(e.pos).getBlock()).toString().equals(e.block)
                &&PlannerContainerGroup.resolve(level,e.pos).anchor().equals(group.anchor())).toList();
        if(remove){if(existing.isEmpty())return "此容器尚未连接";endpoints.removeAll(existing);return "";}
        if(!group.complete())return "容器结构未完整加载，请稍后重试";
        if(!existing.isEmpty())return "此整体库存已经连接；Shift + 右键任意组成方块可断开";
        if(endpoints.size()>=64)return "每台规划器最多连接 64 个容器";
        if(level.getBlockEntity(pos) instanceof ContainerPlannerBlockEntity
                ||level.getCapability(appeng.api.AECapabilities.IN_WORLD_GRID_NODE_HOST,pos,null)!=null)return "不能连接 AE 网络入口或规划器自身";
        var handler=level.getCapability(Capabilities.ItemHandler.BLOCK,pos,face);
        if(handler==null)return "此面没有开放物品容器接口";
        for(var e:endpoints)if(level.hasChunkAt(e.pos)&&level.getCapability(Capabilities.ItemHandler.BLOCK,e.pos,e.face)==handler)
            return "此共享库存已经连接";
        endpoints.add(new Endpoint(pos.immutable(),face,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString()));
        return "";
    }
    public void bind(ServerPlayer player,ItemStack linker){
        if(!player.mayInteract(level,worldPosition)||!player.serverLevel().mayInteract(player,worldPosition))return;
        if(owner==null)setOwner(player);
        if(!canUse(player)){notice(player,fault.isEmpty()?"无权绑定此规划器":fault);return;}
        AeNetworkLink.write(linker,anchor());
        var tag=linker.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        tag.putUUID(MARKER,identity);linker.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
        notice(player,"已绑定容器规划器；右键容器连接，N 键打开");
    }
    public static boolean linked(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().hasUUID(MARKER);}
    public boolean matches(ItemStack stack){return linked(stack)&&identity.equals(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getUUID(MARKER));}
    public static void clearMarker(CompoundTag tag){tag.remove(MARKER);}
    public static ContainerPlannerBlockEntity find(net.minecraft.server.MinecraftServer server,GlobalPos anchor){
        if(anchor==null||!server.isSameThread())return null;
        var level=server.getLevel(anchor.dimension());
        return level!=null&&level.hasChunkAt(anchor.pos())&&level.getBlockEntity(anchor.pos()) instanceof ContainerPlannerBlockEntity planner?planner:null;
    }
    public static ContainerPlannerBlockEntity bound(ServerPlayer player,ItemStack stack){
        if(!linked(stack))return null;
        var planner=find(player.server,AeNetworkLink.read(stack).orElse(null));
        return planner!=null&&planner.matches(stack)?planner:null;
    }
    public ItemStack shadowLinker(){
        var stack=ModContent.NETWORK_LINKER.get().getDefaultInstance();AeNetworkLink.write(stack,anchor());
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();tag.putUUID(MARKER,identity);stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));return stack;
    }
    public void open(Player player){
        if(!(player instanceof ServerPlayer serverPlayer))return;
        if(!canUse(player)){notice(player,fault.isEmpty()?"无权打开此规划器":fault);return;}
        storage.touch();
        // Opening the same item host preserves every installed terminal upgrade.
        var offhand=player.getOffhandItem();
        if(offhand.is(ModContent.NETWORK_LINKER.get())&&bound(serverPlayer,offhand)==this){
            ModContent.NETWORK_LINKER.get().openFromInventory(player,MenuLocators.forHand(player,net.minecraft.world.InteractionHand.OFF_HAND));return;
        }
        for(int slot=0;slot<player.getInventory().items.size();slot++){
            var stack=player.getInventory().items.get(slot);
            if(stack.is(ModContent.NETWORK_LINKER.get())&&bound(serverPlayer,stack)==this){
                ModContent.NETWORK_LINKER.get().openFromInventory(player,MenuLocators.forInventorySlot(slot));return;
            }
        }
        var curios=player.getCapability(appeng.integration.modules.curios.CuriosIntegration.ITEM_HANDLER);
        if(curios!=null)for(int slot=0;slot<curios.getSlots();slot++){
            var stack=curios.getStackInSlot(slot);
            if(stack.is(ModContent.NETWORK_LINKER.get())&&bound(serverPlayer,stack)==this){
                ModContent.NETWORK_LINKER.get().openFromInventory(player,MenuLocators.forCurioSlot(slot));return;
            }
        }
        MenuOpener.open(appeng.menu.me.items.CraftingTermMenu.TYPE,player,MenuLocators.forBlockEntity(this));
    }
    @Override public appeng.api.inventories.InternalInventory getSubInventory(net.minecraft.resources.ResourceLocation id){
        return appeng.parts.reporting.CraftingTerminalPart.INV_CRAFTING.equals(id)?craftingGrid:appeng.api.inventories.InternalInventory.empty();
    }
    @Override public void saveChangedInventory(appeng.util.inv.AppEngInternalInventory inventory){setChanged();}
    @Override public boolean isClientSide(){return level!=null&&level.isClientSide;}
    public void dropCraftingGrid(){
        if(level!=null&&!level.isClientSide){net.minecraft.world.Containers.dropContents(level,worldPosition,craftingGrid.toContainer());craftingGrid.clear();}
    }
    public static void notice(Player player,String text){player.displayClientMessage(Component.literal(text),true);}
    @Override public MEStorage getInventory(){storage.touch();return storage;}
    @Override public ILinkStatus getLinkStatus(){return healthy()?ILinkStatus.ofManagedNode(node):ILinkStatus.ofDisconnected(Component.literal(fault));}
    @Override public IConfigManager getConfigManager(){return config;}
    @Override public IUpgradeInventory getUpgrades(){return UpgradeInventories.empty();}
    @Override public IGridNode getActionableNode(){return node.getNode();}
    @Override public void mountInventories(IStorageMounts mounts){mounts.mount(storage);}
    @Override public ItemStack getMainMenuIcon(){return ContainerPlannerContent.ITEM.get().getDefaultInstance();}
    @Override public void returnToMainMenu(Player player,ISubMenu menu){open(player);}
    @Override public double extractAEPower(double amount,Actionable action,PowerMultiplier multiplier){return healthy()?amount:0;}
    @Override public double injectAEPower(double amount,Actionable action){return amount;}
    @Override public double getAEMaxPower(){return 1000000;}
    @Override public double getAECurrentPower(){return healthy()?1000000:0;}
    @Override public boolean isAEPublicPowerStorage(){return true;}
    @Override public AccessRestriction getPowerFlow(){return AccessRestriction.READ;}
    @Override public void clearRemoved(){super.clearRemoved();unloaded=false;GridHelper.onFirstTick(this,be->{
        if(be.level==null||be.level.isClientSide||be.unloaded)return;
        if(be.owner!=null&&be.level instanceof ServerLevel server)be.node.setOwningPlayerId(appeng.api.features.IPlayerRegistry.getMapping(server.getServer()).getPlayerId(be.owner));
        be.node.create(be.level,be.worldPosition);
    });}
    @Override public void onChunkUnloaded(){unloaded=true;caches.clear();node.destroy();super.onChunkUnloaded();}
    @Override public void setRemoved(){retainRecoveryEvidence();unloaded=true;caches.clear();node.destroy();super.setRemoved();}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.saveAdditional(tag,registries);tag.putUUID("identity",identity);if(owner!=null)tag.putUUID("owner",owner);
        craftingGrid.writeToNBT(tag,"craftingGrid",registries);
        var state=new CompoundTag();node.saveToNBT(state);tag.put("node",state);config.writeToNBT(tag,registries);
        tag.putString("fault",fault);tag.put("intent",intent.copy());
        if(!rawInvalid.isEmpty()){tag.put("invalidEndpoints",rawInvalid.copy());return;}
        var list=new ListTag();for(var endpoint:endpoints){var e=new CompoundTag();e.putLong("pos",endpoint.pos.asLong());e.putInt("face",endpoint.face.ordinal());e.putString("block",endpoint.block);list.add(e);}tag.put("endpoints",list);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.loadAdditional(tag,registries);endpoints.clear();caches.clear();
        craftingGrid.readFromNBT(tag,"craftingGrid",registries);
        fault=tag.getString("fault");intent=tag.getCompound("intent").copy();
        if(!intent.isEmpty()&&fault.isEmpty())fault="上次容器存取未完成确认，已冻结";
        rawInvalid=tag.getCompound("invalidEndpoints").copy();
        try{
            if(tag.contains("identity")&&!tag.hasUUID("identity")||tag.contains("owner")&&!tag.hasUUID("owner")
                    ||tag.contains("intent")&&!tag.contains("intent",Tag.TAG_COMPOUND)
                    ||tag.contains("invalidEndpoints")&&!tag.contains("invalidEndpoints",Tag.TAG_COMPOUND))throw new IllegalArgumentException("Invalid planner identity or journal");
            identity=tag.hasUUID("identity")?tag.getUUID("identity"):UUID.randomUUID();owner=tag.hasUUID("owner")?tag.getUUID("owner"):null;
            node.loadFromNBT(tag.getCompound("node"));config.readFromNBT(tag,registries);
            if(!rawInvalid.isEmpty()||tag.contains("endpoints")&&!tag.contains("endpoints",Tag.TAG_LIST))throw new IllegalArgumentException("Invalid endpoints");
            var raw=tag.getList("endpoints",Tag.TAG_COMPOUND);
            if(raw.size()>64||tag.get("endpoints") instanceof ListTag actual&&actual.size()!=raw.size())throw new IllegalArgumentException("Invalid endpoint list");
            for(var value:raw){var e=(CompoundTag)value;int face=e.getInt("face");
                if(!e.contains("pos",Tag.TAG_LONG)||!e.contains("face",Tag.TAG_INT)||face<0||face>=6||net.minecraft.resources.ResourceLocation.tryParse(e.getString("block"))==null)throw new IllegalArgumentException("Invalid endpoint");
                endpoints.add(new Endpoint(BlockPos.of(e.getLong("pos")),Direction.values()[face],e.getString("block")));
            }
        }catch(RuntimeException invalid){if(rawInvalid.isEmpty())rawInvalid=tag.copy();fault="容器连接存档损坏，原始数据已保留";endpoints.clear();}
        storage.invalidate();
    }
}
