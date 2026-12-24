package dev.recursivecraft.content;

import appeng.blockentity.networking.ControllerBlockEntity;
import appeng.blockentity.storage.DriveBlockEntity;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.runtime.AlphaPackPower;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

/** Single-use native AE starter structure; rewards follow successful placement. */
public final class AlphaPackItem extends Item {
    public AlphaPackItem(Properties properties) { super(properties.stacksTo(1)); }
    // Keep Item.useOn as PASS: NeoForge wraps it in a separate snapshot transaction.
    // The ray-targeted use() below owns one multi-block event, rollback and reward commit.
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.NONE);
        var result = hit.getType() == HitResult.Type.BLOCK ? place(level, player, hand, hit) : InteractionResult.PASS;
        return new InteractionResultHolder<>(result, player.getItemInHand(hand));
    }
    private InteractionResult place(Level level, Player player, InteractionHand hand, BlockHitResult hit) {
        var layout = AlphaPackLayout.at(level, hit, player.getDirection());
        var pack = player.getItemInHand(hand);
        if (player.isSpectator() || !player.mayBuild() || player.getCooldowns().isOnCooldown(this)) return InteractionResult.FAIL;
        for (var cell : layout.cells()) {
            if (!AlphaPackLayout.free(level, cell) || !level.mayInteract(player, cell.pos())
                    || !player.mayUseItemAt(cell.pos(), hit.getDirection(), pack)) {
                if (!level.isClientSide) player.displayClientMessage(Component.translatable("message.recursivecraft.alpha_pack.blocked"), true);
                return InteractionResult.FAIL;
            }
        }
        if (!(player instanceof ServerPlayer server)) return InteractionResult.SUCCESS;
        var storage = required("recursivecraft:moss_storage_component_1m", 1);
        var gifts = List.of(new ItemStack(ModContent.NETWORK_LINKER.get()),
                required("ae2:fluix_glass_cable", 64), required("ae2:storage_bus", 1));
        var power = AlphaPackPower.data(server.serverLevel());
        if (power.locked()) {
            server.displayClientMessage(Component.translatable("message.recursivecraft.alpha_pack.failed"), true);
            return InteractionResult.FAIL;
        }
        var snapshots = layout.cells().stream().map(c -> BlockSnapshot.create(level.dimension(), level, c.pos())).toList();
        boolean committed = false;
        try {
            for (var cell : layout.cells()) if (!level.setBlock(cell.pos(), cell.state(), 3)) return InteractionResult.FAIL;
            if (EventHooks.onMultiBlockPlace(player, snapshots, hit.getDirection())) return InteractionResult.FAIL;
            if (!(level.getBlockEntity(layout.controller()) instanceof ControllerBlockEntity controller)
                    || !(level.getBlockEntity(layout.drive()) instanceof DriveBlockEntity drive)) return InteractionResult.FAIL;
            for (var cell : layout.cells()) cell.state().getBlock().setPlacedBy(level, cell.pos(), cell.state(), player,
                    new ItemStack(cell.state().getBlock()));
            if (!drive.getInternalInventory().getStackInSlot(0).isEmpty()) return InteractionResult.FAIL;
            drive.getInternalInventory().setItemDirect(0, storage); drive.setChanged();
            AlphaPackPower.activate(power, controller);
            if (!player.getAbilities().instabuild) pack.shrink(1);
            committed = true;
        } catch (RuntimeException error) {
            RecursiveCraftMod.LOGGER.error("Alpha pack placement failed", error);
            server.displayClientMessage(Component.translatable("message.recursivecraft.alpha_pack.failed"), true);
            return InteractionResult.FAIL;
        } finally {
            if (!committed) {
                power.remove(layout.controller());
                if (level.getBlockEntity(layout.drive()) instanceof DriveBlockEntity drive)
                    drive.getInternalInventory().setItemDirect(0, ItemStack.EMPTY);
                for (int i = snapshots.size()-1; i >= 0; i--) snapshots.get(i).restore();
            }
        }
        for (var gift : gifts) if (!server.getInventory().add(gift)) server.drop(gift, false);
        server.getInventory().setChanged(); server.getCooldowns().addCooldown(this, 10);
        server.displayClientMessage(Component.translatable("message.recursivecraft.alpha_pack.placed"), true);
        return InteractionResult.CONSUME;
    }
    private static ItemStack required(String id, int count) {
        var item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(id)).orElseThrow(() -> new IllegalStateException("Missing alpha pack item: " + id));
        return new ItemStack(item, count);
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.recursivecraft.alpha_pack").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.recursivecraft.alpha_pack.optional").withStyle(ChatFormatting.GOLD));
    }
    @Override public boolean isFoil(ItemStack stack) { return true; }
}
