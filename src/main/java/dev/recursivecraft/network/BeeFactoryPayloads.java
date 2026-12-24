package dev.recursivecraft.network;

import dev.recursivecraft.content.BeeBreedingFactoryBlockEntity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 蜜蜂繁殖工厂的数据通道。
 *
 * <p>蜜蜂产出 / 离心产出现在是**39 格真槽位**（每口 13 × 3），原版容器同步自己会带过去，
 * 所以快照里不再有那两条物品列表。还剩两样东西不是真槽位、只能走自定义包：
 * <b>机内流体缓存</b>与<b>基因样本列表</b>，另外每只蜜蜂的进度条读数也在这里推。
 * 服务端每 5 刻推一帧 {@link State}，客户端把它塞进本地方块实体，屏幕直接读。
 *
 * <p>动作方向相反：{@link Action} 只带「意图 + 下标」，服务端一律重新校验（权限、距离、
 * 下标范围、物品是否还在），所以客户端改不了它不该改的东西。
 */
public final class BeeFactoryPayloads {
    public static final int ACTION_TOGGLE_SWITCH = 0;
    public static final int ACTION_INJECT_GENES = 1;
    public static final int ACTION_TAKE_FLUID = 2;
    public static final int ACTION_DISCARD_GENE = 3;
    /** 中键点蜜蜂输入槽 = 指定基因注入目标。 */
    public static final int ACTION_SET_TARGET = 4;
    /** 滚动某口产出的可见窗口（画面 13 × 3、底层 13 × 200）。 */
    public static final int ACTION_SCROLL_OUTPUT = 5;
    /** 从 AE 网络重新拉一次基因列表（基因卡上的「刷新」按钮）。 */
    public static final int ACTION_REFRESH_GENES = 7;
    /** 中键点基因行 = 收藏 / 取消收藏（收藏的样本在列表里自动置顶）。 */
    public static final int ACTION_FAVORITE_GENE = 8;

    /** 与菜单 stillValid 一致的交互距离（8 格）。 */
    private static final double REACH_SQR = 64.0;
    /**
     * 一次最多带回多少条缓存 / 基因样本（防大包）。
     *
     * <p>★ 基因列表上限是 {@code GENE_LIST_LIMIT = 512}：这里必须 ≥ 它，否则列表发到一半被截断，
     * 表现又是「部分基因样本没有在列表显示」。列表只在**变化时**才整份发，不是每 tick。
     */
    private static final int MAX_STACKS = 512;

