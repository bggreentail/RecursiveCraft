package dev.recursivecraft.network;

import dev.recursivecraft.content.ChunkMinerBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 区块采矿机「方块过滤」列表——客户端只说「哪台机器、哪个方块」，服务端按需增删。
 *
 * <p>过滤项是搜索点选出来的**虚拟标记**（不消耗玩家物品），所以它**不进 `Menu` 的槽位**：
 * 一旦做成槽位，玩家就能把标记取走 → 凭空刷物品。界面改为只读列表，状态用
 * {@link FilterState} 单向下发（服务端权威），增删走 {@link AddFilter} / {@link RemoveFilter}。
 * 权限、距离、是否可作过滤全部在服务端复核（见 {@link ChunkMinerBlockEntity}）。
 */
public final class ChunkMinerPayloads {
    private ChunkMinerPayloads() { }

    /** 一帧读数里最多带几组产出缓存（界面一屏 9×2 = 18 格，多带几屏留给滚动）。 */
    public static final int MAX_BUFFER_ENTRIES = 64;
    /** 与菜单 {@code stillValid} 一致的交互距离（8 格）。 */
    private static final double REACH_SQR = 64.0;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /** 客户端打开界面时拉一次过滤列表。 */
    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("chunk_miner_filter_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);

        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) <= REACH_SQR) send(player, pos);
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 客户端 → 服务端：拉一帧**读数**（能量 + 产出缓存）。
     *
     * <p>为什么这几项不走 {@code ContainerData}：菜单同步用的
     * {@code ClientboundContainerSetDataPacket} 把数值写成 <b>short</b>，FE 缓存默认就是两千万、
     * AE 网络存量更是可以上十亿，塞进去会直接截断成负数。所以大数值和产出清单改走自定义包，
     * 客户端界面存活期间每 10 刻拉一次，关掉页面就自然停流。
     */
    public record Probe(long position) implements CustomPacketPayload {
        public static final Type<Probe> TYPE = new Type<>(id("chunk_miner_probe"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Probe> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Probe::position, Probe::new);

        public static void handle(Probe payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                sendReadout(player, pos);
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record AddFilter(long position, String itemId) implements CustomPacketPayload {
        public static final Type<AddFilter> TYPE = new Type<>(id("chunk_miner_add_filter"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AddFilter> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, AddFilter::position,
                        ByteBufCodecs.stringUtf8(128), AddFilter::itemId,
                        AddFilter::new);

        public static void handle(AddFilter payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner) {
                    ItemStack offered = resolveItem(payload.itemId());
                    miner.addFilterBlock(player, offered);
                    send(player, pos);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RemoveFilter(long position, String itemId) implements CustomPacketPayload {
        public static final Type<RemoveFilter> TYPE = new Type<>(id("chunk_miner_remove_filter"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RemoveFilter> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, RemoveFilter::position,
                        ByteBufCodecs.stringUtf8(128), RemoveFilter::itemId,
                        RemoveFilter::new);

        public static void handle(RemoveFilter payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner) {
                    miner.removeFilterBlock(player, resolveItem(payload.itemId()));
                    send(player, pos);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 输出槽的取物手势 —— **照原版槽位那一套**（左键整组 / 右键一半 / Shift = 快捷转移）。
     */
    public enum TakeMode {
        /** 左键：整组上光标。 */
        PICKUP,
        /** 右键：一半上光标（原版是 {@code (n+1)/2}）。 */
        PICKUP_HALF,
        /** Shift + 左键/右键：原版的「快捷转移」，整组直接进背包（装不下掉在脚边）。 */
        QUICK_MOVE
    }

    /**
     * 客户端 → 服务端：从「待回传产物」里取一组。
     *
     * <p>{@code index} 是缓存顺序的下标（与 {@link ChunkMinerBlockEntity#outputSnapshot} 一致）。
     * 服务端复核距离后按 {@link TakeMode} 分派：前两种进 {@code menu.setCarried}
     * （玩家再自己点物品栏放下），第三种走快捷转移。取完回一帧，列表与读数立刻刷新。
     */
    public record TakeOutput(long position, int index, TakeMode mode) implements CustomPacketPayload {
        public static final Type<TakeOutput> TYPE = new Type<>(id("chunk_miner_take_output"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TakeOutput> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, TakeOutput::position,
                        ByteBufCodecs.VAR_INT, TakeOutput::index,
                        ByteBufCodecs.VAR_INT.map(
                                ordinal -> TakeMode.values()[Math.floorMod(ordinal, TakeMode.values().length)],
                                TakeMode::ordinal),
                        TakeOutput::mode,
                        TakeOutput::new);

        public static void handle(TakeOutput payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner) {
                    if (payload.mode() == TakeMode.QUICK_MOVE) {
                        miner.quickMoveBufferedOutput(player, payload.index());
                    } else {
                        miner.pickUpBufferedOutput(player, payload.index(),
                                payload.mode() == TakeMode.PICKUP_HALF);
                    }
                    send(player, pos);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static ItemStack resolveItem(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        return id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    /** 服务端 → 客户端：过滤列表当前内容（只读）。 */
    public record FilterState(long position, List<String> items) implements CustomPacketPayload {
        public static final Type<FilterState> TYPE = new Type<>(id("chunk_miner_filter_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FilterState> CODEC = new StreamCodec<>() {
            @Override public FilterState decode(RegistryFriendlyByteBuf buffer) {
                return new FilterState(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(128), 64).decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, FilterState value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.collection(
                        ArrayList::new, ByteBufCodecs.stringUtf8(128), 64)
                        .encode(buffer, new ArrayList<>(value.items()));
            }
        };

        public static volatile Consumer<FilterState> CLIENT_HANDLER = ignored -> { };

        public FilterState { items = List.copyOf(items); }

        public static void handle(FilterState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 服务端 → 客户端：一帧读数（能量 + 产出缓存）。
     *
     * <p>产出缓存的每条写成 {@code id=数量}，和自动种植站的 {@code cacheSnapshot} 同一套写
     * ——界面拿它铺「待回传产物」那一栏的格子。
     */
    public record Readout(
            long position,
            int feStored,
            int feCapacity,
            int aeStored,
            int aeCapacity,
            int bufferedItems,
            List<String> buffer) implements CustomPacketPayload {
        public static final Type<Readout> TYPE = new Type<>(id("chunk_miner_readout"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Readout> CODEC = new StreamCodec<>() {
            @Override public Readout decode(RegistryFriendlyByteBuf buffer) {
                return new Readout(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96),
                                MAX_BUFFER_ENTRIES).decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, Readout value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.VAR_INT.encode(buffer, value.feStored());
                ByteBufCodecs.VAR_INT.encode(buffer, value.feCapacity());
                ByteBufCodecs.VAR_INT.encode(buffer, value.aeStored());
                ByteBufCodecs.VAR_INT.encode(buffer, value.aeCapacity());
                ByteBufCodecs.VAR_INT.encode(buffer, value.bufferedItems());
                ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96), MAX_BUFFER_ENTRIES)
                        .encode(buffer, new ArrayList<>(value.buffer()));
            }
        };

        public static volatile Consumer<Readout> CLIENT_HANDLER = ignored -> { };

        public Readout { buffer = List.copyOf(buffer); }

        public static void handle(Readout payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner)) return;
        List<String> items = new ArrayList<>();
        for (ItemStack stack : miner.filterStacks()) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (id != null) items.add(id.toString());
        }
        PacketDistributor.sendToPlayer(player, new FilterState(pos.asLong(), items));
        sendReadout(player, pos);
    }

    /** 只发读数那一帧（过滤列表没变时用，见 {@link Probe}）。 */
    public static void sendReadout(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos) instanceof ChunkMinerBlockEntity miner)) return;
        PacketDistributor.sendToPlayer(player, new Readout(
                pos.asLong(),
                miner.energyStorage().getEnergyStored(),
                miner.energyStorage().getMaxEnergyStored(),
                miner.aeStored(),
                miner.aeCapacity(),
                miner.bufferedItemCount(),
                miner.outputSnapshot(MAX_BUFFER_ENTRIES)));
    }
}
