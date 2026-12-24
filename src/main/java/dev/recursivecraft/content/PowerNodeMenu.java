package dev.recursivecraft.content;

import dev.recursivecraft.network.PowerNodePayloads;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Settings-only menu, with no invented item slots. */
public final class PowerNodeMenu extends AbstractContainerMenu {
    public final PowerNodeBlockEntity node;
    private final Player player;
    private long lastPush=Long.MIN_VALUE;
    public PowerNodeMenu(int id,Inventory inv,RegistryFriendlyByteBuf buf){this(id,inv,inv.player.level().getBlockEntity(buf.readBlockPos()) instanceof PowerNodeBlockEntity n?n:null);}
    public PowerNodeMenu(int id,Inventory inv,PowerNodeBlockEntity node){super(PowerContent.MENU.get(),id);this.node=node;this.player=inv.player;}
    @Override public boolean stillValid(Player player){return node!=null&&!node.isRemoved()&&player.level()==node.getLevel()&&player.distanceToSqr(node.getBlockPos().getCenter())<=64&&(!(player instanceof net.minecraft.server.level.ServerPlayer sp)||node.canConfigure(sp));}
    @Override public ItemStack quickMoveStack(Player p,int slot){return ItemStack.EMPTY;}
    @Override public void broadcastChanges(){super.broadcastChanges();if(player instanceof net.minecraft.server.level.ServerPlayer sp&&stillValid(sp)&&(lastPush==Long.MIN_VALUE||sp.level().getGameTime()-lastPush>=20))sendState();}
    public void sendState(){if(player instanceof net.minecraft.server.level.ServerPlayer sp&&stillValid(sp)){lastPush=sp.level().getGameTime();PacketDistributor.sendToPlayer(sp,new PowerNodePayloads.State(containerId,node.snapshot()));}}
}
