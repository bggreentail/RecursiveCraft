package dev.recursivecraft.content;

import dev.recursivecraft.data.EntityScanSavedData;
import dev.recursivecraft.data.LootTableDisplayNames;
import dev.recursivecraft.data.ScannedEntity;
import dev.recursivecraft.data.ScannedLootTable;
import dev.recursivecraft.network.EntityScanPayloads;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/** Right click scans nearby targets; sneak-right-click opens the persistent library. */
public final class EntityScannerItem extends Item {
    private static final int MAX_CHAT_FIELD_LENGTH = 160;

    public EntityScannerItem(Properties properties) { super(properties); }

    /** Non-living container minecarts do not pass through Item#interactLivingEntity. */
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getTarget() instanceof LivingEntity
                && event.getItemStack().is(ModContent.ENTITY_SCANNER.get())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
            if (event.getEntity() instanceof ServerPlayer p)
                ((EntityScannerItem) event.getItemStack().getItem()).use(p.level(),p,event.getHand());
            return;
        }
        if (!(event.getTarget() instanceof AbstractMinecartContainer minecart)
                || !event.getItemStack().is(ModContent.ENTITY_SCANNER.get())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide()));
        if (!(event.getEntity() instanceof ServerPlayer serverPlayer)) return;
        if (!dev.recursivecraft.runtime.LinkedToolAccess.require(serverPlayer,event.getItemStack())) return;

        ScannedLootTable scan = EntityScanSavedData.get(serverPlayer.getServer())
                .captureMinecart(serverPlayer, minecart);
        if (scan == null) {
            serverPlayer.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.recursivecraft.loot_minecart_no_table"), false);
            return;
        }
        serverPlayer.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.loot_minecart_scanned",
                chatField(LootTableDisplayNames.bilingual(
                        scan.lootTable(), scan.displayName())),
                scan.lootTable().toString(), scan.loot().size()), false);
    }

    @Override
    public InteractionResult interactLivingEntity(
            ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            use(player.level(),player,hand);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide());
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        InteractionResult binding=dev.recursivecraft.runtime.LinkedToolAccess.bind(context);
        if(binding!=InteractionResult.PASS)return binding;
        if(player instanceof ServerPlayer p && !dev.recursivecraft.runtime.LinkedToolAccess.require(p,stack)) return InteractionResult.FAIL;
        if (!(context.getLevel().getBlockEntity(context.getClickedPos())
                instanceof RandomizableContainer)) {
            use(context.getLevel(),player,context.getHand());
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
        }
        if (context.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;

        ScannedLootTable scan = EntityScanSavedData.get(serverPlayer.getServer())
                .captureContainer(serverPlayer, context.getClickedPos());
        if (scan == null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "message.recursivecraft.loot_container_no_table"), false);
            return InteractionResult.FAIL;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "message.recursivecraft.loot_container_scanned",
                chatField(LootTableDisplayNames.bilingual(scan.lootTable(), scan.displayName())),
                scan.lootTable().toString(), scan.loot().size()), false);
        return InteractionResult.SUCCESS;
    }

    /**
     * Translation arguments are serialized into the clientbound chat packet. Keep captured
     * entity data as bounded plain text so modded names/NBT cannot make that packet invalid.
     */
    private static String chatField(String value) {
        if (value == null) return "";
        return value.length() <= MAX_CHAT_FIELD_LENGTH
                ? value
                : value.substring(0, MAX_CHAT_FIELD_LENGTH - 3) + "...";
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer) {
            if (!dev.recursivecraft.runtime.LinkedToolAccess.require(serverPlayer,stack)) return InteractionResultHolder.fail(stack);
            if (player.isShiftKeyDown()) EntityScanPayloads.send(serverPlayer, EntityScanPayloads.SCANNER_SCREEN, true);
            else dev.recursivecraft.runtime.ScannerService.start(serverPlayer);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }
}
