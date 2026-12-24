package dev.recursivecraft.network;

import dev.recursivecraft.compat.ISimulationBridge.ModelView;
import dev.recursivecraft.content.SelfIteratingSimChamberBlockEntity;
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
 * 自迭代模拟室（H1）的界面网络包。
 *
 * <p>标量状态（状态机、进度、能耗、能量）走菜单自带的 {@code ContainerData}；这里只补
 * **槽位级明细**——每个模型槽的等级、数据进度、准确率、单轮 sim_cost 与三样物品预览。
 * 这些量只在「玩家换模型 / 模型升级 / 开关界面」时变，所以按需下发（打开界面 + 客户端
 * 发现 revision 变化时请求），不逐 tick 推。
 */
public final class SimChamberPayloads {
    /** 一次下发的槽位视图上限（模型槽 16 个，留余量给将来的扩展）。 */
    private static final int MAX_SLOTS = 64;
    /** 一次下发的产出条目上限（与机器本地网格容量一致）。 */
    private static final int MAX_OUTPUTS = 128;

    private SimChamberPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /**
     * 单个模型槽的只读明细。
     *
     * <p>不下发等级**名称**（那是 HNN 的本地化文本）：客户端按 {@code tierIndex/tierCount}
     * 自己组「等级 3/5」，避免把第三方语言键搬来搬去。
     */
    public record SlotView(
            String id, int tierIndex, int tierCount, int tierColor, int data, int requiredData,
            int accuracyPermille, int simCost, boolean canSim, boolean max, int dataGained,
            ItemStack catalyst, ItemStack baseDrop, ItemStack prediction) {
        public static final SlotView EMPTY = new SlotView(
                "", -1, 0, 0xFFFFFFFF, 0, 0, 0, 0, false, false, 1,
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY);

        public static final StreamCodec<RegistryFriendlyByteBuf, SlotView> CODEC =
                new StreamCodec<>() {
                    @Override public SlotView decode(RegistryFriendlyByteBuf buffer) {
                        return new SlotView(
                                ByteBufCodecs.stringUtf8(128).decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.VAR_INT.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer),
                                ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer));
                    }

