package dev.recursivecraft.network;

import dev.recursivecraft.compat.ISimulationBridge.ModelView;
import dev.recursivecraft.content.OmniLootFabricatorBlockEntity;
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
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 多合一战利品制造器（I1）的界面网络包。
 *
 * <p>标量走菜单自带 {@code ContainerData}（状态、模式、能量、通道进度、队列长度）；这里下发
 * **左侧可选列表**（由 AE 网络里的怪物预测推导出来的「生物 × 战利品」行）与**已勾选队列**。
 * 列表是 AE 快照的函数，只在打开界面、点选、以及队列/网络变化时按需下发。
 */
public final class OmniLootFabricatorPayloads {
    private static final int MAX_ROWS = 512;
    private static final int MAX_QUEUE = 256;
    /** 一次下发的产出条目上限（与机器本地网格容量一致）。 */
    private static final int MAX_OUTPUTS = 128;

    private OmniLootFabricatorPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /**
     * 左侧一行：某个生物的第 {@code dropIndex} 号战利品。
     *
     * <p>{@code icon} 与该行的 {@code drop} 是**同一个战利品物品**（列表按「产物」而不是按
     * 「生物」呈现）；{@code modelName} 是它来自哪个数据模型（生物名），只作副标题与搜索用。
     */
    public record RowView(
            String modelId, String modelName, ItemStack icon, int dropIndex, ItemStack drop,
            long available, boolean selected) {
        public static final StreamCodec<RegistryFriendlyByteBuf, RowView> CODEC =
                new StreamCodec<>() {
                    @Override public RowView decode(RegistryFriendlyByteBuf buffer) {
                        return new RowView(
                                ByteBufCodecs.stringUtf8(128).decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer));
                    }

                    @Override public void encode(RegistryFriendlyByteBuf buffer, RowView value) {
                        ByteBufCodecs.stringUtf8(128).encode(buffer, value.modelId());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.modelName());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.icon());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.dropIndex());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.drop());
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.available());
                        ByteBufCodecs.BOOL.encode(buffer, value.selected());
                    }
                };

        public static RowView of(ModelView view, int dropIndex, ItemStack drop,
                                 long available, boolean selected) {
            // 图标 = 该行对应的战利品本身（原来的 view.icon() 是数据模型/生物图标，与产物对不上）。
            return new RowView(view.id(), view.name().getString(), drop, dropIndex, drop,
                    available, selected);
        }
    }

    /** 队列里的一项：正在被哪条通道加工（{@code lane < 0} 表示排队中）。 */
    public record QueueView(String modelId, ItemStack icon, int dropIndex, ItemStack drop, int lane) {
        public static final StreamCodec<RegistryFriendlyByteBuf, QueueView> CODEC =
                new StreamCodec<>() {
                    @Override public QueueView decode(RegistryFriendlyByteBuf buffer) {
                        return new QueueView(
                                ByteBufCodecs.stringUtf8(128).decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer));
                    }

                    @Override public void encode(RegistryFriendlyByteBuf buffer, QueueView value) {
                        ByteBufCodecs.stringUtf8(128).encode(buffer, value.modelId());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.icon());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.dropIndex());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.drop());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.lane());
                    }
                };
    }

    /** 客户端 → 服务端：请求一次列表 + 队列快照。 */
    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("omni_fab_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);

        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) <= 64.0
                        && player.level().getBlockEntity(pos)
                                instanceof OmniLootFabricatorBlockEntity) {
                    send(player, pos);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 → 服务端：勾选 / 取消勾选一行（加进或移出生产队列）。 */
    public record Toggle(long position, String modelId, int dropIndex) implements CustomPacketPayload {
        public static final Type<Toggle> TYPE = new Type<>(id("omni_fab_toggle"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Toggle> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, Toggle::position,
                        ByteBufCodecs.stringUtf8(128), Toggle::modelId,
                        ByteBufCodecs.VAR_INT, Toggle::dropIndex,
                        Toggle::new);

        public static void handle(Toggle payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (player.level().getBlockEntity(pos)
                        instanceof OmniLootFabricatorBlockEntity fabricator
                        && fabricator.toggleJob(player, payload.modelId(), payload.dropIndex())) {
                    send(player, pos);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * 客户端 → 服务端：一次操作。
     *
     * <p>{@code kind}：0 = 清空队列；1 = 切运行模式；2 = 切回传模式；
     * 3 = 取出本地网格里第 {@code value} 个产出（整叠进背包）；4 = 删除队列第 {@code value} 项；
     * 5 = 基本开关（{@code value} 非 0 即开）。
     */
    public record Action(long position, int kind, int value) implements CustomPacketPayload {
        public static final int KIND_CLEAR = 0;
        public static final int KIND_RUN_MODE = 1;
        public static final int KIND_OUTPUT_MODE = 2;
        public static final int KIND_TAKE_OUTPUT = 3;
        public static final int KIND_REMOVE_JOB = 4;
        public static final int KIND_ENABLED = 5;

        public static final Type<Action> TYPE = new Type<>(id("omni_fab_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, Action::position,
                        ByteBufCodecs.VAR_INT, Action::kind,
                        ByteBufCodecs.VAR_INT, Action::value,
                        Action::new);

        public static void handle(Action payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (!(player.level().getBlockEntity(pos)
                        instanceof OmniLootFabricatorBlockEntity fabricator)) return;
                boolean changed = switch (payload.kind()) {
                    case KIND_CLEAR -> fabricator.clearJobs(player);
                    case KIND_RUN_MODE -> fabricator.setRunMode(
                            player, runMode(payload.value()));
                    case KIND_OUTPUT_MODE -> fabricator.setOutputMode(
                            player, outputMode(payload.value()));
                    case KIND_TAKE_OUTPUT -> false; // Legacy packet has no gesture or visible-stack identity.
                    case KIND_REMOVE_JOB -> fabricator.removeJob(player, payload.value());
                    case KIND_ENABLED -> fabricator.setEnabled(player, payload.value() != 0);
                    default -> false;
                };
                if (changed) send(player, pos);
            });
        }

        private static OmniLootFabricatorBlockEntity.RunMode runMode(int ordinal) {
            OmniLootFabricatorBlockEntity.RunMode[] values =
                    OmniLootFabricatorBlockEntity.RunMode.values();
            return values[Math.floorMod(ordinal, values.length)];
        }

        private static OmniLootFabricatorBlockEntity.OutputMode outputMode(int ordinal) {
            OmniLootFabricatorBlockEntity.OutputMode[] values =
                    OmniLootFabricatorBlockEntity.OutputMode.values();
            return values[Math.floorMod(ordinal, values.length)];
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务端 → 客户端：可选列表 + 生产队列 + 本地网格产出（供自适应铺格）。 */
    public record State(
            long position, List<RowView> rows, List<QueueView> queue, List<ItemStack> outputs)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("omni_fab_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                new StreamCodec<>() {
                    @Override public State decode(RegistryFriendlyByteBuf buffer) {
                        return new State(
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, RowView.CODEC, MAX_ROWS).decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, QueueView.CODEC, MAX_QUEUE).decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC,
                                        MAX_OUTPUTS).decode(buffer));
                    }

                    @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                        ByteBufCodecs.collection(ArrayList::new, RowView.CODEC, MAX_ROWS)
                                .encode(buffer, new ArrayList<>(value.rows()));
                        ByteBufCodecs.collection(ArrayList::new, QueueView.CODEC, MAX_QUEUE)
                                .encode(buffer, new ArrayList<>(value.queue()));
                        ByteBufCodecs.collection(
                                ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, MAX_OUTPUTS)
                                .encode(buffer, new ArrayList<>(value.outputs()));
                    }
                };

        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };

        public State {
            rows = List.copyOf(rows);
            queue = List.copyOf(queue);
            outputs = List.copyOf(outputs);
        }

        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 挂载四个包（客户端 → 服务端三个，服务端 → 客户端一个）。 */
    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, Request::handle);
        registrar.playToServer(Toggle.TYPE, Toggle.CODEC, Toggle::handle);
        registrar.playToServer(Action.TYPE, Action.CODEC, Action::handle);
        registrar.playToClient(State.TYPE, State.CODEC, State::handle);
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos)
                instanceof OmniLootFabricatorBlockEntity fabricator)) return;
        PacketDistributor.sendToPlayer(player,
                new State(pos.asLong(), fabricator.rows(), fabricator.queueView(),
                        fabricator.outputViews()));
    }
}
