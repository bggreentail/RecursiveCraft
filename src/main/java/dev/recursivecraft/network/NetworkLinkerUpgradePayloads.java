package dev.recursivecraft.network;

import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.NetworkLinkerAccess;
import dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime;
import dev.recursivecraft.runtime.NetworkLinkerUpgradeService;
import dev.recursivecraft.runtime.PortableWorkstationSessionService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.fluids.FluidUtil;

/** State and actions for the portable network-linker upgrade pages. */
public final class NetworkLinkerUpgradePayloads {
    private NetworkLinkerUpgradePayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record Request(String page) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("linker_upgrade_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), Request::page, Request::new);
        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> { if (context.player() instanceof ServerPlayer player) sendState(player, payload.page()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Configure(String page, String action, String value, int number)
            implements CustomPacketPayload {
        public static final Type<Configure> TYPE = new Type<>(id("linker_upgrade_configure"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Configure> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), Configure::page,
                ByteBufCodecs.stringUtf8(32), Configure::action,
                ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), Configure::value,
                ByteBufCodecs.VAR_INT, Configure::number,
                Configure::new);
        public static void handle(Configure payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                if (handle == null) return;
                NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
                NetworkLinkerUpgradeData.Upgrade required = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                if (required == null || !data.has(required)) return;
                if (data.transfers().frozen()) { dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player); return; }
                String action = payload.action();
                boolean belongs = action.equals("mark")
                        || payload.page().equals("fluid") && action.equals("fluid")
                        || payload.page().equals("experience") && action.equals("xp")
                        || payload.page().equals("magnet") && (action.startsWith("magnet") || action.startsWith("demag_"))
                        || payload.page().equals("smelting") && (action.equals("smelting") || action.startsWith("smelt_"))
                        || payload.page().equals("feeding") && (action.equals("feeding") || action.startsWith("feed_"))
                        || payload.page().equals("lighting") && action.startsWith("light_");
                if (!belongs) return;
                switch (payload.action()) {
                    case "mark" -> {
                        var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                        CraftResource resource = CraftResource.parse(payload.value());
                        if (network == null || resource == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                        var key = AeStorageAccess.key(resource, player.registryAccess());
                        if (key == null || network.grid().getStorageService().getCachedInventory().get(key) <= 0) return;
                        if (payload.page().equals("fluid") && resource.kind() != CraftResource.Kind.ITEM)
                            data.setFluid(data.fluidEnabled(), data.fluidFilter().equals(resource.wire()) ? "" : resource.wire());
                        else if (payload.page().equals("lighting") && resource.kind() == CraftResource.Kind.ITEM
                                && dev.recursivecraft.runtime.TerminalLightingService.isLight(resource.itemStack(player.registryAccess())))
                            data.setLighting(data.lightEnabled(), data.lightSource().equals(resource.wire()) ? "" : resource.wire(),
                                    data.lightRadius(),data.lightInterval(),data.lightThreshold());
                        else if (payload.page().equals("magnet") && resource.kind() == CraftResource.Kind.ITEM) {
                            var filter = new ArrayList<>(data.magnetFilter());
                            if (!filter.remove(resource.wire()) && filter.size() < 64) filter.add(resource.wire());
                            data.setMagnet(data.magnetEnabled(),data.magnetNbt(),data.magnetToAe(),
                                    data.magnetRadius(),data.magnetInterval(),data.magnetWhitelist(),filter);
                        } else if (payload.page().equals("feeding") && resource.kind() == CraftResource.Kind.ITEM
                                && resource.itemStack(player.registryAccess()).has(net.minecraft.core.component.DataComponents.FOOD)) {
                            var filter = new ArrayList<>(data.feedFilter());
                            if (!filter.remove(resource.wire()) && filter.size()<64) filter.add(resource.wire());
                            data.setFeedFilter(data.feedWhitelist(),filter);
                        } else return;
                    }
                    case "fluid" -> data.setFluid(payload.number() != 0 && !dev.recursivecraft.runtime.BucketModeService.active(player), payload.value());
                    case "xp" -> data.setXpLevel(Math.max(0, payload.number()));
                    case "magnet_radius", "magnet_interval", "magnet_enabled", "magnet_nbt", "magnet_destination", "magnet_mode" ->
                        data.setMagnet(action.equals("magnet_enabled") ? payload.number() != 0 : data.magnetEnabled(),
                            action.equals("magnet_nbt") ? payload.number() != 0 : data.magnetNbt(),
                            action.equals("magnet_destination") ? payload.number() != 0 : data.magnetToAe(),
                            payload.action().equals("magnet_radius") ? payload.number() : data.magnetRadius(),
                            payload.action().equals("magnet_interval") ? payload.number() : data.magnetInterval(),
                            action.equals("magnet_mode") ? payload.number() != 0 : data.magnetWhitelist(), data.magnetFilter());
                    case "magnet_remove" -> {
                        var filter = new ArrayList<>(data.magnetFilter());
                        if (payload.number() < 0 || payload.number() >= filter.size()) return;
                        filter.remove(payload.number());
                        data.setMagnet(data.magnetEnabled(),data.magnetNbt(),data.magnetToAe(),
                                data.magnetRadius(),data.magnetInterval(),data.magnetWhitelist(),filter);
                    }
                    case "light_enabled", "light_radius", "light_interval", "light_threshold", "light_place", "light_clear" -> {
                        data.setLighting(payload.action().equals("light_enabled") ? payload.number() != 0 : data.lightEnabled(),
                            payload.action().equals("light_clear") ? "" : data.lightSource(),
                            payload.action().equals("light_radius") ? payload.number() : data.lightRadius(),
                            payload.action().equals("light_interval") ? payload.number() : data.lightInterval(),
                            payload.action().equals("light_threshold") ? payload.number() : data.lightThreshold());
                        if (payload.action().equals("light_place")) data.setLightPlaceRange(payload.number());
                    }
                    case "magnet" -> applyMagnet(data, payload.value());
                    case "smelting" -> {
                        String[] values = payload.value().split("\\|", -1);
                        if (values.length >= 3) data.setSmelting(Boolean.parseBoolean(values[0]),
                                Boolean.parseBoolean(values[1]), Boolean.parseBoolean(values[2]));
                    }
                    case "smelt_fuel_fe" -> {
                        var network=AeNetworkLink.resolve(player.server,handle.stack()).orElse(null);
                        if(network==null || !AeNetworkLink.canAccess(player,network.grid())
                                || dev.recursivecraft.integration.ae2.AeFeFuelBridge.key()==null)return;
                        data.setSmeltPower(true);
                    }
                    case "smelt_fuel" -> {
                        var resource=CraftResource.parse(payload.value());
                        if(resource==null || resource.kind()!=CraftResource.Kind.ITEM)return;
                        ItemStack fuel=resource.itemStack(player.registryAccess());
                        if(!dev.recursivecraft.runtime.SmeltingFuelService.accepts(fuel))return;
                        data.setSmeltFuel(fuel.copyWithCount(1));
                    }
                    case "smelt_clear_fuel" -> data.setSmeltFuel(ItemStack.EMPTY);
                    case "smelt_input" -> {
                        CraftResource resource = CraftResource.parse(payload.value());
                        if (resource == null || resource.kind() != CraftResource.Kind.ITEM
                                || player.serverLevel().getRecipeManager().getRecipeFor(RecipeType.SMELTING,
                                new SingleRecipeInput(resource.itemStack(player.registryAccess())),
                                player.serverLevel()).isEmpty()) return;
                        data.assignSmeltInput(resource.wire(), data.smeltDistribute());
                    }
                    case "smelt_heat" -> {
                        CraftResource resource = CraftResource.parse(payload.value());
                        if (resource == null || resource.kind() != CraftResource.Kind.ITEM
                                || !isHeatItem(resource.id())) return;
                        data.toggleSmeltHeat(resource.wire());
                    }
                    case "smelt_clear" -> {
                        if (payload.number() == 0) {
                            for (int slot = 0; slot < data.smeltInputs().size(); slot++)
                                if (!returnSmeltInput(player, handle, data, slot)) break;
                        }
                        else data.clearSmeltHeat();
                    }
                    case "smelt_clear_input" -> {
                        if (!returnSmeltInput(player, handle, data, payload.number())) return;
                    }
                    case "smelt_take_input", "smelt_take_input_half" -> {
                        if (!takeSmeltInput(player, data, payload.number(),action.endsWith("_half"))) return;
                    }
                    case "smelt_take_input_quick" -> quickTakeSmelt(player, data, payload.number(), "");
                    case "smelt_take_quick" -> quickTakeSmelt(player, data, -1, payload.value());
                    case "smelt_return_input" -> {
                        if (!returnSmeltInput(player, handle, data, payload.number())) return;
                    }
                    case "smelt_clear_heat" -> data.clearSmeltHeat(payload.number());
                    case "smelt_take", "smelt_take_half" -> takeSmeltOutput(player, data, payload.value(),action.endsWith("_half"));
                    case "feed_mode" -> data.setFeedFilter(payload.number()!=0,data.feedFilter());
                    case "feed_add" -> {
                        // Virtual markers may come from JEI without a stored stack. Validate food
                        // on the server and make repeated additions idempotent, never toggle them.
                        CraftResource resource = CraftResource.parse(payload.value());
                        if (resource == null || resource.kind() != CraftResource.Kind.ITEM
                                || resource.itemStack(player.registryAccess()).getFoodProperties(player) == null) {
                            dev.recursivecraft.runtime.FeedingService.notice(player, "not_food"); return;
                        }
                        var filter = new ArrayList<>(data.feedFilter());
                        if (!filter.contains(resource.wire()) && !filter.contains(resource.id().toString())) {
                            if (filter.size() >= 64) { dev.recursivecraft.runtime.FeedingService.notice(player, "full"); return; }
                            filter.add(resource.wire());
                        }
                        data.setFeedFilter(data.feedWhitelist(), filter);
                    }
                    case "feed_remove" -> {
                        var filter = new ArrayList<>(data.feedFilter());
                        if (payload.number()<0 || payload.number()>=filter.size()) return;
                        filter.remove(payload.number()); data.setFeedFilter(data.feedWhitelist(),filter);
                    }
                    case "feeding" -> data.setFeeding(payload.number() != 0,
                            parseInt(payload.value(), data.feedStrategy().ordinal()));
                    case "feed_harmful", "feed_rare", "feed_reserve" -> data.setFeedProtection(
                            action.equals("feed_harmful") ? payload.number() != 0 : data.feedAvoidHarmful(),
                            action.equals("feed_rare") ? payload.number() != 0 : data.feedProtectRare(),
                            action.equals("feed_reserve") ? payload.number() : data.feedReserve());
                    case "feed_stop" -> {
                        data.setFeeding(false, data.feedStrategy().ordinal());
                        data.setFeedBuffEnabled(false);
                        dev.recursivecraft.runtime.FeedingService.cancel(player, true);
                    }
                    case "feed_all" -> {
                        var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                        dev.recursivecraft.runtime.FeedingService.toggleBatch(player, network.grid(), data);
                    }
                    case "feed_buff", "feed_totem", "feed_buff_add", "feed_buff_toggle", "feed_buff_remove", "feed_buff_effect", "feed_buff_order" -> {
                        if (!dev.recursivecraft.runtime.FeedingConfiguration.edit(player, data, action, payload.value(), payload.number())) return;
                    }
                    case "demag_corner" -> data.setDemagCorner(payload.number(),
                            player.level().dimension().location().toString(), player.blockPosition().asLong());
                    case "demag_clear" -> data.clearDemag();
                    default -> { return; }
                }
                NetworkLinkerUpgradeRuntime.save(player, handle, data);
                sendState(player, payload.page());
                // 消磁区域（磁铁禁区）刚改过：顺手把世界渲染那份镜像刷新了
                if (payload.action().startsWith("demag")) {
                    dev.recursivecraft.runtime.RegionService.syncMagnet(player);
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void takeSmeltOutput(
            ServerPlayer player, NetworkLinkerUpgradeData data, String wire, boolean half) {
        CraftResource resource = CraftResource.parse(wire);
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return;
        long available = data.smeltOutputs().getOrDefault(wire, 0L);
        ItemStack output = resource.itemStack(player.registryAccess());
        if (available <= 0 || output.isEmpty()) return;
        ItemStack cursor = player.containerMenu.getCarried();
        if (!cursor.isEmpty() && !ItemStack.isSameItemSameComponents(cursor, output)) return;
        int requested = (int)Math.min(available,output.getMaxStackSize());
        if (half) requested=(requested+1)/2;
        int amount = Math.min(requested, output.getMaxStackSize() - cursor.getCount());
        if (amount <= 0) return;
        output.setCount(cursor.getCount() + amount);
        player.containerMenu.setCarried(output);
        player.containerMenu.broadcastChanges();
        data.removeSmeltOutput(wire, amount);
    }

    private static boolean takeSmeltInput(ServerPlayer player, NetworkLinkerUpgradeData data, int slot, boolean half) {
        if (!player.containerMenu.getCarried().isEmpty() || slot < 0
                || slot >= data.smeltInputs().size()) return false;
        CraftResource resource = CraftResource.parse(data.smeltInputs().get(slot));
        int[] counts = data.smeltInputCounts();
        int amount = slot < counts.length ? counts[slot] : 0;
        if (amount <= 0) { data.clearSmeltInput(slot); return true; }
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return false;
        ItemStack stack = resource.itemStack(player.registryAccess());
        if (stack.isEmpty()) return false;
        int take = Math.min(amount, stack.getMaxStackSize());
        stack.setCount(half ? (take+1)/2 : take);
        player.containerMenu.setCarried(stack);
        player.containerMenu.broadcastChanges();
        if (amount > stack.getCount()) data.setSmeltInputCount(slot, amount - stack.getCount());
        else data.clearSmeltInput(slot);
        return true;
    }

    /** Shift transfers preflight all 36 inventory slots, leaving the source untouched when full. */
    private static void quickTakeSmelt(ServerPlayer player, NetworkLinkerUpgradeData data, int slot, String output) {
        boolean input = slot >= 0;
        if (input && slot >= data.smeltInputs().size()) return;
        String wire = input ? data.smeltInputs().get(slot) : output;
        CraftResource resource = CraftResource.parse(wire);
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return;
        ItemStack stack = resource.itemStack(player.registryAccess());
        if (stack.isEmpty()) return;
        long available = input ? data.smeltInputCounts()[slot] : data.smeltOutputs().getOrDefault(wire, 0L);
        int amount = (int)Math.min(available, stack.getMaxStackSize());
        if (amount <= 0) return;
        var inventory = player.getInventory();
        int capacity = 0;
        for (int i=0;i<36;i++) {
            var current=inventory.getItem(i);
            if (current.isEmpty()) capacity+=stack.getMaxStackSize();
            else if(ItemStack.isSameItemSameComponents(current,stack))capacity+=Math.max(0,current.getMaxStackSize()-current.getCount());
        }
        if(capacity<amount)return;
        int remaining=amount;
        for(int pass=0;pass<2;pass++)for(int i=0;i<36&&remaining>0;i++) {
            var current=inventory.getItem(i);
            if(pass==0&&!current.isEmpty()&&ItemStack.isSameItemSameComponents(current,stack)) {
                int moved=Math.min(remaining,Math.max(0,current.getMaxStackSize()-current.getCount()));current.grow(moved);remaining-=moved;
            } else if(pass==1&&current.isEmpty()) {
                int moved=Math.min(remaining,stack.getMaxStackSize());inventory.setItem(i,stack.copyWithCount(moved));remaining-=moved;
            }
        }
        if(input) {if(available>amount)data.setSmeltInputCount(slot,(int)available-amount);else data.clearSmeltInput(slot);}
        else data.removeSmeltOutput(wire,amount);
        inventory.setChanged();player.containerMenu.broadcastChanges();
    }

    private static boolean returnSmeltInput(ServerPlayer player, NetworkLinkerAccess.Handle handle,
                                            NetworkLinkerUpgradeData data, int slot) {
        if (data.transfers().frozen()) { dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player); return false; }
        if (slot < 0 || slot >= data.smeltInputs().size()) return false;
        CraftResource resource = CraftResource.parse(data.smeltInputs().get(slot));
        int[] counts = data.smeltInputCounts();
        int amount = slot < counts.length ? counts[slot] : 0;
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) {
            if (amount > 0) return false; // Unreadable identity is not proof that the paid input is absent.
            data.clearSmeltInput(slot);
            return true;
        }
        if (amount > 0) {
            var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
            var key = AeStorageAccess.key(resource, player.registryAccess());
            var source = appeng.api.networking.security.IActionSource.ofPlayer(player);
            if (network == null || key == null || !AeNetworkLink.canAccess(player, network.grid())
                    || AeStorageAccess.insertUnpowered(network.grid(), key, amount, true, source) <= 0) {
                return false;
            }
            long inserted = dev.recursivecraft.runtime.UpgradeAssetTransfers.transfer(data.transfers(), "smelt_input_return",
                    resource.wire(), amount, network.anchor().toString(),
                    requested -> AeStorageAccess.insertUnpowered(network.grid(), key, requested, false, source),
                    actual -> { if (actual == amount) data.clearSmeltInput(slot);
                        else data.setSmeltInputCount(slot, amount - (int)actual); },
                    () -> NetworkLinkerUpgradeRuntime.save(player, handle, data));
            if (inserted < 0) dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player);
            return inserted == amount;
        }
        data.clearSmeltInput(slot);
        return true;
    }

    public record OpenWorkstation(String page, List<String> ingredients) implements CustomPacketPayload {
        public static final Type<OpenWorkstation> TYPE = new Type<>(id("linker_upgrade_workstation"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenWorkstation> CODEC = new StreamCodec<>() {
            @Override public OpenWorkstation decode(RegistryFriendlyByteBuf b) {
                return new OpenWorkstation(ByteBufCodecs.stringUtf8(32).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 8).decode(b));
            }
            @Override public void encode(RegistryFriendlyByteBuf b, OpenWorkstation v) {
                ByteBufCodecs.stringUtf8(32).encode(b, v.page());
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 8)
                        .encode(b, new ArrayList<>(v.ingredients()));
            }
        };
        public OpenWorkstation { ingredients = List.copyOf(ingredients); }
        public static void handle(OpenWorkstation payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                NetworkLinkerUpgradeData.Upgrade upgrade = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                if (handle == null || upgrade == null
                        || !NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(upgrade)) return;
                player.closeContainer();
                switch (upgrade) {
                    case ANVIL -> player.openMenu(new SimpleMenuProvider((id, inventory, ignored) ->
                            new AnvilMenu(id, inventory, ContainerLevelAccess.NULL) {
                                @Override public boolean stillValid(Player player) { return true; }
                            }, Component.translatable("container.repair")));
                    case SMITHING -> player.openMenu(new SimpleMenuProvider((id, inventory, ignored) ->
                            new SmithingMenu(id, inventory, ContainerLevelAccess.NULL) {
                                @Override public boolean stillValid(Player player) { return true; }
                            }, Component.translatable("container.upgrade")));
                    case STONECUTTING -> player.openMenu(new SimpleMenuProvider((id, inventory, ignored) ->
                            new StonecutterMenu(id, inventory, ContainerLevelAccess.NULL) {
                                @Override public boolean stillValid(Player player) { return true; }
                            }, Component.translatable("container.stonecutter")));
                    default -> { }
                }
                fillWorkstationFromAe(player, handle.stack(), payload.ingredients());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void fillWorkstationFromAe(ServerPlayer player, ItemStack linker, List<String> ingredients) {
        if (ingredients.isEmpty()) return;
        var network = AeNetworkLink.resolve(player.server, linker).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
        int limit = player.containerMenu instanceof SmithingMenu ? 3
                : player.containerMenu instanceof AnvilMenu ? 2
                : player.containerMenu instanceof StonecutterMenu ? 1 : 0;
        int target = 0;
        for (String wire : ingredients) {
            if (target >= limit) break;
            CraftResource resource = CraftResource.parse(wire);
            if (resource == null || resource.kind() != CraftResource.Kind.ITEM) continue;
            var key = AeStorageAccess.key(resource, player.registryAccess());
            if (key == null || AeStorageAccess.extractUnpowered(network.grid(), key, 1, false,
                    appeng.api.networking.security.IActionSource.ofPlayer(player)) < 1) continue;
            player.containerMenu.getSlot(target++).set(resource.itemStack(player.registryAccess()));
        }
        player.containerMenu.broadcastChanges();
    }

    public record ToggleMagnet() implements CustomPacketPayload {
        public static final Type<ToggleMagnet> TYPE = new Type<>(id("linker_magnet_toggle"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToggleMagnet> CODEC = StreamCodec.unit(new ToggleMagnet());
        public static void handle(ToggleMagnet payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                if (handle == null) return;
                NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
                if (!data.has(NetworkLinkerUpgradeData.Upgrade.MAGNET)) return;
                data.setMagnet(!data.magnetEnabled(), data.magnetNbt(), data.magnetToAe(),
                        data.magnetRadius(), data.magnetInterval(), data.magnetWhitelist(), data.magnetFilter());
                NetworkLinkerUpgradeRuntime.save(player, handle, data);
                player.displayClientMessage(Component.translatable(data.magnetEnabled()
                        ? "message.recursivecraft.magnet_on" : "message.recursivecraft.magnet_off"), true);
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TransferToWorkstation(int containerId, String resource) implements CustomPacketPayload {
        public static final Type<TransferToWorkstation> TYPE = new Type<>(id("linker_workstation_transfer"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TransferToWorkstation> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, TransferToWorkstation::containerId,
                ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), TransferToWorkstation::resource,
                TransferToWorkstation::new);
        public static void handle(TransferToWorkstation payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)
                        || player.containerMenu.containerId != payload.containerId()) return;
                NetworkLinkerUpgradeData.Upgrade upgrade = player.containerMenu instanceof AnvilMenu
                        ? NetworkLinkerUpgradeData.Upgrade.ANVIL : player.containerMenu instanceof SmithingMenu
                        ? NetworkLinkerUpgradeData.Upgrade.SMITHING : player.containerMenu instanceof StonecutterMenu
                        ? NetworkLinkerUpgradeData.Upgrade.STONECUTTING : null;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                if (upgrade == null || handle == null
                        || !NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(upgrade)) return;
                CraftResource resource = CraftResource.parse(payload.resource());
                if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return;
                ItemStack stack = resource.itemStack(player.registryAccess());
                int limit = upgrade == NetworkLinkerUpgradeData.Upgrade.SMITHING ? 3
                        : upgrade == NetworkLinkerUpgradeData.Upgrade.ANVIL ? 2 : 1;
                int slot = -1;
                for (int i = 0; i < limit; i++) if (!player.containerMenu.getSlot(i).hasItem()
                        && player.containerMenu.getSlot(i).mayPlace(stack)) { slot = i; break; }
                if (slot < 0) return;
                var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                var key = AeStorageAccess.key(resource, player.registryAccess());
                if (network == null || key == null || !AeNetworkLink.canAccess(player, network.grid())
                        || AeStorageAccess.extractUnpowered(network.grid(), key, 1, false,
                        appeng.api.networking.security.IActionSource.ofPlayer(player)) < 1) return;
                player.containerMenu.getSlot(slot).set(stack.copyWithCount(1));
                player.containerMenu.broadcastChanges();
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SelectWorkstation(String page, ItemStack stack) implements CustomPacketPayload {
        public static final Type<SelectWorkstation> TYPE = new Type<>(id("linker_native_workstation_select"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SelectWorkstation> CODEC = new StreamCodec<>() {
            @Override public SelectWorkstation decode(RegistryFriendlyByteBuf b) {
                return new SelectWorkstation(ByteBufCodecs.stringUtf8(32).decode(b), ItemStack.STREAM_CODEC.decode(b));
            }
            @Override public void encode(RegistryFriendlyByteBuf b, SelectWorkstation v) {
                ByteBufCodecs.stringUtf8(32).encode(b, v.page()); ItemStack.STREAM_CODEC.encode(b, v.stack());
            }
        };
        public SelectWorkstation { stack = stack.copyWithCount(1); }
        public static void handle(SelectWorkstation payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                NetworkLinkerUpgradeData.Upgrade upgrade = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                if (handle == null || upgrade == null || (upgrade != NetworkLinkerUpgradeData.Upgrade.ANVIL
                        && upgrade != NetworkLinkerUpgradeData.Upgrade.SMITHING
                        && upgrade != NetworkLinkerUpgradeData.Upgrade.STONECUTTING)
                        || !NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(upgrade)) return;
                var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                PortableWorkstationSessionService.toggle(player, network.grid(), payload.page(), payload.stack());
                sendState(player, payload.page());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record WorkstationAction(String page, String action, int index) implements CustomPacketPayload {
        public static final Type<WorkstationAction> TYPE = new Type<>(id("linker_native_workstation_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WorkstationAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), WorkstationAction::page,
                ByteBufCodecs.stringUtf8(16), WorkstationAction::action,
                ByteBufCodecs.VAR_INT, WorkstationAction::index,
                WorkstationAction::new);
        public static void handle(WorkstationAction payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                NetworkLinkerUpgradeData.Upgrade upgrade = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                if (handle == null || upgrade == null
                        || !NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(upgrade)) return;
                var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                if (payload.action().equals("clear"))
                    PortableWorkstationSessionService.clear(player, payload.page(), payload.index());
                else if (payload.action().equals("take_half"))
                    PortableWorkstationSessionService.take(player,payload.page(),payload.index(),true);
                else if (payload.action().equals("apply"))
                    PortableWorkstationSessionService.apply(player, network.grid(), payload.page(), payload.index());
                sendState(player, payload.page());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Transfers real smelting input stacks, but only copies selection-slot markers.
     * AE repository clicks retain their own native handling.
     */
    public record PlaceCarried(String page, String target, int index, boolean single) implements CustomPacketPayload {
        public PlaceCarried(String page,String target,int index) { this(page,target,index,false); }
        public static final Type<PlaceCarried> TYPE = new Type<>(id("linker_upgrade_place_carried"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PlaceCarried> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32), PlaceCarried::page,
                ByteBufCodecs.stringUtf8(32), PlaceCarried::target,
                ByteBufCodecs.VAR_INT, PlaceCarried::index,
                ByteBufCodecs.BOOL, PlaceCarried::single,
                PlaceCarried::new);

        public static void handle(PlaceCarried payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                NetworkLinkerUpgradeData.Upgrade upgrade = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                ItemStack carried = player.containerMenu.getCarried();
                if (handle == null || upgrade == null || carried.isEmpty()) return;
                NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
                if (!data.has(upgrade)) return;
                var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                var source = appeng.api.networking.security.IActionSource.ofPlayer(player);
                CraftResource item = CraftResource.item(carried);
                if (data.transfers().frozen()) { dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player); return; }
                if (item != null && !acceptWire(player, item.wire())) return;
                if(payload.page().equals("smelting") && payload.target().equals("fuel")) {
                    if(!dev.recursivecraft.runtime.SmeltingFuelService.accepts(carried))return;
                    data.setSmeltFuel(carried.copyWithCount(1));
                    NetworkLinkerUpgradeRuntime.save(player,handle,data);sendState(player,payload.page());return;
                }
                if (payload.page().equals("smelting") && payload.target().equals("input") && item != null) {
                    if (payload.index() < 0 || payload.index() >= data.smeltInputs().size()
                            || player.serverLevel().getRecipeManager().getRecipeFor(RecipeType.SMELTING,
                            new SingleRecipeInput(carried.copyWithCount(1)), player.serverLevel()).isEmpty()) return;
                    String previousWire = data.smeltInputs().get(payload.index());
                    int previousCount = data.smeltInputCounts()[payload.index()];
                    boolean same = previousWire.equals(item.wire());
                    ItemStack swapped = ItemStack.EMPTY;
                    if (!same && !previousWire.isBlank() && previousCount > 0) {
                        CraftResource previous = CraftResource.parse(previousWire);
                        if (previous == null) return;
                        swapped = previous.itemStack(player.registryAccess());
                        if (swapped.isEmpty() || previousCount > swapped.getMaxStackSize()) return;
                        swapped.setCount(previousCount);
                    }
                    int current = same ? previousCount : 0;
                    int requested = payload.single() && swapped.isEmpty() ? 1 : carried.getCount();
                    int moved = Math.min(requested, Math.max(0, carried.getMaxStackSize() - current));
                    if (moved <= 0) return;
                    data.setSmeltInput(payload.index(), item.wire(), current + moved);
                    carried.shrink(moved);
                    player.containerMenu.setCarried(swapped.isEmpty() ? carried : swapped);
                    data.rebalanceSmeltInputs();
                    player.containerMenu.broadcastChanges();
                    NetworkLinkerUpgradeRuntime.save(player, handle, data);
                    sendState(player, payload.page());
                    return;
                }

                // Marker slots never consume the cursor stack.
                boolean dataChanged = false;
                boolean accepted = false;
                if (payload.page().equals("smelting") && item != null
                        && payload.target().equals("heat") && isHeatItem(item.id())) {
                    if (item.wire().length() > 32767) return;
                    accepted = data.setSmeltHeat(payload.index(), item.wire());
                    dataChanged = accepted;
                } else if (payload.page().equals("lighting") && payload.target().equals("filter") && item != null
                        && dev.recursivecraft.runtime.TerminalLightingService.isLight(carried)) {
                    data.setLighting(data.lightEnabled(), item.wire(), data.lightRadius(),
                            data.lightInterval(), data.lightThreshold());
                    accepted = true; dataChanged = true;
                } else if (payload.page().equals("magnet") && item != null
                        && payload.target().equals("filter")) {
                    ArrayList<String> filter = new ArrayList<>(data.magnetFilter());
                    if (payload.index() >= 0 && payload.index() < filter.size()) {
                        filter.set(payload.index(), item.wire());
                    } else if (filter.size() < 64) {
                        filter.add(item.wire());
                    } else return;
                    data.setMagnet(data.magnetEnabled(), data.magnetNbt(), data.magnetToAe(),
                            data.magnetRadius(), data.magnetInterval(), data.magnetWhitelist(), filter);
                    accepted = true;
                    dataChanged = true;
                } else if (payload.page().equals("feeding") && payload.target().equals("buff") && item != null) {
                    accepted = dev.recursivecraft.runtime.FeedingConfiguration.add(player, data, carried);
                    dataChanged = accepted;
                } else if (payload.page().equals("feeding") && payload.target().equals("filter") && item != null
                        && carried.getFoodProperties(player) != null) {
                    var filter = new ArrayList<>(data.feedFilter());
                    if (!filter.contains(item.wire()) && !filter.contains(item.id().toString())) {
                        if (filter.size() >= 64) { dev.recursivecraft.runtime.FeedingService.notice(player, "full"); return; }
                        filter.add(item.wire());
                    }
                    data.setFeedFilter(data.feedWhitelist(),filter);
                    accepted = true; dataChanged = true;
                } else if (payload.page().equals("fluid") && payload.target().equals("filter")) {
                    var contained = FluidUtil.getFluidContained(carried);
                    if (contained.isPresent() && !contained.get().isEmpty()) {
                        data.setFluid(data.fluidEnabled(), CraftResource.fluid(
                                contained.get().getFluid()).wire());
                        accepted = true;
                        dataChanged = true;
                    }
                } else if ((payload.page().equals("anvil") || payload.page().equals("smithing")
                        || payload.page().equals("stonecutting")) && payload.target().equals("input")) {
                    accepted = PortableWorkstationSessionService.set(
                            player, payload.page(), payload.index(), carried, payload.single());
                }
                if (!accepted) return;
                if (dataChanged) NetworkLinkerUpgradeRuntime.save(player, handle, data);
                sendState(player, payload.page());
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** One ordered JEI transfer, avoiding toggle semantics and stale selections. */
    public record JeiFill(String page, List<ItemStack> inputs, ItemStack expectedOutput) implements CustomPacketPayload {
        public JeiFill(String page,List<ItemStack> inputs) {this(page,inputs,ItemStack.EMPTY);}
        public static final Type<JeiFill> TYPE = new Type<>(id("linker_upgrade_jei_fill"));
        public static final StreamCodec<RegistryFriendlyByteBuf, JeiFill> CODEC = new StreamCodec<>() {
            @Override public JeiFill decode(RegistryFriendlyByteBuf b) {
                return new JeiFill(ByteBufCodecs.stringUtf8(32).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 8).decode(b),ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
            }
            @Override public void encode(RegistryFriendlyByteBuf b, JeiFill value) {
                ByteBufCodecs.stringUtf8(32).encode(b, value.page());
                ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 8)
                        .encode(b, new ArrayList<>(value.inputs()));
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b,value.expectedOutput());
            }
        };
        public JeiFill { inputs = inputs.stream().filter(stack -> !stack.isEmpty())
                .map(ItemStack::copy).limit(8).toList(); }

        public static void handle(JeiFill payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
                NetworkLinkerUpgradeData.Upgrade upgrade = NetworkLinkerUpgradeData.Upgrade.parse(payload.page());
                if (handle == null || upgrade == null) return;
                NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
                if (!data.has(upgrade)) return;
                var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
                if (network == null || !AeNetworkLink.canAccess(player, network.grid())) return;
                if (upgrade == NetworkLinkerUpgradeData.Upgrade.SMELTING) {
                    if (data.transfers().frozen()) { dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player); return; }
                    ItemStack input = payload.inputs().isEmpty() ? ItemStack.EMPTY : payload.inputs().getFirst();
                    CraftResource resource = CraftResource.item(input);
                    if (resource != null && !acceptWire(player, resource.wire())) return;
                    if (resource == null || player.serverLevel().getRecipeManager().getRecipeFor(
                            RecipeType.SMELTING, new SingleRecipeInput(input), player.serverLevel()).isEmpty()) return;
                    for (int slot = 0; slot < data.smeltInputs().size(); slot++) {
                        if (!returnSmeltInput(player, handle, data, slot)) return;
                    }
                    var key = appeng.api.stacks.AEItemKey.of(input);
                    var source = appeng.api.networking.security.IActionSource.ofPlayer(player);
                    int amount = Math.max(1, Math.min(input.getCount(), input.getMaxStackSize()));
                    if (key == null || AeStorageAccess.extractUnpowered(
                            network.grid(), key, amount, true, source) < amount) return;
                    long extracted = dev.recursivecraft.runtime.UpgradeAssetTransfers.transfer(data.transfers(), "smelt_jei_extract",
                            resource.wire(), amount, network.anchor().toString(),
                            requested -> AeStorageAccess.extractUnpowered(network.grid(), key, requested, false, source),
                            actual -> { data.setSmeltInput(0, resource.wire(), (int)actual); data.rebalanceSmeltInputs(); },
                            () -> NetworkLinkerUpgradeRuntime.save(player, handle, data));
                    if (extracted < 0) dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player);
                } else if (upgrade == NetworkLinkerUpgradeData.Upgrade.ANVIL
                        || upgrade == NetworkLinkerUpgradeData.Upgrade.SMITHING
                        || upgrade == NetworkLinkerUpgradeData.Upgrade.STONECUTTING) {
                    PortableWorkstationSessionService.replaceFromJei(player,network.grid(),payload.page(),payload.inputs(),payload.expectedOutput());
                } else return;
                sendState(player, payload.page());
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ResourceView(String resource, String name, long amount) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ResourceView> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), ResourceView::resource,
                ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), ResourceView::name,
                ByteBufCodecs.VAR_LONG, ResourceView::amount,
                ResourceView::new);
    }

    public record State(String page, int flags, boolean fluidEnabled, String fluidFilter,
                        int xpLevel, long networkXp, boolean magnetEnabled, boolean magnetNbt,
                        boolean magnetToAe, int magnetRadius, int magnetInterval,
                        boolean magnetWhitelist, List<String> magnetFilter,
                        boolean smeltRefill, boolean smeltDistribute, boolean smeltSend,
                        List<String> smeltInputs, List<Integer> smeltInputCounts, List<String> smeltHeat, List<Double> smeltHeatSpeed,
                        List<Integer> smeltProgress,
                        List<ResourceView> smeltOutputs, ItemStack smeltFuel, double smeltFuelCredit, boolean smeltPower, boolean demagA, boolean demagB,
                        boolean feedEnabled, int feedStrategy,
                        List<ItemStack> workInputs, List<ItemStack> workOutputs, int workCost,
                        List<ResourceView> resources, boolean lightEnabled, String lightSource,
                        int lightRadius, int lightInterval, int lightThreshold, int lightPlaceRange,
                        boolean feedWhitelist, List<String> feedFilter) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("linker_upgrade_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf b) {
                return new State(ByteBufCodecs.stringUtf8(32).decode(b), ByteBufCodecs.VAR_INT.decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH).decode(b),
                        ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.VAR_LONG.decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 64).decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_INT, NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 6).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.DOUBLE, 6).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_INT, NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ResourceView.CODEC, 128).decode(b),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(b), ByteBufCodecs.DOUBLE.decode(b),ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.VAR_INT.decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 3).decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 128).decode(b),
                        ByteBufCodecs.VAR_INT.decode(b),
                        ByteBufCodecs.collection(ArrayList::new, ResourceView.CODEC, 1024).decode(b),
                        ByteBufCodecs.BOOL.decode(b), ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH).decode(b),
                        ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.VAR_INT.decode(b), ByteBufCodecs.VAR_INT.decode(b),
                        ByteBufCodecs.VAR_INT.decode(b),
                        ByteBufCodecs.BOOL.decode(b),
                        ByteBufCodecs.collection(ArrayList::new,ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH),64).decode(b));
            }
            @Override public void encode(RegistryFriendlyByteBuf b, State v) {
                ByteBufCodecs.stringUtf8(32).encode(b, v.page()); ByteBufCodecs.VAR_INT.encode(b, v.flags());
                ByteBufCodecs.BOOL.encode(b, v.fluidEnabled()); ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH).encode(b, v.fluidFilter());
                ByteBufCodecs.VAR_INT.encode(b, v.xpLevel()); ByteBufCodecs.VAR_LONG.encode(b, v.networkXp());
                ByteBufCodecs.BOOL.encode(b, v.magnetEnabled()); ByteBufCodecs.BOOL.encode(b, v.magnetNbt());
                ByteBufCodecs.BOOL.encode(b, v.magnetToAe()); ByteBufCodecs.VAR_INT.encode(b, v.magnetRadius());
                ByteBufCodecs.VAR_INT.encode(b, v.magnetInterval()); ByteBufCodecs.BOOL.encode(b, v.magnetWhitelist());
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 64).encode(b, new ArrayList<>(v.magnetFilter()));
                ByteBufCodecs.BOOL.encode(b, v.smeltRefill()); ByteBufCodecs.BOOL.encode(b, v.smeltDistribute());
                ByteBufCodecs.BOOL.encode(b, v.smeltSend());
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).encode(b, new ArrayList<>(v.smeltInputs()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_INT, NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).encode(b, new ArrayList<>(v.smeltInputCounts()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH), 6).encode(b, new ArrayList<>(v.smeltHeat()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.DOUBLE, 6).encode(b, new ArrayList<>(v.smeltHeatSpeed()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_INT, NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).encode(b, new ArrayList<>(v.smeltProgress()));
                ByteBufCodecs.collection(ArrayList::new, ResourceView.CODEC, 128).encode(b, new ArrayList<>(v.smeltOutputs()));
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b,v.smeltFuel());
                ByteBufCodecs.DOUBLE.encode(b,v.smeltFuelCredit());ByteBufCodecs.BOOL.encode(b,v.smeltPower());
                ByteBufCodecs.BOOL.encode(b, v.demagA()); ByteBufCodecs.BOOL.encode(b, v.demagB());
                ByteBufCodecs.BOOL.encode(b, v.feedEnabled()); ByteBufCodecs.VAR_INT.encode(b, v.feedStrategy());
                ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 3).encode(b, new ArrayList<>(v.workInputs()));
                ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 128).encode(b, new ArrayList<>(v.workOutputs()));
                ByteBufCodecs.VAR_INT.encode(b, v.workCost());
                ByteBufCodecs.collection(ArrayList::new, ResourceView.CODEC, 1024).encode(b, new ArrayList<>(v.resources()));
                ByteBufCodecs.BOOL.encode(b, v.lightEnabled()); ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH).encode(b, v.lightSource());
                ByteBufCodecs.VAR_INT.encode(b, v.lightRadius()); ByteBufCodecs.VAR_INT.encode(b, v.lightInterval());
                ByteBufCodecs.VAR_INT.encode(b, v.lightThreshold());
                ByteBufCodecs.VAR_INT.encode(b, v.lightPlaceRange());
                ByteBufCodecs.BOOL.encode(b,v.feedWhitelist());
                ByteBufCodecs.collection(ArrayList::new,ByteBufCodecs.stringUtf8(UpgradeWire.MAX_LENGTH),64).encode(b,new ArrayList<>(v.feedFilter()));
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        public State { feedFilter=List.copyOf(feedFilter); magnetFilter = List.copyOf(magnetFilter); smeltInputs = List.copyOf(smeltInputs);
            smeltInputCounts = List.copyOf(smeltInputCounts);
            smeltHeat = List.copyOf(smeltHeat); smeltProgress = List.copyOf(smeltProgress);
            smeltOutputs = List.copyOf(smeltOutputs);
            smeltFuel=smeltFuel.copy();
            workInputs = workInputs.stream().map(ItemStack::copy).toList();
            workOutputs = workOutputs.stream().map(ItemStack::copy).toList();
            resources = List.copyOf(resources); }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void sendState(ServerPlayer player, String page) {
        if(page.equals("acceleration")){
            var h=NetworkLinkerAccess.first(player);if(h==null)return;
            var data=NetworkLinkerUpgradeRuntime.get(player,h.stack());
            if(!data.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION))return;
            PacketDistributor.sendToPlayer(player,new TerminalFeaturePayloads.Reply("acceleration",
                    dev.recursivecraft.runtime.ExperienceAccelerationService.act(player,h,data,"open",0)));return;
        }
        if(page.equals("tools")){dev.recursivecraft.runtime.ToolManagementService.request(player,"open","",0);return;}
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (handle == null) return;
        NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        if(page.equals("mining")&&!data.has(NetworkLinkerUpgradeData.Upgrade.MINING))return;
        if(page.equals("projection")&&!data.has(NetworkLinkerUpgradeData.Upgrade.PROJECTION))return;
        var network = AeNetworkLink.resolve(player.server, handle.stack()).orElse(null);
        // Every upgrade now uses AE2's native repository. Shipping a second
        // inventory snapshot here was both redundant and expensive on large grids.
        List<ResourceView> resources = List.of();
        long networkXp = network == null || !page.equals("experience") ? 0 : ExperienceFluidCompat.storedPoints(network.grid());
        List<ResourceView> outputs = data.smeltOutputs().entrySet().stream().map(entry -> {
            CraftResource resource = CraftResource.parse(entry.getKey());
            return new ResourceView(entry.getKey(), resource == null ? entry.getKey() : name(player, resource), entry.getValue());
        }).sorted(Comparator.comparing(ResourceView::name)).limit(NetworkLinkerUpgradeData.SMELT_SLOT_COUNT).toList();
        PortableWorkstationSessionService.View work = network != null
                && (page.equals("anvil") || page.equals("smithing") || page.equals("stonecutting"))
                ? PortableWorkstationSessionService.view(player, network.grid(), page)
                : new PortableWorkstationSessionService.View(List.of(), List.of(), 0);
        var state = new State(page, data.flags(), data.fluidEnabled(),
                data.fluidFilter(), data.xpLevel(), networkXp, data.magnetEnabled(), data.magnetNbt(),
                data.magnetToAe(), data.magnetRadius(), data.magnetInterval(), data.magnetWhitelist(),
                data.magnetFilter(), data.smeltRefill(), data.smeltDistribute(), data.smeltSend(),
                data.smeltInputs(), java.util.Arrays.stream(data.smeltInputCounts()).boxed().toList(), data.smeltHeat(),
                data.smeltHeat().stream().map(wire->NetworkLinkerUpgradeService.heatBonus(CraftResource.parse(wire),player.level())).toList(),
                java.util.Arrays.stream(data.smeltProgress()).boxed().toList(),
                outputs, data.smeltFuel(player.registryAccess()),data.smeltFuelCredit(),data.smeltPower(), data.hasDemagA(), data.hasDemagB(), data.feedEnabled(),
                data.feedStrategy().ordinal(), work.inputs(), work.outputs(), work.levelCost(), resources, data.lightEnabled(), data.lightSource(),
                data.lightRadius(), data.lightInterval(), data.lightThreshold(), data.lightPlaceRange(),
                data.feedWhitelist(), data.feedFilter());
        // Preflight locally: an older oversized component remains on the carrier instead
        // of throwing in the connection encoder. NeoForge splits valid large payloads.
        var buffer = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), player.registryAccess());
        try {
            State.CODEC.encode(buffer, state);
            if (buffer.readableBytes() > UpgradeWire.MAX_STATE_BYTES) throw new IllegalArgumentException("Upgrade state exceeds transfer budget");
        } catch (RuntimeException invalid) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Cannot synchronize upgrade state; carrier data retained", invalid);
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("升级数据过大或无法同步，原始物品数据已保留，请联系管理员核对。"), true);
            return;
        } finally { buffer.release(); }
        PacketDistributor.sendToPlayer(player, state);
        if (data.transfers().frozen()) dev.recursivecraft.runtime.UpgradeAssetTransfers.notice(player);
        if (page.equals("feeding")) dev.recursivecraft.runtime.FeedingService.sync(player, data);
    }

    private static List<ResourceView> resources(ServerPlayer player, appeng.api.networking.IGrid grid, String page) {
        List<ResourceView> result = new ArrayList<>();
        for (Map.Entry<CraftResource, Long> entry : AeStorageAccess.snapshotResources(grid).entrySet()) {
            CraftResource resource = entry.getKey();
            if (!allowed(player, resource, page)) continue;
            result.add(new ResourceView(resource.wire(), name(player, resource), entry.getValue()));
        }
        result.sort(Comparator.comparing(ResourceView::name).thenComparing(ResourceView::resource));
        return List.copyOf(result);
    }

    private static boolean acceptWire(ServerPlayer player, String wire) {
        if (UpgradeWire.accepts(wire)) return true;
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("物品组件数据超过升级传输上限，未移动或修改物品。"), true);
        return false;
    }

    private static boolean allowed(ServerPlayer player, CraftResource resource, String page) {
        return switch (page) {
            case "fluid" -> resource.kind() != CraftResource.Kind.ITEM;
            case "experience" -> resource.kind() == CraftResource.Kind.FLUID
                    && ExperienceFluidCompat.isExperience(BuiltInRegistries.FLUID.get(resource.id()));
            case "smelting" -> resource.kind() == CraftResource.Kind.ITEM &&
                    (isHeatItem(resource.id()) || player.serverLevel().getRecipeManager().getRecipeFor(
                            RecipeType.SMELTING, new SingleRecipeInput(resource.itemStack(player.registryAccess())),
                            player.serverLevel()).isPresent());
            case "anvil" -> resource.kind() == CraftResource.Kind.ITEM
                    && usefulForAnvil(resource.itemStack(player.registryAccess()));
            case "smithing" -> resource.kind() == CraftResource.Kind.ITEM
                    && player.serverLevel().getRecipeManager().getAllRecipesFor(RecipeType.SMITHING).stream()
                    .flatMap(recipe -> recipe.value().getIngredients().stream())
                    .anyMatch(ingredient -> ingredient.test(resource.itemStack(player.registryAccess())));
            case "stonecutting" -> resource.kind() == CraftResource.Kind.ITEM
                    && player.serverLevel().getRecipeManager().getRecipeFor(RecipeType.STONECUTTING,
                    new SingleRecipeInput(resource.itemStack(player.registryAccess())), player.serverLevel()).isPresent();
            case "magnet" -> resource.kind() == CraftResource.Kind.ITEM;
            case "feeding" -> resource.kind() == CraftResource.Kind.ITEM
                    && resource.itemStack(player.registryAccess()).has(
                    net.minecraft.core.component.DataComponents.FOOD);
            default -> false;
        };
    }

    private static boolean isHeatItem(ResourceLocation id) {
        return dev.recursivecraft.content.SmeltingHeat.tier(BuiltInRegistries.ITEM.get(id).getDefaultInstance()) > 0;
    }

    private static boolean usefulForAnvil(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.isDamageableItem() || stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)
                || stack.has(net.minecraft.core.component.DataComponents.ENCHANTMENTS)
                || stack.has(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS)) return true;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("ingot") || path.contains("gem") || path.contains("diamond")
                || path.contains("netherite") || path.contains("repair");
    }

    private static String name(ServerPlayer player, CraftResource resource) {
        if (resource.kind() == CraftResource.Kind.ITEM) {
            ItemStack stack = resource.itemStack(player.registryAccess());
            return stack.isEmpty() ? resource.id().toString() : stack.getHoverName().getString();
        }
        if (resource.kind() == CraftResource.Kind.FLUID) {
            var fluid = BuiltInRegistries.FLUID.get(resource.id());
            return fluid == null ? resource.id().toString() : fluid.getFluidType().getDescription().getString();
        }
        return resource.id().toString();
    }

    private static void applyMagnet(NetworkLinkerUpgradeData data, String serialized) {
        String[] values = serialized.split("\\|", 7);
        if (values.length < 7) return;
        int radius; int interval;
        try { radius = Integer.parseInt(values[3]); interval = Integer.parseInt(values[4]); }
        catch (NumberFormatException ignored) { return; }
        List<String> filter = values[6].isBlank() ? List.of() : List.of(values[6].split(","));
        data.setMagnet(Boolean.parseBoolean(values[0]), Boolean.parseBoolean(values[1]),
                Boolean.parseBoolean(values[2]), radius, interval, Boolean.parseBoolean(values[5]), filter);
    }

    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value); }
        catch (NumberFormatException ignored) { return fallback; }
    }
}