    private BeeFactoryPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /** 服务端 → 客户端：一帧完整读数。 */
    public record State(
            int flags,
            int[] beeProgress,
            int[] beeTime,
            int centrifugeProgress,
            int centrifugeTime,
            int status,
            int selected,
            int counters,
            int outputCells,
            List<FluidStack> fluids,
            /** 基因列表**只在服务端变了的那一帧**带过来（没变就是空表，按 {@code geneRevision} 认）。 */
            List<ItemStack> geneSamples,
            int geneRevision,
            List<ItemStack> favoriteGenes,
            /** 产出的**虚拟数据标记存储**（真槽位 2600 格之外溢出的那份），客户端只读展示 + 可回传。 */
            List<ItemStack> beeOverflow,
            List<ItemStack> centrifugeOverflow) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("bee_factory_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override
            public State decode(RegistryFriendlyByteBuf buffer) {
                int flags = buffer.readVarInt();
                int[] beeProgress = buffer.readVarIntArray();
                int[] beeTime = buffer.readVarIntArray();
                int centrifugeProgress = buffer.readVarInt();
                int centrifugeTime = buffer.readVarInt();
                int status = buffer.readVarInt();
                int selected = buffer.readVarInt();
                int counters = buffer.readVarInt();
                int outputCells = buffer.readVarInt();
                int fluidCount = buffer.readVarInt();
                List<FluidStack> fluids = new ArrayList<>(fluidCount);
                for (int index = 0; index < fluidCount; index++) {
                    fluids.add(FluidStack.STREAM_CODEC.decode(buffer));
                }
                List<ItemStack> genes = readStacks(buffer);
                int geneRevision = buffer.readVarInt();
                List<ItemStack> favoriteGenes = readStacks(buffer);
                List<ItemStack> beeOverflow = readStacks(buffer);
                List<ItemStack> centrifugeOverflow = readStacks(buffer);
                return new State(flags, beeProgress, beeTime, centrifugeProgress,
                        centrifugeTime, status, selected, counters, outputCells,
                        fluids, genes, geneRevision, favoriteGenes,
                        beeOverflow, centrifugeOverflow);
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, State state) {
                buffer.writeVarInt(state.flags());
                buffer.writeVarIntArray(state.beeProgress());
                buffer.writeVarIntArray(state.beeTime());
                buffer.writeVarInt(state.centrifugeProgress());
                buffer.writeVarInt(state.centrifugeTime());
                buffer.writeVarInt(state.status());
                buffer.writeVarInt(state.selected());
                buffer.writeVarInt(state.counters());
                buffer.writeVarInt(state.outputCells());
                // 兜底：空栈会让 FluidStack.STREAM_CODEC 抛「Empty FluidStack not allowed」，
                // 一抛就是整条连接被打断 —— 快照侧已经滤过一次，这里再挡一道。
                // ★ 先滤出合法的再写数量：写 size 却少编码几条 = 协议错位，客户端一样掉线。
                List<FluidStack> fluids = new ArrayList<>(state.fluids().size());
                for (FluidStack fluid : state.fluids()) {
                    if (fluid == null || fluid.isEmpty()) continue;
                    fluids.add(fluid);
                }
                buffer.writeVarInt(fluids.size());
                for (FluidStack fluid : fluids) {
                    FluidStack.STREAM_CODEC.encode(buffer, fluid);
                }
                writeStacks(buffer, state.geneSamples());
                buffer.writeVarInt(state.geneRevision());
                writeStacks(buffer, state.favoriteGenes());
                writeStacks(buffer, state.beeOverflow());
                writeStacks(buffer, state.centrifugeOverflow());
            }
        };

