package dev.recursivecraft.content;

import appeng.api.behaviors.*;
import appeng.api.config.*;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.parts.*;
import appeng.api.stacks.*;
import appeng.core.definitions.AEItems;
import appeng.items.parts.PartModels;
import appeng.parts.PartModel;
import appeng.parts.automation.ExportBusPart;
import appeng.parts.automation.StackWorldBehaviors;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.entity.player.Player;
import appeng.util.SettingsFrom;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.MenuType;

/** One AE node with independent import/export configuration and AE's transfer/crafting lifecycle. */
public final class MossIOBusPart extends ExportBusPart implements MossIOHost {
    @PartModels public static final IPartModel OFF = new PartModel(id("export_bus_base"), id("export_bus_off"));
    @PartModels public static final IPartModel ON = new PartModel(id("export_bus_base"), id("export_bus_on"));
    @PartModels public static final IPartModel ACTIVE = new PartModel(id("export_bus_base"), id("export_bus_has_channel"));
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath("recursivecraft", "part/moss_" + name); }
    private final MossIOController io=new MossIOController(this);
    public MossIOBusPart(IPartItem<?> item){super(item);MossBusUpgradeFilter.install(getUpgrades());}
    @Override public MossIOController io(){return io;}
    @Override public int getPriority(){return io.getPriority();}
    @Override public void setPriority(int value){io.setPriority(value);}
    @Override public java.util.List<MossBusEndpoint> adjacent(){
        var pos=getBlockEntity().getBlockPos().relative(getSide());
        return getLevel().hasChunkAt(pos)?java.util.List.of(MossBusEndpoint.at(getLevel(),pos,getSide().getOpposite())):java.util.List.of();
    }
    @Override public void saveIo(){if(getHost()!=null)getHost().markForSave();}
    @Override public boolean validIo(){return getHost()!=null&&!getBlockEntity().isRemoved()&&getHost().getPart(getSide())==this;}
    @Override public boolean readyIo(){return validIo()&&canDoBusWork();}
    @Override public boolean requestIoCraft(appeng.api.networking.crafting.ICraftingService service,int slot,AEKey key,long amount){return requestCrafting(service,slot,key,amount);}
    @Override protected int getOperationsPerTick(){return io.getOperationsPerTick();}
    @Override protected boolean doBusWork(IGrid grid){dev.recursivecraft.runtime.MossBusTransferScheduler.enqueue(grid,this);return io.lastWork();}
    @Override protected boolean isSleeping(){return io==null||!io.enabled(true)&&!io.enabled(false)||super.isSleeping();}
    @Override public void upgradesChanged(){super.upgradesChanged();if(io!=null)io.changed();}
    @Override public long insertCraftedItems(ICraftingLink link,AEKey key,long amount,Actionable mode){return io.insertCraftedItems(link,key,amount,mode);}
    @Override protected MenuType<?> getMenuType(){return MossIOBusContent.MENU.get();}
    @Override public IPartModel getStaticModels(){return isActive()&&isPowered()?ACTIVE:isPowered()?ON:OFF;}
    @Override public void writeToNBT(CompoundTag tag,HolderLookup.Provider registries){super.writeToNBT(tag,registries);io.writeToNBT(tag,registries);}
    @Override public void readFromNBT(CompoundTag tag,HolderLookup.Provider registries){super.readFromNBT(tag,registries);io.readFromNBT(tag,registries);}
    @Override public void exportSettings(SettingsFrom mode,DataComponentMap.Builder builder){super.exportSettings(mode,builder);io.exportSettings(mode,builder);}
    @Override public void importSettings(SettingsFrom mode,DataComponentMap components,Player player){super.importSettings(mode,components,player);io.importSettings(mode,components,player);}
    @Override public void removeFromWorld(){io.unload();super.removeFromWorld();}
    public static Map<String,String> decodeBindings(String json){return MossIOController.decodeBindings(json);}
}
