package dev.recursivecraft.network;

import dev.recursivecraft.runtime.RegionService;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class RegionPayloads {
    private RegionPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /**
     * 客户端 → 服务端：确定一个选区。
     *
     * <p>组件名是 {@code kind} 而不是 {@code type}：record 会生成 {@code type()} 访问器，
     * 与 {@link CustomPacketPayload#type()} 撞名（编译期直接报「Type 无法转换为 int」）。
     */
    public record Confirm(int kind, BlockPos a, BlockPos b) implements CustomPacketPayload {
        public static final Type<Confirm> TYPE = new Type<>(id("region_confirm"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Confirm> CODEC = new StreamCodec<>() {
            @Override public Confirm decode(RegistryFriendlyByteBuf buffer) {
                return new Confirm(ByteBufCodecs.VAR_INT.decode(buffer),
                        BlockPos.STREAM_CODEC.decode(buffer), BlockPos.STREAM_CODEC.decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, Confirm value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.kind());
                BlockPos.STREAM_CODEC.encode(buffer, value.a());
                BlockPos.STREAM_CODEC.encode(buffer, value.b());
            }
        };

        public static void handle(Confirm payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                RegionService.RegionType type = RegionService.RegionType.byOrdinal(payload.kind());
                boolean ok = RegionService.add(player, type, payload.a(), payload.b());
                if (ok) {
                    RegionService.sync(player);
                    Feedback.send(player, Component.translatable(
                            "message.recursivecraft.region_added",
                            type.label(), RegionService.at(payload.a()), RegionService.at(payload.b())),
                            false);
                } else {
                    Feedback.send(player, Component.translatable(
                            "error.recursivecraft.region_rejected"), true);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 客户端 → 服务端：删掉第 {@code index} 个选区（下标按 {@link State} 的下发顺序）。 */
    public record Delete(int index) implements CustomPacketPayload {
        public static final Type<Delete> TYPE = new Type<>(id("region_delete"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Delete> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_INT, Delete::index, Delete::new);

        public static void handle(Delete payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                boolean ok = RegionService.remove(player, payload.index());
                RegionService.sync(player);
                Feedback.send(player, Component.translatable(ok
                        ? "message.recursivecraft.region_deleted"
                        : "error.recursivecraft.region_missing"), !ok);
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 客户端 → 服务端：把第 {@code index} 条的 {@code face} 面外扩 / 内收 {@code delta} 格。
     *
     * <p>这是「站在选区里，Shift + 滚轮」那条手势的发包口（滚上 = {@code +1}、滚下 = {@code -1}）：
     * 客户端只算「面」和方向，**改不改得动由服务端说了算** —— 复核不过就回一条失败提示，数据不动。
     */
    public record Resize(int index, int face, int delta) implements CustomPacketPayload {
        public static final Type<Resize> TYPE = new Type<>(id("region_resize"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Resize> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, Resize::index,
                        ByteBufCodecs.VAR_INT, Resize::face,
                        ByteBufCodecs.VAR_INT, Resize::delta,
                        Resize::new);

        public static void handle(Resize payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                // 面用序号传（Direction 的六向；两端同一个版本，和 RegionType 一样按序号解析）
                Direction[] faces = Direction.values();
                Direction face = faces[Math.floorMod(payload.face(), faces.length)];
                int delta = Integer.signum(payload.delta()) * (Math.abs(payload.delta()) == 16 ? 16 : 1);
                if (delta == 0 || !RegionService.resize(player, payload.index(), face, delta)) {
                    Feedback.send(player,
                            Component.translatable("error.recursivecraft.region_resize_rejected"),
                            true);
                    return;
                }
                RegionService.sync(player);
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 服务端 → 客户端：全量选区。 */
    public record State(List<Entry> regions) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("region_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf buffer) {
                int count = ByteBufCodecs.VAR_INT.decode(buffer);
                if(count<0 || count>buffer.readableBytes()/21 || count>RegionService.MAX_REGIONS) throw new IllegalArgumentException("Invalid region count");
                List<Entry> list = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    list.add(new Entry(
                            ByteBufCodecs.VAR_INT.decode(buffer),
                            ByteBufCodecs.stringUtf8(128).decode(buffer),
                            BlockPos.STREAM_CODEC.decode(buffer),
                            BlockPos.STREAM_CODEC.decode(buffer),
                            ByteBufCodecs.VAR_INT.decode(buffer),
                            ByteBufCodecs.stringUtf8(64).decode(buffer),
                            ByteBufCodecs.BOOL.decode(buffer)));
                }
                return new State(list);
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.regions().size());
                for (Entry entry : value.regions()) {
                    ByteBufCodecs.VAR_INT.encode(buffer, entry.type());
                    ByteBufCodecs.stringUtf8(128).encode(buffer, entry.dimension());
                    BlockPos.STREAM_CODEC.encode(buffer, entry.a());
                    BlockPos.STREAM_CODEC.encode(buffer, entry.b());
                    ByteBufCodecs.VAR_INT.encode(buffer, entry.source());
                    ByteBufCodecs.stringUtf8(64).encode(buffer, entry.name());
                    ByteBufCodecs.BOOL.encode(buffer, entry.enabled());
                }
            }
        };

        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };

        public State { regions = List.copyOf(regions); }

        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 服务端 → 客户端：一条结果提示（屏幕下方那条提示条）。 */
    public record Feedback(String text, boolean failed) implements CustomPacketPayload {
        public static final Type<Feedback> TYPE = new Type<>(id("region_feedback"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Feedback> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(512), Feedback::text,
                        ByteBufCodecs.BOOL, Feedback::failed,
                        Feedback::new);

        public static volatile Consumer<Feedback> CLIENT_HANDLER = ignored -> { };

        public static void send(ServerPlayer player, Component message, boolean failed) {
            PacketDistributor.sendToPlayer(player,
                    new Feedback(message.getString(), failed));
        }

        public static void handle(Feedback payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Entry(int type, String dimension, BlockPos a, BlockPos b, int source, String name,
                        boolean enabled) {
    }

    /**
     * 服务端 → 客户端：**磁铁禁区**（网络链接器升级里的「消磁区域」）全量。
     *
     * <p>和 {@link State} 分开走：那份设置属于玩家手里的升级数据，生命周期与本模组的
     * 玩家级选区不同（改一次发一次，不做增删包）。颜色由 {@code RegionType.MAGNET} 决定（粉红）。
     */
    public record MagnetState(List<Entry> regions) implements CustomPacketPayload {
        public static final Type<MagnetState> TYPE = new Type<>(id("region_magnet_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MagnetState> CODEC =
                entryListCodec().map(MagnetState::new, MagnetState::regions);

        public static volatile Consumer<MagnetState> CLIENT_HANDLER = ignored -> { };

        public MagnetState { regions = List.copyOf(regions); }

        public static void handle(MagnetState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 两个 State 类共用的「一串 Entry」编解码。 */
    private static StreamCodec<RegistryFriendlyByteBuf, List<Entry>> entryListCodec() { return entryListCodec(false); }
    private static StreamCodec<RegistryFriendlyByteBuf, List<Entry>> entryListCodec(boolean unlimited) {
        return new StreamCodec<>() {
            @Override public List<Entry> decode(RegistryFriendlyByteBuf buffer) {
                int count = ByteBufCodecs.VAR_INT.decode(buffer);
                if(count<0 || count>buffer.readableBytes()/21 || (!unlimited && count>RegionService.MAX_REGIONS)) throw new IllegalArgumentException("Invalid region count");
                List<Entry> list = new ArrayList<>(count);
                for (int index = 0; index < count; index++) {
                    list.add(new Entry(
                            ByteBufCodecs.VAR_INT.decode(buffer),
                            ByteBufCodecs.stringUtf8(128).decode(buffer),
                            BlockPos.STREAM_CODEC.decode(buffer),
                            BlockPos.STREAM_CODEC.decode(buffer),
                            ByteBufCodecs.VAR_INT.decode(buffer),
                            ByteBufCodecs.stringUtf8(64).decode(buffer),
                            ByteBufCodecs.BOOL.decode(buffer)));
                }
                return list;
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, List<Entry> value) {
                ByteBufCodecs.VAR_INT.encode(buffer, value.size());
                for (Entry entry : value) {
                    ByteBufCodecs.VAR_INT.encode(buffer, entry.type());
                    ByteBufCodecs.stringUtf8(128).encode(buffer, entry.dimension());
                    BlockPos.STREAM_CODEC.encode(buffer, entry.a());
                    BlockPos.STREAM_CODEC.encode(buffer, entry.b());
                    ByteBufCodecs.VAR_INT.encode(buffer, entry.source());
                    ByteBufCodecs.stringUtf8(64).encode(buffer, entry.name());
                    ByteBufCodecs.BOOL.encode(buffer, entry.enabled());
                }
            }
        };
    }

    /** 发送磁铁禁区列表。 */
    public static void sendMagnet(ServerPlayer player, List<Entry> regions) {
        PacketDistributor.sendToPlayer(player, new MagnetState(regions));
    }

    /**
     * 服务端 → 客户端：**加速选区**（时间瓶升级里的「加速选区」）全量。
     *
     * <p>与 {@link MagnetState} 同构（规范 03 §2.A-6：不同来源各走自己的 State），
     * 只是类型是 {@code RegionType.ACCELERATION}（浅绿）。每条自己的加速倍率只给管理面板用，
     * 世界渲染不需要，所以不进 {@link Entry}。
     */
    public record AccelState(List<Entry> regions) implements CustomPacketPayload {
        public static final Type<AccelState> TYPE = new Type<>(id("region_accel_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AccelState> CODEC =
                entryListCodec().map(AccelState::new, AccelState::regions);

        public static volatile Consumer<AccelState> CLIENT_HANDLER = ignored -> { };

        public AccelState { regions = List.copyOf(regions); }

        public static void handle(AccelState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MiningState(List<Entry> regions) implements CustomPacketPayload {
        public static final Type<MiningState> TYPE = new Type<>(id("region_mining_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MiningState> CODEC =
                entryListCodec(true).map(MiningState::new, MiningState::regions);

        public static volatile Consumer<MiningState> CLIENT_HANDLER = ignored -> { };

        public MiningState { regions = List.copyOf(regions); }

        public static void handle(MiningState payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 发送加速选区列表。 */
    public static void sendAccel(ServerPlayer player, List<Entry> regions) {
        PacketDistributor.sendToPlayer(player, new AccelState(regions));
    }

    public static void sendMining(ServerPlayer player, List<Entry> regions) {
        PacketDistributor.sendToPlayer(player, new MiningState(regions));
    }

    /** 组装并发送全量选区。 */
    public static void send(ServerPlayer player, List<RegionService.Region> regions) {
        List<Entry> entries = new ArrayList<>(regions.size());
        for (RegionService.Region region : regions) entries.add(RegionService.toEntry(region));
        PacketDistributor.sendToPlayer(player, new State(entries));
    }
}