        private static List<ItemStack> readStacks(RegistryFriendlyByteBuf buffer) {
            int count = buffer.readVarInt();
            List<ItemStack> stacks = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                stacks.add(ItemStack.STREAM_CODEC.decode(buffer));
            }
            return List.copyOf(stacks);
        }

        private static void writeStacks(RegistryFriendlyByteBuf buffer, List<ItemStack> stacks) {
            // 同上：空栈进包 = 「Empty ItemStack not allowed」= 掉线，先滤掉再按上限截断
            List<ItemStack> valid = new ArrayList<>(Math.min(stacks.size(), MAX_STACKS));
            for (ItemStack stack : stacks) {
                if (stack == null || stack.isEmpty()) continue;
                valid.add(stack);
                if (valid.size() >= MAX_STACKS) break;
            }
            buffer.writeVarInt(valid.size());
            for (ItemStack stack : valid) {
                ItemStack.STREAM_CODEC.encode(buffer, stack);
            }
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!context.player().level().isClientSide) return;
                if (Boolean.getBoolean("recursivecraft.beeUiSmoke")) {
                    System.out.println("BEE_STATE_RECV flags=" + payload.flags()
                            + " menu=" + context.player().containerMenu.getClass().getSimpleName());
                }
                // 快照写进「当前打开的那台机器」的客户端实例：屏幕直接读方块实体，
                // 不再自己维护一份影子缓存（快照里也不带坐标，免得发错机器）。
                if (context.player().containerMenu
                        instanceof dev.recursivecraft.content.BeeBreedingFactoryMenu menu) {
                    menu.machine().acceptState(payload);
                }
            });
        }
    }

    /**
     * 取物手势（与区块采矿机的 {@code TakeMode} 一字不差）：
     * 左键整组上光标 / 右键一半上光标 / Shift + 左或右键 = 原版快捷转移（整组进背包）。
     */
    public enum TakeMode {
        PICKUP, PICKUP_HALF, QUICK_MOVE
    }

    /** 客户端 → 服务端：一次界面动作。 */
    public record Action(long position, int action, int index, int mode, int[] selection)
            implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(id("bee_factory_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = new StreamCodec<>() {
            @Override
            public Action decode(RegistryFriendlyByteBuf buffer) {
                return new Action(buffer.readVarLong(), buffer.readVarInt(), buffer.readVarInt(),
                        buffer.readVarInt(), buffer.readVarIntArray());
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, Action action) {
                buffer.writeVarLong(action.position());
                buffer.writeVarInt(action.action());
                buffer.writeVarInt(action.index());
                buffer.writeVarInt(action.mode());
                buffer.writeVarIntArray(action.selection());
            }
        };

        public static Action of(BeeBreedingFactoryBlockEntity machine, int action, int index) {
            return new Action(machine.getBlockPos().asLong(), action, index, 0, new int[0]);
        }

        public static Action of(BeeBreedingFactoryBlockEntity machine, int action, int index,
                                int[] selection) {
            return new Action(machine.getBlockPos().asLong(), action, index, 0, selection);
        }

        public static Action take(BeeBreedingFactoryBlockEntity machine, int action, int index,
                                  TakeMode mode) {
            return new Action(machine.getBlockPos().asLong(), action, index, mode.ordinal(),
                    new int[0]);
        }

        /** 滚动产出窗口：{@code index} = 哪口产出（0 蜜蜂 / 1 离心），{@code mode} = 目标行。 */
        public static Action scroll(BeeBreedingFactoryBlockEntity machine, int window, int row) {
            return new Action(machine.getBlockPos().asLong(), ACTION_SCROLL_OUTPUT, window, row,
                    new int[0]);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }

        public static void handle(Action payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (!(player.level().getBlockEntity(pos)
                        instanceof BeeBreedingFactoryBlockEntity machine)) {
                    return;
                }
                if (Boolean.getBoolean("recursivecraft.beeUiSmoke")) {
                    System.out.println("BEE_ACTION_RECV action=" + payload.action()
                            + " index=" + payload.index());
                }
                switch (payload.action()) {
                    case ACTION_TOGGLE_SWITCH -> machine.toggleSwitch(player, payload.index());
                    // index 带的是客户端解析下标时那份基因列表的**版本号**（见 injectGenes 的说明）
                    case ACTION_INJECT_GENES ->
                            machine.injectGenes(player, payload.selection(), payload.index());
                    case ACTION_TAKE_FLUID -> takeFluid(player, machine, payload);
                    case ACTION_DISCARD_GENE -> machine.discardGeneSample(player, payload.index());
                    case ACTION_SET_TARGET -> machine.setGeneTarget(player, payload.index());
                    case ACTION_SCROLL_OUTPUT -> scroll(player, payload);
                    case ACTION_REFRESH_GENES -> machine.refreshGenesFromNetwork(player);
                    case ACTION_FAVORITE_GENE -> machine.toggleGeneFavorite(player, payload.index());
                    default -> { }
                }
            });
        }

        /** 滚动产出窗口：格子是真槽位，服务端改的是「这一屏从第几行开始」。 */
        private static void scroll(ServerPlayer player, Action payload) {
            if (player.containerMenu instanceof dev.recursivecraft.content.BeeBreedingFactoryMenu menu) {
                menu.scrollOutput(payload.index(), payload.mode());
            }
        }

        /** 取液体：桶从 AE 拿（没有就退回玩家背包、都没有就拒绝），手势同「可取物」。 */
        private static void takeFluid(ServerPlayer player,
                                      BeeBreedingFactoryBlockEntity machine, Action payload) {
            ItemStack bucket = machine.takeFluidBucket(player, payload.index());
            if (bucket.isEmpty()) return;
            TakeMode mode = TakeMode.values()[
                    Math.floorMod(payload.mode(), TakeMode.values().length)];
            if (mode == TakeMode.QUICK_MOVE) {
                giveBack(player, bucket);
                return;
            }
            var menu = player.containerMenu;
            if (menu != null && menu.getCarried().isEmpty()) {
                menu.setCarried(bucket);
                menu.broadcastChanges();
            } else {
                giveBack(player, bucket);
            }
        }

        private static void giveBack(ServerPlayer player, ItemStack stack) {
            if (stack.isEmpty()) return;
            if (!player.getInventory().add(stack)) player.drop(stack, false);
        }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(State.TYPE, State.CODEC, State::handle);
        registrar.playToServer(Action.TYPE, Action.CODEC, Action::handle);
    }

    public static void sendState(ServerPlayer player, State state) {
        PacketDistributor.sendToPlayer(player, state);
    }

    public static void sendAction(Action action) {
        PacketDistributor.sendToServer(action);
    }
}
