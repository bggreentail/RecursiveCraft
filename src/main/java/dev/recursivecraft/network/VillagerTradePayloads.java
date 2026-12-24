package dev.recursivecraft.network;

import dev.recursivecraft.content.VillagerTradeStationBlockEntity;
import appeng.api.stacks.AEItemKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class VillagerTradePayloads {
    private VillagerTradePayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record TradeView(
            String villagerId, int offerIndex, String villagerName, String profession,
            int level, ItemStack baseCostA, ItemStack costA, ItemStack costB, ItemStack output,
            int suppliers, long costAStock, long costBStock, long outputStock,
            int specialPriceDiff, int demand, int reputation, int heroLevel) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TradeView> CODEC = new StreamCodec<>() {
            @Override public TradeView decode(RegistryFriendlyByteBuf buffer) {
                return new TradeView(
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ItemStack.STREAM_CODEC.decode(buffer),
                        ItemStack.STREAM_CODEC.decode(buffer),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                        ItemStack.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, TradeView value) {
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.villagerId());
                ByteBufCodecs.VAR_INT.encode(buffer, value.offerIndex());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.villagerName());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.profession());
                ByteBufCodecs.VAR_INT.encode(buffer, value.level());
                ItemStack.STREAM_CODEC.encode(buffer, value.baseCostA());
                ItemStack.STREAM_CODEC.encode(buffer, value.costA());
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.costB());
                ItemStack.STREAM_CODEC.encode(buffer, value.output());
                ByteBufCodecs.VAR_INT.encode(buffer, value.suppliers());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.costAStock());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.costBStock());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.outputStock());
                ByteBufCodecs.VAR_INT.encode(buffer, value.specialPriceDiff());
                ByteBufCodecs.VAR_INT.encode(buffer, value.demand());
                ByteBufCodecs.VAR_INT.encode(buffer, value.reputation());
                ByteBufCodecs.VAR_INT.encode(buffer, value.heroLevel());
            }
        };

        public TradeView {
            baseCostA = baseCostA.copy();
            costA = costA.copy();
            costB = costB.copy();
            output = output.copy();
        }
    }

    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("request_villager_trades"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);
        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) send(player, payload.position());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Refresh(long position) implements CustomPacketPayload {
        public static final Type<Refresh> TYPE = new Type<>(id("refresh_villager_trades"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Refresh> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Refresh::position, Refresh::new);
        public static void handle(Refresh payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0
                        || !(player.level().getBlockEntity(pos)
                        instanceof VillagerTradeStationBlockEntity station)) return;
                boolean accepted = station.forceRefresh(player);
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        accepted ? "message.recursivecraft.trade_refresh_started"
                                : "message.recursivecraft.trade_refresh_failed"), true);
                send(player, payload.position());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Purchase(
            long position, int revision, String villagerId, int offerIndex, int amount)
            implements CustomPacketPayload {
        public static final Type<Purchase> TYPE = new Type<>(id("purchase_villager_trade"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Purchase> CODEC = new StreamCodec<>() {
            @Override public Purchase decode(RegistryFriendlyByteBuf buffer) {
                return new Purchase(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, Purchase value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.VAR_INT.encode(buffer, value.revision());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.villagerId());
                ByteBufCodecs.VAR_INT.encode(buffer, value.offerIndex());
                ByteBufCodecs.VAR_INT.encode(buffer, value.amount());
            }
        };
        public static void handle(Purchase payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (!(player.level().getBlockEntity(pos)
                        instanceof VillagerTradeStationBlockEntity station)) return;
                var outcome = station.trade(player, payload.revision(), payload.villagerId(),
                        payload.offerIndex(), payload.amount());
                net.minecraft.network.chat.Component message;
                if (outcome.success() && outcome.error().isBlank()) {
                    message = net.minecraft.network.chat.Component.translatable(
                            "message.recursivecraft.villager_trade.success",
                            outcome.completed(), outcome.output().getHoverName(), outcome.outputCount());
                } else if (outcome.success()) {
                    message = net.minecraft.network.chat.Component.translatable(
                            "message.recursivecraft.villager_trade.partial",
                            outcome.completed(), outcome.output().getHoverName(), outcome.outputCount(),
                            net.minecraft.network.chat.Component.translatable(
                                    "message.recursivecraft.villager_trade." + outcome.error()));
                } else {
                    message = net.minecraft.network.chat.Component.translatable(
                            "message.recursivecraft.villager_trade." + outcome.error());
                }
                player.displayClientMessage(message, true);
                PacketDistributor.sendToPlayer(player, new Result(
                        payload.position(), outcome.success(), outcome.completed(), outcome.error(),
                        outcome.output(), outcome.outputCount()));
                send(player, payload.position());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Result(
            long position, boolean success, int completed, String error,
            ItemStack output, long outputCount) implements CustomPacketPayload {
        public static final Type<Result> TYPE = new Type<>(id("villager_trade_result"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = new StreamCodec<>() {
            @Override public Result decode(RegistryFriendlyByteBuf buffer) {
                return new Result(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, Result value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.BOOL.encode(buffer, value.success());
                ByteBufCodecs.VAR_INT.encode(buffer, value.completed());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.error());
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.output());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.outputCount());
            }
        };
        public static volatile Consumer<Result> CLIENT_HANDLER = ignored -> { };
        public Result {
            error = error == null ? "" : error;
            output = output.copy();
        }
        public static void handle(Result payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(
            long position, boolean dependency, boolean online, boolean indexing,
            boolean truncated, int revision, int indexedVillagers, List<TradeView> trades)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("villager_trade_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf buffer) {
                return new State(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, TradeView.CODEC, 4096).decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.BOOL.encode(buffer, value.dependency());
                ByteBufCodecs.BOOL.encode(buffer, value.online());
                ByteBufCodecs.BOOL.encode(buffer, value.indexing());
                ByteBufCodecs.BOOL.encode(buffer, value.truncated());
                ByteBufCodecs.VAR_INT.encode(buffer, value.revision());
                ByteBufCodecs.VAR_INT.encode(buffer, value.indexedVillagers());
                ByteBufCodecs.collection(ArrayList::new, TradeView.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.trades()));
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        public State { trades = List.copyOf(trades); }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void send(ServerPlayer player, long packedPosition) {
        BlockPos pos = BlockPos.of(packedPosition);
        if (player.distanceToSqr(pos.getCenter()) > 64.0
                || !(player.level().getBlockEntity(pos)
                        instanceof VillagerTradeStationBlockEntity station)) return;
        Map<AEItemKey, Long> inventory = station.itemInventorySnapshot();
        List<TradeView> trades = station.pricedTradeEntries(player).stream().limit(4096).map(priced -> {
            var entry = priced.entry();
            var offer = priced.offer();
            return new TradeView(
                    entry.villagerId(), entry.offerIndex(), entry.villagerName(), entry.profession(),
                    entry.level(), offer.getBaseCostA(), offer.getCostA(), offer.getCostB(),
                    offer.assemble(), entry.suppliers(),
                    stock(inventory, offer.getItemCostA()),
                    offer.getItemCostB().map(cost -> stock(inventory, cost)).orElse(0L),
                    stock(inventory, offer.assemble()), offer.getSpecialPriceDiff(),
                    offer.getDemand(), priced.reputation(), priced.heroLevel());
        }).toList();
        PacketDistributor.sendToPlayer(player, new State(
                packedPosition, station.dependencyAvailable(), station.isNetworkOnline(),
                station.indexing(), station.truncated(), station.revision(),
                station.indexedVillagers(), trades));
    }

    private static long stock(Map<AEItemKey, Long> inventory, ItemCost cost) {
        long result = 0;
        for (Map.Entry<AEItemKey, Long> entry : inventory.entrySet()) {
            if (!cost.test(entry.getKey().toStack())) continue;
            result = saturatedAdd(result, entry.getValue());
        }
        return result;
    }

    private static long stock(Map<AEItemKey, Long> inventory, ItemStack stack) {
        AEItemKey key = AEItemKey.of(stack);
        return key == null ? 0L : Math.max(0L, inventory.getOrDefault(key, 0L));
    }

    private static long saturatedAdd(long left, long right) {
        return right > Long.MAX_VALUE - left ? Long.MAX_VALUE : left + Math.max(0L, right);
    }
}
