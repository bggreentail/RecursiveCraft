package dev.recursivecraft.content;

import dev.recursivecraft.runtime.*;
import dev.recursivecraft.ui.RegionSettingsLayout;
import java.util.UUID;
import net.minecraft.nbt.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** The configured tool is a real SavedData inventory, never a ghost marker. */
public final class MiningRegionMenu extends AbstractContainerMenu {
    public final int source;public final CompoundTag initial;private final UUID jobId;
    public MiningRegionMenu(int id,Inventory inventory,RegistryFriendlyByteBuf data){this(id,inventory,data.readVarInt(),data.readNbt(),new SimpleContainer(1));}
    private MiningRegionMenu(int id,Inventory inventory,int source,CompoundTag region,net.minecraft.world.Container tool){
        super(ModContent.MINING_REGION_MENU.get(),id);this.source=source;this.initial=region.copy();jobId=region.getUUID("id");
        addSlot(new Slot(tool,0,RegionSettingsLayout.TOOL_X,RegionSettingsLayout.TOOL_Y){@Override public int getMaxStackSize(){return 1;}});
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inventory,9+row*9+col,
                RegionSettingsLayout.INVENTORY_X+18*col,RegionSettingsLayout.INVENTORY_Y+18*row));
        for(int col=0;col<9;col++)addSlot(new Slot(inventory,col,
                RegionSettingsLayout.INVENTORY_X+18*col,RegionSettingsLayout.HOTBAR_Y));
    }
    public static void open(ServerPlayer player,int source,CompoundTag region){
        var job=MiningJobs.get(player.server).job(player.getUUID(),region);
        player.openMenu(new SimpleMenuProvider((id,inv,p)->new MiningRegionMenu(id,inv,source,region,job.tool),Component.literal("挖掘选区")),buf->{buf.writeVarInt(source);buf.writeNbt(region);});
    }
    public UUID jobId(){return jobId;}
    @Override public boolean stillValid(Player player){
        if(!(player instanceof ServerPlayer server))return true;
        var handle=NetworkLinkerAccess.first(server);if(handle==null)return false;
        var data=NetworkLinkerUpgradeRuntime.get(server,handle.stack());var regions=data.miningRegions();
        return data.has(NetworkLinkerUpgradeData.Upgrade.MINING)&&source>=0&&source<regions.size()&&regions.getCompound(source).hasUUID("id")&&regions.getCompound(source).getUUID("id").equals(jobId);
    }
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=slots.size())return ItemStack.EMPTY;var slot=slots.get(index);var stack=slot.getItem();if(stack.isEmpty())return ItemStack.EMPTY;var copy=stack.copy();
        if(index==0){if(!moveItemStackTo(stack,1,slots.size(),true))return ItemStack.EMPTY;}
        else if(!moveItemStackTo(stack,0,1,false))return ItemStack.EMPTY;
        if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();slot.onTake(player,stack);return copy;
    }
}
