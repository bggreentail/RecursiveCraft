package dev.recursivecraft.content;

import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** AE edge socket. Wireless-only machines don't allocate an AE node. */
public final class MachinePartBlockEntity extends BlockEntity implements IInWorldGridNodeHost, net.minecraft.world.Nameable {
    @Override public net.minecraft.network.chat.Component getName() {
        var name = getCustomName();
        return name == null ? getBlockState().getBlock().getName() : name;
    }
    @Override public net.minecraft.network.chat.Component getCustomName() {
        if (level == null) return null;
        BlockPos core = MachinePartBlock.controller(worldPosition, getBlockState());
        if (!level.hasChunkAt(core) || !(level.getBlockState(core).getBlock() instanceof LargeMachineBlock)) return null;
        var controller = level.getBlockEntity(core);
        return controller instanceof net.minecraft.world.Nameable named ? named.getName()
                : level.getBlockState(core).getBlock().getName();
    }
    private IManagedGridNode node;
    private IGridNode linked;
    private IGridConnection link;
    public MachinePartBlockEntity(BlockPos pos,BlockState state) {super(ModContent.MACHINE_PART_ENTITY.get(),pos,state);}
    @Override public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
    }
    public void connect() {
        if(level==null || level.isClientSide)return;
        BlockPos core=MachinePartBlock.controller(worldPosition,getBlockState());
        IGridNode target=level.hasChunkAt(core) && level.getBlockEntity(core) instanceof VillagerTradeStationBlockEntity station
                ? station.getGridNode(Direction.UP) : null;
        if(target==null) {disconnect();return;}
        if(node==null) {
            node=GridHelper.createManagedNode(this,(owner,gridNode)->owner.setChanged())
                    .setInWorldNode(true).setIdlePowerUsage(0).setVisualRepresentation(ModContent.VILLAGER_TRADE_STATION_ITEM.get());
            node.setOwningPlayerId(target.getOwningPlayerId());
            node.create(level,worldPosition);
            level.invalidateCapabilities(worldPosition);
        }
        IGridNode local=node.getNode();
        if(local==null)return;
        // Adjacent nodes can already be connected automatically during node.create().
        IGridConnection existing=local.getConnections().stream()
                .filter(connection->connection.getOtherSide(local)==target).findFirst().orElse(null);
        if(existing!=null) {
            if(link!=null && link!=existing && local.getConnections().contains(link))link.destroy();
            linked=target;
            return;
        }
        if(link!=null && local.getConnections().contains(link))link.destroy();
        link=GridHelper.createConnection(local,target);
        linked=target;
    }
    private void disconnect() {
        boolean connected=node!=null;
        link=null; linked=null;
        if(node!=null) {node.destroy();node=null;}
        if(connected && level!=null)level.invalidateCapabilities(worldPosition);
    }
    @Override public IGridNode getGridNode(Direction side) {return node==null ? null : node.getNode();}
    @Override public void onChunkUnloaded() {disconnect();super.onChunkUnloaded();}
    @Override public void setRemoved() {disconnect();super.setRemoved();}
}
