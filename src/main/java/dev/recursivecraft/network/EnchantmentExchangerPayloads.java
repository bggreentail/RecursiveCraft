package dev.recursivecraft.network;

import dev.recursivecraft.content.EnchantmentExchangerBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class EnchantmentExchangerPayloads {
    private EnchantmentExchangerPayloads() { }
    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("request_enchantment_exchanger"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);
        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> withMachine(context, payload.position(),
                    (player, exchanger) -> send(player, exchanger.getBlockPos())));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Store(long position, ItemStack stack) implements CustomPacketPayload {
        public static final Type<Store> TYPE = new Type<>(id("store_enchantment"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Store> CODEC = new StreamCodec<>() {
            @Override public Store decode(RegistryFriendlyByteBuf buffer) {
                return new Store(ByteBufCodecs.VAR_LONG.decode(buffer), ItemStack.STREAM_CODEC.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, Store value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ItemStack.STREAM_CODEC.encode(buffer, value.stack());
            }
        };
        public Store { stack = stack.copyWithCount(1); }
        public static void handle(Store payload, IPayloadContext context) {
            context.enqueueWork(() -> withMachine(context, payload.position(), (player, exchanger) -> {
                boolean success = exchanger.storeFromAe(player, payload.stack());
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(success
                        ? "message.recursivecraft.enchantment_stored"
                        : "error.recursivecraft.enchantment_store_failed"), true);
                send(player, exchanger.getBlockPos());
            }));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record StripAll(long position) implements CustomPacketPayload {
        public static final Type<StripAll> TYPE = new Type<>(id("strip_all_enchantments"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StripAll> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, StripAll::position, StripAll::new);
        public static void handle(StripAll payload, IPayloadContext context) {
            context.enqueueWork(() -> withMachine(context, payload.position(), (player, exchanger) -> {
                int stripped = exchanger.stripAllFromAe(player);
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        stripped > 0
                                ? "message.recursivecraft.enchantment_all_stripped"
                                : "error.recursivecraft.enchantment_store_failed",
                        stripped), true);
                send(player, exchanger.getBlockPos());
            }));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record LevelChange(String enchantment, int level) {
        public static final StreamCodec<RegistryFriendlyByteBuf, LevelChange> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(128), LevelChange::enchantment,
                        ByteBufCodecs.VAR_INT, LevelChange::level,
                        LevelChange::new);
    }

    public record ApplyBatch(long position, List<LevelChange> changes)
            implements CustomPacketPayload {
        public static final Type<ApplyBatch> TYPE = new Type<>(id("apply_enchantment_batch"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ApplyBatch> CODEC = new StreamCodec<>() {
            @Override public ApplyBatch decode(RegistryFriendlyByteBuf buffer) {
                return new ApplyBatch(ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, LevelChange.CODEC, 1024)
                                .decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, ApplyBatch value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.collection(ArrayList::new, LevelChange.CODEC, 1024)
                        .encode(buffer, new ArrayList<>(value.changes()));
            }
        };
        public ApplyBatch { changes = List.copyOf(changes); }
        public static void handle(ApplyBatch payload, IPayloadContext context) {
            context.enqueueWork(() -> withMachine(context, payload.position(), (player, exchanger) -> {
                List<EnchantmentExchangerBlockEntity.LevelChange> changes = new ArrayList<>();
                boolean valid = !payload.changes().isEmpty();
                for (LevelChange change : payload.changes()) {
                    ResourceLocation enchantment = ResourceLocation.tryParse(change.enchantment());
                    if (enchantment == null) {
                        valid = false;
                        break;
                    }
                    changes.add(new EnchantmentExchangerBlockEntity.LevelChange(
                            enchantment, change.level()));
                }
                boolean success = valid && exchanger.applyLevels(player, changes);
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(success
                        ? "message.recursivecraft.enchantment_applied"
                        : "error.recursivecraft.enchantment_apply_failed"), true);
                send(player, exchanger.getBlockPos());
            }));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record CandidateView(
            ItemStack stack, long amount, long points, long xpCost,
            boolean stripsEquipment, String searchText) {
        public static final StreamCodec<RegistryFriendlyByteBuf, CandidateView> CODEC = new StreamCodec<>() {
            @Override public CandidateView decode(RegistryFriendlyByteBuf buffer) {
                return new CandidateView(ItemStack.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.stringUtf8(8192).decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, CandidateView value) {
                ItemStack.STREAM_CODEC.encode(buffer, value.stack());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.amount());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.points());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.xpCost());
                ByteBufCodecs.BOOL.encode(buffer, value.stripsEquipment());
                ByteBufCodecs.stringUtf8(8192).encode(buffer, value.searchText());
            }
        };
        public CandidateView { stack = stack.copyWithCount(1); }
        static CandidateView of(EnchantmentExchangerBlockEntity.Candidate value) {
            return new CandidateView(value.stack(), value.amount(), value.points(),
                    value.xpCost(), value.stripsEquipment(), value.searchText());
        }
    }

    public record EnchantView(
            String id, String name, long storedPoints, int currentLevel,
            int maxLevel, boolean supported, boolean compatible) {
        public static final StreamCodec<RegistryFriendlyByteBuf, EnchantView> CODEC = new StreamCodec<>() {
            @Override public EnchantView decode(RegistryFriendlyByteBuf buffer) {
                return new EnchantView(ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, EnchantView value) {
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.id());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.name());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.storedPoints());
                ByteBufCodecs.VAR_INT.encode(buffer, value.currentLevel());
                ByteBufCodecs.VAR_INT.encode(buffer, value.maxLevel());
                ByteBufCodecs.BOOL.encode(buffer, value.supported());
                ByteBufCodecs.BOOL.encode(buffer, value.compatible());
            }
        };
        static EnchantView of(EnchantmentExchangerBlockEntity.EnchantEntry value) {
            return new EnchantView(value.id().toString(), value.name(), value.storedPoints(),
                    value.currentLevel(), value.maxLevel(), value.supported(), value.compatible());
        }
    }

    public record State(long position, boolean online, long aeExperience, long playerExperience,
                        List<CandidateView> candidates, List<EnchantView> enchantments)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("enchantment_exchanger_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf buffer) {
                return new State(ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, CandidateView.CODEC, 256).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, EnchantView.CODEC, 1024).decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.BOOL.encode(buffer, value.online());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.aeExperience());
                ByteBufCodecs.VAR_LONG.encode(buffer, value.playerExperience());
                ByteBufCodecs.collection(ArrayList::new, CandidateView.CODEC, 256)
                        .encode(buffer, new ArrayList<>(value.candidates()));
                ByteBufCodecs.collection(ArrayList::new, EnchantView.CODEC, 1024)
                        .encode(buffer, new ArrayList<>(value.enchantments()));
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        public State { candidates = List.copyOf(candidates); enchantments = List.copyOf(enchantments); }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos)
                instanceof EnchantmentExchangerBlockEntity exchanger)) return;
        List<CandidateView> candidates = exchanger.candidates(player).stream()
                .map(CandidateView::of).toList();
        List<EnchantView> enchantments = exchanger.enchantments(player).stream()
                .map(EnchantView::of).toList();
        PacketDistributor.sendToPlayer(player, new State(pos.asLong(),
                exchanger.networkOnline(player), exchanger.aeExperience(player),
                exchanger.playerExperience(player),
                candidates, enchantments));
    }

    private static void withMachine(
            IPayloadContext context, long packed,
            java.util.function.BiConsumer<ServerPlayer, EnchantmentExchangerBlockEntity> action) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        BlockPos pos = BlockPos.of(packed);
        if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
        if (player.level().getBlockEntity(pos)
                instanceof EnchantmentExchangerBlockEntity exchanger) action.accept(player, exchanger);
    }
}
