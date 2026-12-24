package dev.recursivecraft.content;

import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * Handles sneak-use card installation before an item's own use behaviour can
 * swallow the block interaction. Keeping this server-side also makes the
 * inventory mutation authoritative and prevents client/server ghost cards.
 */
public final class MachineCardInteraction {
    private MachineCardInteraction() {
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        if (player.level().isClientSide || !player.isShiftKeyDown()) return;

        ItemStack held = player.getItemInHand(event.getHand());
        if (held.isEmpty()) return;
        BlockEntity target = player.level().getBlockEntity(event.getPos());

        boolean recognized = false;
        boolean inserted = false;
        if (target instanceof MythicSpawnerBlockEntity spawner
                && spawner.acceptsSimulationCard(held)) {
            recognized = true;
            inserted = spawner.tryInsertSimulationCard(player, held);
        } else if (target instanceof AutoFarmBlockEntity farm && farm.acceptsUpgrade(held)) {
            recognized = true;
            inserted = farm.tryInsertUpgrade(player, held);
        } else if (target instanceof ChunkMinerBlockEntity miner && miner.acceptsUpgrade(held)) {
            recognized = true;
            inserted = miner.tryInsertUpgrade(player, held);
        } else if (target instanceof LootFabricatorBlockEntity fabricator
                && fabricator.acceptsUpgrade(held)) {
            recognized = true;
            inserted = fabricator.tryInsertUpgrade(player, held);
        }

        if (!recognized) return;
        player.displayClientMessage(Component.translatable(
                inserted ? "message.recursivecraft.card_inserted"
                        : "message.recursivecraft.card_slot_unavailable"), true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
