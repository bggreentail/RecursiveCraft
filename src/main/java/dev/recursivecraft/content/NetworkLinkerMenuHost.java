package dev.recursivecraft.content;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGridNode;
import appeng.api.storage.ILinkStatus;
import appeng.helpers.WirelessCraftingTerminalMenuHost;
import appeng.menu.ISubMenu;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import appeng.menu.locator.ItemMenuHostLocator;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** AE2's real wireless-terminal host with the linker's intentionally unlimited range. */
final class NetworkLinkerMenuHost extends WirelessCraftingTerminalMenuHost<NetworkLinkerItem> {
    /**
     * AE2 runs crafting simulation on its calculator thread and calls the menu
     * host through ICraftingSimulationRequester. Never resolve the world from
     * that callback: chunk access there deadlocks against the server thread,
     * which is waiting for the calculation to finish.
     */
    private final IGridNode cachedActionableNode;

    NetworkLinkerMenuHost(
            NetworkLinkerItem item,
            Player player,
            ItemMenuHostLocator locator,
            BiConsumer<Player, ISubMenu> returnToMainMenu) {
        super(item, player, locator, returnToMainMenu);
        if (player instanceof ServerPlayer) {
            // Always open the linker with all resource types visible, including stacks
            // whose saved selection was left on fluids by an older upgrade drawer.
            getKeyTypeSelection().setEnabledSet(
                    java.util.List.copyOf(appeng.api.stacks.AEKeyTypes.getAll()));
        }
        this.cachedActionableNode = player instanceof ServerPlayer serverPlayer
                ? AeNetworkLink.resolve(serverPlayer.getServer(), getItemStack())
                        .map(AeNetworkLink.ResolvedNetwork::actionableNode)
                        .orElse(null)
                : null;
    }

    @Override
    protected AccessPointSignal getAccessPointSignal(IWirelessAccessPoint accessPoint) {
        return new AccessPointSignal(0, Double.MAX_VALUE);
    }

    @Override
    protected void updateConnectedAccessPoint() {
        // A network linker can anchor directly to a controller/grid node, so it
        // intentionally does not search the grid for a wireless access point.
    }

    @Override
    protected void updateLinkStatus() {
        // getLinkStatus resolves the anchor directly and remains authoritative.
    }

    @Override
    public ILinkStatus getLinkStatus() {
        if (ContainerPlannerBlockEntity.linked(getItemStack()) && getPlayer() instanceof ServerPlayer player) {
            var planner=ContainerPlannerBlockEntity.bound(player,getItemStack());
            if(planner==null||!planner.canUse(player)||planner.getActionableNode()!=cachedActionableNode)
                return ILinkStatus.ofDisconnected(net.minecraft.network.chat.Component.literal("绑定的规划器不可用"));
        }
        if(cachedActionableNode != null
                && cachedActionableNode.isActive()
                && cachedActionableNode.getGrid() != null){
            return consumeIdlePower(appeng.api.config.Actionable.SIMULATE)?ILinkStatus.ofConnected():ILinkStatus.ofDisconnected(net.minecraft.network.chat.Component.literal("可用能源不足"));
        }
        return ILinkStatus.ofDisconnected();
    }

    @Override
    public IGridNode getActionableNode() {
        return cachedActionableNode;
    }

    @Override
    protected double getPowerDrainPerTick() {
        return getPlayer() instanceof ServerPlayer p&&dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.get(p,getItemStack()).has(NetworkLinkerUpgradeData.Upgrade.POWER)
                ? appeng.core.AEConfig.instance().wireless_getDrainRate(0):0;
    }
    @Override public double extractAEPower(double amount,appeng.api.config.Actionable action,appeng.api.config.PowerMultiplier multiplier){
        if(!(getPlayer() instanceof ServerPlayer p))return amount;
        var data=dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.get(p,getItemStack());
        if(!data.has(NetworkLinkerUpgradeData.Upgrade.POWER))return super.extractAEPower(amount,action,multiplier);
        var grid=cachedActionableNode==null?null:cachedActionableNode.getGrid();if(grid==null||!AeNetworkLink.canAccess(p,grid))return 0;
        double before=data.power().credit;
        double paid=dev.recursivecraft.runtime.PowerEnergy.terminal(grid,multiplier.multiply(amount),data.power(),action,appeng.api.networking.security.IActionSource.ofPlayer(p));
        if(action==appeng.api.config.Actionable.MODULATE&&data.power().credit!=before)dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.save(p,new dev.recursivecraft.runtime.NetworkLinkerAccess.Handle(getItemStack(),()->{}),data);
        return multiplier.divide(paid);
    }
}
