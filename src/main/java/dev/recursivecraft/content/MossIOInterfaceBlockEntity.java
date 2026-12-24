package dev.recursivecraft.content;

import appeng.api.AECapabilities;
import appeng.api.config.*;
import appeng.api.networking.*;
import appeng.api.networking.crafting.*;
import appeng.api.networking.ticking.*;
import appeng.api.stacks.*;
import appeng.api.storage.ISubMenuHost;
import appeng.api.upgrades.*;
import appeng.api.util.*;
import appeng.helpers.MultiCraftingTracker;
import appeng.me.helpers.IGridConnectedBlockEntity;
import appeng.menu.*;
import appeng.menu.locator.MenuLocators;
import appeng.parts.automation.StackWorldBehaviors;
import appeng.util.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.runtime.NetworkLinkerAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** One channel, real upgrade inventory, six adjacent faces plus explicit remote faces. */
public final class MossIOInterfaceBlockEntity extends BlockEntity implements IGridConnectedBlockEntity,
        MossIOHost, ICraftingRequester, IGridTickable, ISubMenuHost {
    private final IManagedGridNode node=GridHelper.createManagedNode(this,(be,n)->be.setChanged())
            .setInWorldNode(true).setFlags(GridFlags.REQUIRE_CHANNEL).setIdlePowerUsage(1).setTagName("ioNode");
    private final ConfigManager settings=new ConfigManager(this::changed);
    private final ConfigInventory config=ConfigInventory.configTypes(63).supportedTypes(StackWorldBehaviors.withExportStrategy()).changeListener(this::changed).build();
    private final MossIOController io=new MossIOController(this);
    private final IUpgradeInventory upgrades=UpgradeInventories.forMachine(MossInterfaceContent.ITEM.get(),5,this::changed);
    private final MultiCraftingTracker crafts=new MultiCraftingTracker(this,63);
    private CompoundTag legacy=new CompoundTag();
    private UUID owner;
    private GlobalPos anchor;
    private IGridConnection wireless;
    private IGridNode wirelessTarget;
    private boolean wired=true,unloaded,lastRedstone,pendingPulse;
    public MossIOInterfaceBlockEntity(BlockPos pos,BlockState state){
        super(MossInterfaceContent.ENTITY.get(),pos,state);
        settings.registerSetting(Settings.REDSTONE_CONTROLLED,RedstoneMode.IGNORE);
        settings.registerSetting(Settings.FUZZY_MODE,FuzzyMode.IGNORE_ALL);
        settings.registerSetting(Settings.SCHEDULING_MODE,SchedulingMode.DEFAULT);
        settings.registerSetting(Settings.CRAFT_ONLY,YesNo.NO);
        MossBusUpgradeFilter.install(upgrades);
        node.setVisualRepresentation(MossInterfaceContent.ITEM.get()).addService(ICraftingRequester.class,this).addService(IGridTickable.class,this);
    }
    private void changed(){if(io!=null)io.changed();else setChanged();}
    @Override public MossIOController io(){return io;}
    @Override public BlockEntity getBlockEntity(){return this;}
    @Override public IManagedGridNode getMainNode(){return node;}
    @Override public IGridNode getGridNode(Direction side){return wired?node.getNode():null;}
    @Override public AECableType getCableConnectionType(Direction side){return AECableType.SMART;}
    @Override public ConfigInventory getConfig(){return config;}
    @Override public IConfigManager getConfigManager(){return settings;}
    @Override public IUpgradeInventory getUpgrades(){return upgrades;}
    @Override public void saveChanges(){setChanged();}
    @Override public void saveIo(){setChanged();}
    @Override public boolean validIo(){return !unloaded&&!isRemoved()&&level!=null&&level.getBlockEntity(worldPosition)==this;}
    @Override public boolean readyIo(){return validIo()&&node.isActive();}
    @Override public boolean canUseIo(Player player){return MossIOHost.super.canUseIo(player)&&(owner==null||owner.equals(player.getUUID())||player.hasPermissions(2));}
    @Override public List<MossBusEndpoint> adjacent(){
        var result=new ArrayList<MossBusEndpoint>();
        for(var side:Direction.values()){var pos=worldPosition.relative(side);if(level.hasChunkAt(pos))result.add(MossBusEndpoint.at(level,pos,side.getOpposite()));}
        return result;
    }
    @Override public void setOwner(Player player){
        if(owner==null){owner=player.getUUID();node.setOwningPlayer(player);setChanged();}
        if(player instanceof ServerPlayer server&&owner.equals(player.getUUID())){
            for(var handle:NetworkLinkerAccess.all(server)){
                var candidate=AeNetworkLink.read(handle.stack());if(candidate.isEmpty())continue;
                var network=AeNetworkLink.resolve(server.getServer(),candidate.get());
                if(network.isPresent()&&AeNetworkLink.canAccess(server,network.get().grid())){anchor=candidate.get();setChanged();break;}
            }
        }
    }
    public void tick(){
        if(unloaded||!(level instanceof ServerLevel))return;
        redstoneChanged();if(level.getGameTime()%20==0)refreshNetwork();
    }
    public void redstoneChanged(){
        if(level==null||level.isClientSide)return;
        boolean signal=level.hasNeighborSignal(worldPosition);
        if(signal&&!lastRedstone)pendingPulse=true;
        if(signal!=lastRedstone){lastRedstone=signal;node.ifPresent((g,n)->g.getTickManager().alertDevice(n));}
    }
    private void refreshNetwork(){
        var local=node.getNode();if(local==null||!(level instanceof ServerLevel server))return;
        // Check physical neighbours first while the wireless node is not exposed. Never bridge two grids.
        boolean physical=false;
        for(var side:Direction.values()){
            var pos=worldPosition.relative(side);if(!server.hasChunkAt(pos))continue;
            var other=server.getCapability(AECapabilities.IN_WORLD_GRID_NODE_HOST,pos,null);
            if(other!=null&&other.getGridNode(side.getOpposite())!=null){physical=true;break;}
        }
        if(physical){clearWireless();wired=true;node.setExposedOnSides(EnumSet.allOf(Direction.class));return;}
        var target=anchor==null?null:AeNetworkLink.resolve(server.getServer(),anchor).map(AeNetworkLink.ResolvedNetwork::actionableNode).orElse(null);
        if(target==null||target==local){clearWireless();wired=true;node.setExposedOnSides(EnumSet.allOf(Direction.class));return;}
        // The placed owner's explicit connector anchor is the only wireless source; do not guess nearby networks.
        if(wirelessTarget!=target||wireless==null||!local.getConnections().contains(wireless)){
            clearWireless();wired=false;node.setExposedOnSides(EnumSet.noneOf(Direction.class));
            wireless=GridHelper.createConnection(local,target);wirelessTarget=target;
        }
    }
    private void clearWireless(){if(wireless!=null&&node.getNode()!=null&&node.getNode().getConnections().contains(wireless))wireless.destroy();wireless=null;wirelessTarget=null;}
    private boolean sleeping(){
        if(!io.enabled(true)&&!io.enabled(false))return true;
        if(!upgrades.isInstalled(appeng.core.definitions.AEItems.REDSTONE_CARD))return false;
        return switch(settings.getSetting(Settings.REDSTONE_CONTROLLED)){case IGNORE->false;case HIGH_SIGNAL->!lastRedstone;case LOW_SIGNAL->lastRedstone;case SIGNAL_PULSE->!pendingPulse;};
    }
    @Override public TickingRequest getTickingRequest(IGridNode gridNode){return new TickingRequest(appeng.core.settings.TickRates.ExportBus,sleeping());}
    @Override public TickRateModulation tickingRequest(IGridNode gridNode,int ticks){
        if(sleeping())return TickRateModulation.SLEEP;if(!readyIo())return TickRateModulation.IDLE;
        pendingPulse=false;dev.recursivecraft.runtime.MossBusTransferScheduler.enqueue(gridNode.getGrid(),this);
        return io.lastWork()?TickRateModulation.FASTER:TickRateModulation.SLOWER;
    }
    @Override public boolean requestIoCraft(ICraftingService service,int slot,AEKey key,long amount){return crafts.handleCrafting(slot,key,amount,level,service,new appeng.me.helpers.MachineSource(this));}
    @Override public com.google.common.collect.ImmutableSet<ICraftingLink> getRequestedJobs(){return crafts.getRequestedJobs();}
    @Override public long insertCraftedItems(ICraftingLink link,AEKey key,long amount,Actionable mode){return io.insertCraftedItems(link,key,amount,mode);}
    @Override public void jobStateChange(ICraftingLink link){crafts.jobStateChange(link);setChanged();}
    @Override public void returnToMainMenu(Player player,ISubMenu subMenu){MenuOpener.open(MossInterfaceContent.MENU.get(),player,subMenu.getLocator(),true);}
    @Override public ItemStack getMainMenuIcon(){return MossInterfaceContent.ITEM.get().getDefaultInstance();}
    public void open(Player player){if(canUseIo(player))MenuOpener.open(MossInterfaceContent.MENU.get(),player,MenuLocators.forBlockEntity(this));}
    @Override public void clearRemoved(){super.clearRemoved();unloaded=false;GridHelper.onFirstTick(this,be->{
        if(be.level==null||be.level.isClientSide||be.unloaded)return;
        if(be.owner!=null&&be.level instanceof ServerLevel server)be.node.setOwningPlayerId(appeng.api.features.IPlayerRegistry.getMapping(server.getServer()).getPlayerId(be.owner));
        if(be.owner!=null&&be.level instanceof ServerLevel server)be.node.setOwningPlayerId(appeng.api.features.IPlayerRegistry.getMapping(server.getServer()).getPlayerId(be.owner));
        be.lastRedstone=be.level.hasNeighborSignal(be.worldPosition);be.node.setExposedOnSides(EnumSet.allOf(Direction.class));be.node.create(be.level,be.worldPosition);be.refreshNetwork();
    });}
    private void detach(){unloaded=true;clearWireless();io.unload();node.destroy();}
    @Override public void onChunkUnloaded(){detach();super.onChunkUnloaded();}
    @Override public void setRemoved(){detach();super.setRemoved();}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.saveAdditional(tag,registries);var state=new CompoundTag();node.saveToNBT(state);io.writeToNBT(state,registries);
        config.writeToChildTag(state,"config",registries);upgrades.writeToNBT(state,"upgrades",registries);settings.writeToNBT(state,registries);crafts.writeToNBT(state);
        tag.put("mossIo",state);if(!legacy.isEmpty())tag.put("mossLegacyVirtual",legacy.copy());if(owner!=null)tag.putUUID("owner",owner);
        if(anchor!=null){tag.putString("anchorDimension",anchor.dimension().location().toString());tag.putLong("anchorPos",anchor.pos().asLong());}
        tag.putBoolean("pendingPulse",pendingPulse);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.loadAdditional(tag,registries);owner=tag.hasUUID("owner")?tag.getUUID("owner"):null;
        legacy=tag.contains("mossLegacyVirtual",10)?tag.getCompound("mossLegacyVirtual").copy():!tag.contains("mossIo",10)?tag.copy():new CompoundTag();
        if(tag.contains("mossIo",10)){var state=tag.getCompound("mossIo");node.loadFromNBT(state);config.readFromChildTag(state,"config",registries);upgrades.readFromNBT(state,"upgrades",registries);settings.readFromNBT(state,registries);crafts.readFromNBT(state);io.readFromNBT(state,registries);}
        var dimension=ResourceLocation.tryParse(tag.getString("anchorDimension"));anchor=dimension==null?null:GlobalPos.of(ResourceKey.create(Registries.DIMENSION,dimension),BlockPos.of(tag.getLong("anchorPos")));
        pendingPulse=tag.getBoolean("pendingPulse");
    }
}
