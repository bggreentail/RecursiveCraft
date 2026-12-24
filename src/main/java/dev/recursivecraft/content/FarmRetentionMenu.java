package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Native reserve slots with read-only synchronized configuration keys. */
public final class FarmRetentionMenu extends AbstractContainerMenu {
    public static final int DATA_COUNT=66, PLAYER_START=32;
    private final AutoFarmBlockEntity farm;
    private final ContainerData data;
    private int selected;
    public FarmRetentionMenu(int id,Inventory inventory,RegistryFriendlyByteBuf buffer) {
        this(id,inventory,find(inventory,buffer.readBlockPos()),new SimpleContainerData(DATA_COUNT));
    }
    public FarmRetentionMenu(int id,Inventory inventory,AutoFarmBlockEntity farm) {
        this(id,inventory,farm,null);
    }
    private FarmRetentionMenu(int id,Inventory inventory,AutoFarmBlockEntity farm,ContainerData client) {
        super(ModContent.FARM_RETENTION_MENU.get(),id);this.farm=farm;
        data=client!=null?client:new ContainerData() {
            public int get(int i) {
                if(i<16)return farm.retention().minimum(i);
                if(i<32)return farm.retentionHeld(i-16);
                if(i<48)return farm.retentionAvailable(i-32)&0xFFFF;
                if(i<64)return farm.retentionAvailable(i-48)>>>16;
                return i==64?(farm.hasSeedRetentionCard()?1:0):selected;
            }
            public void set(int i,int v) { }
            public int getCount(){return DATA_COUNT;}
        };
        addDataSlots(data);
        for(int i=0;i<16;i++) {
            final int index=i;
            addSlot(new Slot(farm.retention().reserves,i,FarmRetentionLayout.x(i),FarmRetentionLayout.reserveY(i)) {
                public boolean mayPlace(ItemStack stack) {
                    return farm.canConfigureRetention(inventory.player)&&farm.hasSeedRetentionCard()
                            &&farm.retention().accepts(index,stack);
                }
                public boolean mayPickup(Player player) { return farm.canConfigureRetention(player); }
            });
        }
        // Hidden slots provide native component-aware key synchronization, never item ownership.
        for(int i=0;i<16;i++)addSlot(new Slot(farm.retention().keys,i,-10000,-10000) {
            public boolean mayPlace(ItemStack stack){return false;}
            public boolean mayPickup(Player player){return false;}
            public boolean isActive(){return false;}
        });
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inventory,col+row*9+9,
                9+col*18,FarmRetentionLayout.INVENTORY_Y+row*18));
        for(int col=0;col<9;col++)addSlot(new Slot(inventory,col,9+col*18,FarmRetentionLayout.HOTBAR_Y));
    }
    private static AutoFarmBlockEntity find(Inventory inventory,BlockPos pos) {
        if(inventory.player.level().getBlockEntity(pos) instanceof AutoFarmBlockEntity farm)return farm;
        throw new IllegalStateException("Missing farm at "+pos);
    }
    public BlockPos position(){return farm.getBlockPos();}
    public ItemStack key(int index){return slots.get(16+index).getItem();}
    public int minimum(int index){return data.get(index);}
    public int held(int index){return data.get(16+index);}
    public int available(int index){return (data.get(32+index)&0xFFFF)|(data.get(48+index)<<16);}
    public boolean installed(){return data.get(64)!=0;}
    public int selected(){return Math.clamp(data.get(65),0,15);}
    public boolean setMinimum(Player player,int index,int minimum) {
        return stillValid(player)&&farm.hasSeedRetentionCard()&&farm.retention().setMinimum(index,minimum);
    }
    @Override public boolean clickMenuButton(Player player,int id) {
        if(!stillValid(player))return false;
        if(id>=200&&id<216){selected=id-200;return true;}
        if(id==300)return farm.retentionSetKey(player,selected,getCarried());
        if(id==301)return farm.retentionSetKey(player,selected,ItemStack.EMPTY);
        if(id==302&&player instanceof ServerPlayer server){farm.openMain(server);return true;}
        return false;
    }
    @Override public boolean stillValid(Player player) {
        return !farm.isRemoved()&&player.level().getBlockEntity(position())==farm
                &&player.distanceToSqr(position().getCenter())<=64&&farm.canConfigureRetention(player);
    }
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if(index<0||index>=slots.size()||index>=16&&index<32)return ItemStack.EMPTY;
        Slot slot=slots.get(index);if(!slot.hasItem()||!slot.mayPickup(player))return ItemStack.EMPTY;
        ItemStack source=slot.getItem(),copy=source.copy();
        if(index<16) { if(!moveItemStackTo(source,PLAYER_START,slots.size(),true))return ItemStack.EMPTY; }
        else if(!moveItemStackTo(source,0,16,false))return ItemStack.EMPTY;
        if(source.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();
        slot.onTake(player,source);return copy;
    }
}