                    @Override public void encode(RegistryFriendlyByteBuf buffer, SlotView value) {
                        ByteBufCodecs.stringUtf8(128).encode(buffer, value.id());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.tierIndex());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.tierCount());
                        ByteBufCodecs.INT.encode(buffer, value.tierColor());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.data());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.requiredData());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.accuracyPermille());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.simCost());
                        ByteBufCodecs.BOOL.encode(buffer, value.canSim());
                        ByteBufCodecs.BOOL.encode(buffer, value.max());
                        ByteBufCodecs.VAR_INT.encode(buffer, value.dataGained());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.catalyst());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.baseDrop());
                        ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, value.prediction());
                    }
                };

        public static SlotView of(ModelView view) {
            if (view == null || !view.valid()) return EMPTY;
            return new SlotView(
                    view.id(), view.tier().index(), view.tier().count(), view.tier().colorRgb(),
                    view.data(), view.tier().requiredData(),
                    Math.round(view.tier().accuracy() * 1000F), view.simCost(),
                    view.tier().canSim(), view.tier().max(), view.dataGained(),
                    view.catalyst(), view.baseDrop(), view.prediction());
        }
    }

    /** 客户端 → 服务端：请求一次明细（打开界面 / 发现 revision 变化）。 */
    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("sim_chamber_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);

        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) <= 64.0
                        && player.level().getBlockEntity(pos)
                                instanceof SelfIteratingSimChamberBlockEntity) {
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
     * <p>{@code kind}：0 = 选中/取消选中一个模型槽（{@code value} = 槽位，-1 表示取消）；
     * 1 = 切运行模式（{@code value} = 枚举序号）；2 = 切回传模式（{@code value} = 枚举序号）；
     * 3 = 切「自动补充矩阵」开关（{@code value} = 0/1）；
     * 4 = 取出本地网格里第 {@code value} 个产出（整叠进背包）；5 = 基本开关（{@code value} 非 0 即开）。
     */
    public record Action(long position, int kind, int value) implements CustomPacketPayload {
        public static final int KIND_SELECT = 0;
        public static final int KIND_RUN_MODE = 1;
        public static final int KIND_OUTPUT_MODE = 2;
        public static final int KIND_AUTO_REFILL = 3;
        public static final int KIND_TAKE_OUTPUT = 4;
        public static final int KIND_ENABLED = 5;

        public static final Type<Action> TYPE = new Type<>(id("sim_chamber_action"));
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
                        instanceof SelfIteratingSimChamberBlockEntity chamber)) return;
                boolean changed = switch (payload.kind()) {
                    case KIND_SELECT -> chamber.selectSlot(player, payload.value());
                    case KIND_RUN_MODE -> chamber.setRunMode(
                            player, runMode(payload.value()));
                    case KIND_OUTPUT_MODE -> chamber.setOutputMode(
                            player, outputMode(payload.value()));
                    case KIND_AUTO_REFILL -> chamber.setAutoRefill(
                            player, payload.value() != 0);
                    case KIND_TAKE_OUTPUT -> false; // Legacy packet has no gesture or visible-stack identity.
                    case KIND_ENABLED -> chamber.setEnabled(player, payload.value() != 0);
                    default -> false;
                };
                if (changed) send(player, pos);
            });
        }

        private static SelfIteratingSimChamberBlockEntity.RunMode runMode(int ordinal) {
            SelfIteratingSimChamberBlockEntity.RunMode[] values =
                    SelfIteratingSimChamberBlockEntity.RunMode.values();
            return values[Math.floorMod(ordinal, values.length)];
        }

        private static SelfIteratingSimChamberBlockEntity.OutputMode outputMode(int ordinal) {
            SelfIteratingSimChamberBlockEntity.OutputMode[] values =
                    SelfIteratingSimChamberBlockEntity.OutputMode.values();
            return values[Math.floorMod(ordinal, values.length)];
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 服务端 → 客户端：16 个模型槽的明细 + 本地网格里现有的产出（供自适应铺格）。 */
    public record State(long position, List<SlotView> slots, List<ItemStack> outputs)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("sim_chamber_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                new StreamCodec<>() {
                    @Override public State decode(RegistryFriendlyByteBuf buffer) {
                        return new State(
                                ByteBufCodecs.VAR_LONG.decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, SlotView.CODEC, MAX_SLOTS).decode(buffer),
                                ByteBufCodecs.collection(
                                        ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC,
                                        MAX_OUTPUTS).decode(buffer));
                    }

                    @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                        ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                        ByteBufCodecs.collection(
                                ArrayList::new, SlotView.CODEC, MAX_SLOTS)
                                .encode(buffer, new ArrayList<>(value.slots()));
                        ByteBufCodecs.collection(
                                ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, MAX_OUTPUTS)
                                .encode(buffer, new ArrayList<>(value.outputs()));
                    }
                };

        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };

        public State {
            slots = List.copyOf(slots);
            outputs = List.copyOf(outputs);
        }

        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 挂载三个包（客户端 → 服务端两个，服务端 → 客户端一个）。 */
    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, Request::handle);
        registrar.playToServer(Action.TYPE, Action.CODEC, Action::handle);
        registrar.playToServer(MachineOutputTakePayload.TYPE, MachineOutputTakePayload.CODEC, MachineOutputTakePayload::handle);
        registrar.playToClient(State.TYPE, State.CODEC, State::handle);
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos)
                instanceof SelfIteratingSimChamberBlockEntity chamber)) return;
        PacketDistributor.sendToPlayer(player,
                new State(pos.asLong(), chamber.slotViews(), chamber.outputViews()));
    }
}
