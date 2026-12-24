package dev.recursivecraft.runtime;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.api.stacks.AEItemKey;
import appeng.menu.me.common.MEStorageMenu;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.TerminalConveniencePayloads;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TerminalConvenienceService {
    private TerminalConvenienceService() { }

    public static void sendRecent(ServerPlayer player, int menuId) {
        if (player.containerMenu.containerId != menuId
                || !(player.containerMenu instanceof MEStorageMenu menu)
                || !(menu.getHost() instanceof ItemMenuHost<?> host)) return;
        ItemStack linker = host.getItemStack();
        if (linker.is(ModContent.TOOL_BAG.get())) linker = ToolBagData.load(linker, player.registryAccess()).selected();
        if (!linker.is(ModContent.NETWORK_LINKER.get())) return;
        var anchor = AeNetworkLink.read(linker).orElse(null);
        List<String> items = anchor == null ? List.of() : CraftlineSavedData.get(player.server)
                .ordersFor(player.getUUID(), anchor).stream()
                .filter(order -> order.status() == CraftOrder.Status.COMPLETE && !order.steps().isEmpty())
                .sorted(Comparator.comparingLong(CraftOrder::finishedAt).reversed())
                .map(order -> order.target().wire()).distinct().limit(16).toList();
        PacketDistributor.sendToPlayer(player, new TerminalConveniencePayloads.Recent(menuId, items));
    }

    public static void pick(ServerPlayer player, BlockPos pos) {
        if (player.isSpectator() || player.containerMenu != player.inventoryMenu) return;
        var terminals = NetworkLinkerAccess.all(player);
        if (terminals.isEmpty() || !player.level().hasChunkAt(pos)
                || !(player.pick(player.blockInteractionRange(), 0, false) instanceof BlockHitResult hit)
                || !hit.getBlockPos().equals(pos)) return;
        var state = player.level().getBlockState(pos);
        if (state.getBlock() instanceof dev.recursivecraft.content.MachinePartBlock) {
            BlockPos core = dev.recursivecraft.content.MachinePartBlock.controller(pos, state);
            if (!player.level().hasChunkAt(core)) return;
            pos = core;
            state = player.level().getBlockState(core);
            if (!(state.getBlock() instanceof dev.recursivecraft.content.LargeMachineBlock)) return;
            hit = new BlockHitResult(hit.getLocation(), hit.getDirection(), core, hit.isInside());
        }
        ItemStack sample = state.getCloneItemStack(hit, player.level(), pos, player);
        if (sample.isEmpty()) return;
        var inventory = player.getInventory();
        // Prefer existing items. Never spawn survival items or discard a full hotbar slot.
        for (int slot = 0; slot < 36; slot++) {
            if (ItemStack.isSameItemSameComponents(inventory.getItem(slot), sample)) {
                select(player, slot);
                return;
            }
        }
        int empty = inventory.getFreeSlot();
        if (empty < 0) {
            player.displayClientMessage(Component.literal("背包已满，无法从网络取出方块"), true);
            return;
        }
        AEItemKey key = AEItemKey.of(sample);
        if (key == null) return;
        for (var terminal : terminals) {
            var anchor = AeNetworkLink.read(terminal.stack()).orElse(null);
            var network = anchor == null ? null : AeNetworkLink.resolve(player.server, anchor).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) continue;
            long extracted = AeStorageAccess.extract(network.grid(), key, key.getMaxStackSize(), false, player);
            if (extracted <= 0) continue;
            inventory.setItem(empty, key.toStack((int) extracted));
            select(player, empty);
            return;
        }
        player.displayClientMessage(Component.literal("终端网络未连接，或网络中没有该方块"), true);
    }

    private static void select(ServerPlayer player, int slot) {
        if (slot < 9) player.getInventory().selected = slot;
        else player.getInventory().pickSlot(slot);
        player.getInventory().setChanged();
        player.connection.send(new ClientboundSetCarriedItemPacket(player.getInventory().selected));
        player.inventoryMenu.broadcastChanges();
    }
}
