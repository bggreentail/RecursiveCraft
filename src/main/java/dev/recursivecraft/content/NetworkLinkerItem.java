package dev.recursivecraft.content;

import appeng.api.features.GridLinkables;
import appeng.api.features.IGridLinkableHandler;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.blockentity.networking.ControllerBlockEntity;
import appeng.helpers.WirelessCraftingTerminalMenuHost;
import appeng.items.tools.powered.WirelessCraftingTerminalItem;
import appeng.menu.ISubMenu;
import appeng.menu.locator.ItemMenuHostLocator;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import dev.recursivecraft.runtime.VanillaStationSupport;
import net.minecraft.world.phys.BlockHitResult;

public final class NetworkLinkerItem extends WirelessCraftingTerminalItem {
    /** Assigned only by the client bootstrap, keeping JEI classes off the dedicated server path. */
    public static BiPredicate<BlockPos, Boolean> CLIENT_MACHINE_INTERACTION =
            (position, remove) -> false;

    public NetworkLinkerItem(Properties properties) {
        super(() -> Double.MAX_VALUE, properties.stacksTo(1));
    }

    public static void registerAe2Linking() {
        GridLinkables.register(ModContent.NETWORK_LINKER.get(), new IGridLinkableHandler() {
            @Override
            public boolean canLink(ItemStack stack) {
                return stack.is(ModContent.NETWORK_LINKER.get());
            }

            @Override
            public void link(ItemStack stack, GlobalPos pos) {
                AeNetworkLink.write(stack, pos);
            }

            @Override
            public void unlink(ItemStack stack) {
                AeNetworkLink.clear(stack);
            }
        });
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.recursivecraft.network_linker").withStyle(ChatFormatting.GRAY));
        AeNetworkLink.read(stack).ifPresentOrElse(
                anchor -> tooltip.add(Component.translatable(
                                "tooltip.recursivecraft.network_linker.bound",
                                // 必须传 String：ResourceLocation 不是 Component / Number / Boolean /
                                // String 之一，直接当参数塞进去会让悬停渲染抛
                                // IllegalArgumentException —— 鼠标一划过物品就是客户端崩溃。
                                anchor.dimension().location().toString(),
                                anchor.pos().getX(),
                                anchor.pos().getY(),
                                anchor.pos().getZ())
                        .withStyle(ChatFormatting.AQUA)),
                () -> tooltip.add(Component.translatable("tooltip.recursivecraft.network_linker.unbound")
                        .withStyle(ChatFormatting.RED)));
        NetworkLinkerUpgradeData upgrades = NetworkLinkerUpgradeData.load(stack);
        for (NetworkLinkerUpgradeData.Upgrade upgrade : NetworkLinkerUpgradeData.Upgrade.values()) {
            if (upgrade.available() && upgrades.has(upgrade)) tooltip.add(Component.translatable(
                    "tooltip.recursivecraft.network_linker.upgrade",
                    Component.translatable("gui.recursivecraft.linker_upgrade." + upgrade.id()))
                    .withStyle(ChatFormatting.GOLD));
        }
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        if (level.getBlockEntity(context.getClickedPos()) instanceof ContainerPlannerBlockEntity planner) {
            if (player instanceof ServerPlayer serverPlayer) planner.bind(serverPlayer, context.getItemInHand());
            return InteractionResult.SUCCESS;
        }
        BlockPos position = LargeMachineStructure.controller(context.getLevel(),context.getClickedPos());

        if (level.getBlockEntity(position) instanceof ConnectorBindable machine) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            return player instanceof ServerPlayer serverPlayer && machine.bindConnector(serverPlayer,context.getItemInHand())
                    ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof ChunkMinerBlockEntity miner) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = miner.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.chunk_miner_unlinked"
                        : "error.recursivecraft.chunk_miner_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = miner.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.chunk_miner_linked"
                    : "error.recursivecraft.chunk_miner_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof AutoFarmBlockEntity farm) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = farm.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.auto_farm_unlinked"
                        : "error.recursivecraft.auto_farm_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = farm.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.auto_farm_linked"
                    : "error.recursivecraft.auto_farm_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof LootFabricatorBlockEntity fabricator) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = fabricator.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.loot_fabricator_unlinked"
                        : "error.recursivecraft.loot_fabricator_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = fabricator.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.loot_fabricator_linked"
                    : "error.recursivecraft.loot_fabricator_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof SelfIteratingSimChamberBlockEntity chamber) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = chamber.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.sim_chamber_unlinked"
                        : "error.recursivecraft.sim_chamber_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = chamber.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.sim_chamber_linked"
                    : "error.recursivecraft.sim_chamber_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof OmniLootFabricatorBlockEntity omniFabricator) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = omniFabricator.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.omni_loot_fabricator_unlinked"
                        : "error.recursivecraft.omni_loot_fabricator_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = omniFabricator.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.omni_loot_fabricator_linked"
                    : "error.recursivecraft.omni_loot_fabricator_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof EnchantmentExchangerBlockEntity exchanger) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = exchanger.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.enchantment_exchanger_unlinked"
                        : "error.recursivecraft.enchantment_exchanger_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = exchanger.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.enchantment_exchanger_linked"
                    : "error.recursivecraft.enchantment_exchanger_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof MythicSpawnerBlockEntity spawner) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = spawner.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.me_spawner_unlinked"
                        : "error.recursivecraft.me_spawner_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = spawner.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.me_spawner_linked"
                    : "error.recursivecraft.me_spawner_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof VillagerTradeStationBlockEntity station) {
            if (level.isClientSide()) return InteractionResult.SUCCESS;
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.FAIL;
            if (player.isShiftKeyDown()) {
                boolean removed = station.unbind(serverPlayer);
                player.displayClientMessage(Component.translatable(removed
                        ? "message.recursivecraft.villager_trade_station_unlinked"
                        : "error.recursivecraft.villager_trade_station_permission"), false);
                return removed ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            ItemStack linker = context.getItemInHand();
            var anchor = AeNetworkLink.read(linker);
            if (anchor.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.FAIL;
            }
            var resolved = AeNetworkLink.resolve(serverPlayer.getServer(), anchor.get());
            if (resolved.isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!AeNetworkLink.canAccess(serverPlayer, resolved.get().grid())) {
                player.displayClientMessage(Component.translatable(
                        "error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            boolean bound = station.bind(serverPlayer, anchor.get());
            player.displayClientMessage(Component.translatable(bound
                    ? "message.recursivecraft.villager_trade_station_linked"
                    : "error.recursivecraft.villager_trade_station_permission"), false);
            return bound ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }

        if (level.getBlockEntity(position) instanceof IWirelessAccessPoint accessPoint) {
            if (level.isClientSide()) {
                return InteractionResult.SUCCESS;
            }
            ItemStack linker = context.getItemInHand();
            if (player.isShiftKeyDown()) {
                boolean cleared = AeNetworkLink.clear(linker);
                player.displayClientMessage(Component.translatable(cleared
                        ? "message.recursivecraft.network_unlinked"
                        : "error.recursivecraft.network_not_linked"), false);
                return InteractionResult.SUCCESS;
            }
            if (!(player instanceof ServerPlayer serverPlayer)
                    || !accessPoint.isActive()
                    || accessPoint.getGrid() == null) {
                player.displayClientMessage(Component.translatable("error.recursivecraft.access_point_offline"), false);
                return InteractionResult.FAIL;
            }
            if (!serverPlayer.mayInteract(level, position) || !serverPlayer.serverLevel().mayInteract(serverPlayer, position)) {
                player.displayClientMessage(Component.translatable("error.recursivecraft.network_permission"), false);
                return InteractionResult.FAIL;
            }
            AeNetworkLink.write(linker, GlobalPos.of(level.dimension(), position.immutable()));
            dev.recursivecraft.data.CraftlineSavedData.get(serverPlayer.server).addNetworkMember(
                    GlobalPos.of(level.dimension(), position.immutable()), serverPlayer.getUUID());
            player.displayClientMessage(Component.translatable("message.recursivecraft.network_linked"), false);
            return InteractionResult.SUCCESS;
        }

        if (level instanceof net.minecraft.server.level.ServerLevel serverLevel
                && level.getBlockEntity(position) instanceof ControllerBlockEntity) {
            var node = AeNetworkLink.gridNode(serverLevel, position);
            if (node != null && node.getGrid() != null) {
                ItemStack linker = context.getItemInHand();
                if (player.isShiftKeyDown()) {
                    boolean cleared = AeNetworkLink.clear(linker);
                    player.displayClientMessage(Component.translatable(cleared
                            ? "message.recursivecraft.network_unlinked"
                            : "error.recursivecraft.network_not_linked"), false);
                    return InteractionResult.SUCCESS;
                }
                if (!(player instanceof ServerPlayer serverPlayer)
                        || !node.isActive()) {
                    player.displayClientMessage(Component.translatable(
                            "error.recursivecraft.network_offline"), false);
                    return InteractionResult.FAIL;
                }
                if (!serverPlayer.mayInteract(level, position) || !serverLevel.mayInteract(serverPlayer, position)) {
                    player.displayClientMessage(Component.translatable(
                            "error.recursivecraft.network_permission"), false);
                    return InteractionResult.FAIL;
                }
                AeNetworkLink.write(linker, GlobalPos.of(level.dimension(), position.immutable()));
                dev.recursivecraft.data.CraftlineSavedData.get(serverPlayer.server).addNetworkMember(
                        GlobalPos.of(level.dimension(), position.immutable()), serverPlayer.getUUID());
                dev.recursivecraft.mycelium.MycelialService.mother(serverLevel,position);
                player.displayClientMessage(Component.translatable(
                        "message.recursivecraft.network_linked_controller"), false);
                return InteractionResult.SUCCESS;
            }
        } else if (level.isClientSide()
                && level.getBlockEntity(position) instanceof ControllerBlockEntity) {
            // Only ME controllers and wireless access points are network anchors.
            // Other AE blocks must continue into the machine-recipe binding path.
            return InteractionResult.SUCCESS;
        }

        // Explicit mod-machine binding above retains priority over generic container linking.
        if (ContainerPlannerBlockEntity.linked(context.getItemInHand())) {
            if (player instanceof ServerPlayer serverPlayer) {
                var planner = ContainerPlannerBlockEntity.bound(serverPlayer, context.getItemInHand());
                if (planner == null) ContainerPlannerBlockEntity.notice(player, "绑定的容器规划器不在线或已更换");
                else planner.connect(serverPlayer, context.getClickedPos(), context.getClickedFace(), player.isShiftKeyDown());
            }
            return InteractionResult.SUCCESS;
        }
        // Generic recipe machines are bound by the client-side middle-click
        // gesture. Right-click must remain available to the machine itself.
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return super.use(level, player, hand);
    }

    @Override
    protected boolean openFromInventory(Player player, ItemMenuHostLocator locator, boolean returning) {
        var stack = locator.locateItem(player);
        if (!ContainerPlannerBlockEntity.linked(stack)) return super.openFromInventory(player, locator, returning);
        if (player instanceof ServerPlayer serverPlayer) {
            var planner = ContainerPlannerBlockEntity.bound(serverPlayer, stack);
            if (planner == null || !planner.canUse(player)) {
                ContainerPlannerBlockEntity.notice(player, "绑定的容器规划器不在线、已更换或已冻结");
                return false;
            }
        }
        return appeng.menu.MenuOpener.open(appeng.menu.me.items.WirelessCraftingTermMenu.TYPE, player, locator, returning);
    }

    @Override
    public GlobalPos getLinkedPosition(ItemStack stack) {
        return AeNetworkLink.read(stack).orElse(null);
    }

    @Override
    public IGrid getLinkedGrid(ItemStack stack, Level level, Consumer<Component> error) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel serverLevel)) return null;
        var resolved = AeNetworkLink.resolve(serverLevel.getServer(), stack);
        if (resolved.isPresent()) return resolved.get().grid();
        if (error != null) {
            error.accept(Component.translatable("error.recursivecraft.network_offline"));
        }
        return null;
    }

    @Override
    public WirelessCraftingTerminalMenuHost<?> getMenuHost(
            Player player, ItemMenuHostLocator locator, BlockHitResult hitResult) {
        return new NetworkLinkerMenuHost(this, player, locator,
                (returnPlayer, submenu) -> openFromInventory(returnPlayer, locator, true));
    }

    @Override
    public double getAECurrentPower(ItemStack stack) {
        return Double.MAX_VALUE;
    }

    @Override
    public double getAEMaxPower(ItemStack stack) {
        return Double.MAX_VALUE;
    }

    @Override
    public boolean usePower(Player player, double amount, ItemStack stack) {
        return true;
    }

    @Override
    public boolean hasPower(Player player, double amount, ItemStack stack) {
        return true;
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return false;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        return useOn(context);
    }
}
