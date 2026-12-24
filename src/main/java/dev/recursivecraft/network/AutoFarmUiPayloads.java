package dev.recursivecraft.network;

import dev.recursivecraft.content.AutoFarmBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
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
 * ApricityUI 版自动种植站页面的数据通道。
 *
 * <p><b>为什么不用 ContainerData：</b>原生 {@link dev.recursivecraft.content.AutoFarmMenu}
 * 靠 {@code addDataSlots} 同步读数，而 AUI 的容器菜单由它自己按声明构建，模组没有钩子
 * 往里面塞 data slot。所以页面读数改走自定义包。
 *
 * <p><b>为什么是「客户端拉、服务端答」而不是服务端推：</b>AUI 菜单不向客户端暴露方块坐标
 * （{@code ApricityContainerMenu} 只在服务端持有数据源），服务端也无从知道「谁正开着这台
 * 机器的页面」。于是：服务端开屏时用 {@link Link} 把坐标告诉客户端，客户端在页面存活期间
 * 每 4 刻发一个 {@link Probe}，服务端回一帧 {@link Readout}。关掉页面 → 不再 Probe →
 * 自动停流，不需要任何订阅簿记。
 *
 * <p>运行/重置两个动作不能在客户端本地改状态（那是服务端权威），页面 JS 只把意图写进
 * {@code #root[data-act]}，客户端桥读出来发 {@link Action}。
 *
 * <p>本包**不引用任何 AUI 类**，所以在没装 apricityui 的整合包里照常注册、照常收发，
 * 只是没人发 Probe 而已。
 */
public final class AutoFarmUiPayloads {
    private AutoFarmUiPayloads() { }

    /** 页面上缓存格的骨架数量（与 auto_farm.html 的 .cache-grid 一致）。 */
    public static final int CACHE_CELLS = 88;
    /** 一次最多带多少条缓存清单（页面只列前 6 条，留点余量给「等 N 组」的计数）。 */
    public static final int MAX_CACHE_ENTRIES = 24;
    /** 页面动作编号。 */
    public static final int ACTION_TOGGLE_RUNNING = 0;
    public static final int ACTION_RESET_PROGRESS = 1;
    public static final int ACTION_OPEN_RETENTION = 2;
    public static final int ACTION_TOGGLE_EXPORT = 3;
    public static final int ACTION_OPEN_INVENTORY = 4;
    /** 与原生菜单 stillValid 一致的交互距离（8 格）。 */
    private static final double REACH_SQR = 64.0;
    /** Probe 的 rich 周期：客户端每 20 刻（1 秒）带一次缓存清单。 */
    public static final int RICH_INTERVAL_TICKS = 20;
    /** 读数刷新周期（刻）。4 刻 ≈ 4 Hz，够量槽跟手又不浪费带宽。 */
    public static final int PROBE_INTERVAL_TICKS = 4;

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    /** 服务端 → 客户端：这次打开的是哪台机器（AUI 菜单里拿不到方块坐标）。 */
    public record Link(long position) implements CustomPacketPayload {
        public static final Type<Link> TYPE = new Type<>(id("auto_farm_ui_link"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Link> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Link::position, Link::new);

        public static volatile Consumer<Link> CLIENT_HANDLER = ignored -> { };

        public static void handle(Link payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 客户端 → 服务端：拉一帧读数。
     *
     * @param selected 页面当前选中的床号（服务端据此附上体检文案）
     * @param rich     true 时额外带产出缓存清单，客户端每秒要一次就够
     */
    public record Probe(long position, int selected, boolean rich) implements CustomPacketPayload {
        public static final Type<Probe> TYPE = new Type<>(id("auto_farm_ui_probe"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Probe> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, Probe::position,
                        ByteBufCodecs.VAR_INT, Probe::selected,
                        ByteBufCodecs.BOOL, Probe::rich,
                        Probe::new);

        public static void handle(Probe payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (!(player.level().getBlockEntity(pos) instanceof AutoFarmBlockEntity farm)) return;
                send(player, farm, payload.selected(), payload.rich());
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 客户端 → 服务端：页面上的运行开关 / 重置批次。 */
    public record Action(long position, int action) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(id("auto_farm_ui_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, Action::position,
                        ByteBufCodecs.VAR_INT, Action::action,
                        Action::new);

        public static void handle(Action payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > REACH_SQR) return;
                if (!(player.level().getBlockEntity(pos) instanceof AutoFarmBlockEntity farm)) return;
                // 权限（owner / canConfigure）由 BlockEntity 自己复核，这里不越权代判。
                switch (payload.action()) {
                    case ACTION_TOGGLE_RUNNING -> farm.toggleRunning(player);
                    case ACTION_RESET_PROGRESS -> farm.resetProgress(player);
                    case ACTION_OPEN_RETENTION -> farm.openRetention(player);
                    case ACTION_TOGGLE_EXPORT -> farm.toggleAutomaticExport(player);
                    case ACTION_OPEN_INVENTORY -> {
                        if (farm.canConfigureRetention(player) && player.containerMenu.getCarried().isEmpty())
                            player.openMenu(farm, pos);
                    }
                    default -> { }
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * 服务端 → 客户端：一帧完整读数。
     *
     * <p>{@code data} 的下标含义见 {@link AutoFarmBlockEntity#fillUiSnapshot}。
     *
     * <p>两个「不急」的字段只在 {@code rich} 帧里带：{@code bedIcons}（16 张床的种子
     * 标识符）和 {@code cache}（产出缓存前若干组）。它们只在玩家动过槽位时才变，
     * 一秒同步一次足够，没必要挤进每 4 刻一次的常规帧。客户端拿不到新值时沿用上一次
     * 的副本，所以非 rich 帧一律发空列表。
     */
    public record Readout(
            long position,
            int[] data,
            String seedName,
            String substrateName,
            String conditionText,
            String substrateId,
            List<String> cache,
            List<String> bedIcons,
            long anchor,
            String anchorDimension) implements CustomPacketPayload {
        /** {@link #anchor} 的「未绑定」哨兵值。 */
        public static final long NO_ANCHOR = Long.MIN_VALUE;

        public static final Type<Readout> TYPE = new Type<>(id("auto_farm_ui_readout"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Readout> CODEC = new StreamCodec<>() {
            @Override public Readout decode(RegistryFriendlyByteBuf buffer) {
                return new Readout(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        buffer.readVarIntArray(AutoFarmBlockEntity.UI_DATA_SIZE),
                        ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.stringUtf8(512).decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer),
                        ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96),
                                MAX_CACHE_ENTRIES).decode(buffer),
                        ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96),
                                AutoFarmBlockEntity.SEED_SLOTS).decode(buffer),
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(128).decode(buffer));
            }

            @Override public void encode(RegistryFriendlyByteBuf buffer, Readout value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                buffer.writeVarIntArray(value.data());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.seedName());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.substrateName());
                ByteBufCodecs.stringUtf8(512).encode(buffer, value.conditionText());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.substrateId());
                ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96), MAX_CACHE_ENTRIES)
                        .encode(buffer, new ArrayList<>(value.cache()));
                ByteBufCodecs.collection(
                                ArrayList::new, ByteBufCodecs.stringUtf8(96),
                                AutoFarmBlockEntity.SEED_SLOTS)
                        .encode(buffer, new ArrayList<>(value.bedIcons()));
                ByteBufCodecs.VAR_LONG.encode(buffer, value.anchor());
                ByteBufCodecs.stringUtf8(128).encode(buffer, value.anchorDimension());
            }
        };

        public static volatile Consumer<Readout> CLIENT_HANDLER = ignored -> { };

        public Readout {
            data = data.clone();
            cache = List.copyOf(cache);
            bedIcons = List.copyOf(bedIcons);
        }

        public static void handle(Readout payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 组装并发送一帧读数。 */
    public static void send(ServerPlayer player, AutoFarmBlockEntity farm, int selected, boolean rich) {
        BlockPos pos = farm.getBlockPos();
        int[] data = new int[AutoFarmBlockEntity.UI_DATA_SIZE];
        farm.fillUiSnapshot(data);
        int slot = selected >= 0 && selected < AutoFarmBlockEntity.SEED_SLOTS ? selected : -1;
        data[AutoFarmBlockEntity.UI_SELECTED_INDEX] = slot;

        String seedName = "";
        String substrateName = "";
        String conditionText = "";
        String substrateId = "";
        if (slot >= 0) {
            ItemStack seed = farm.bedSeed(slot);
            seedName = seed.isEmpty() ? "" : seed.getHoverName().getString();
            substrateName = farm.bedActiveSubstrateName(slot);
            substrateId = farm.bedActiveSubstrateId(slot);
            conditionText = farm.conditionRequirement(slot).getString();
        }
        List<String> cache = rich ? farm.cacheSnapshot(MAX_CACHE_ENTRIES) : List.of();
        List<String> bedIcons = rich ? bedIcons(farm) : List.of();

        GlobalPos anchor = farm.networkAnchor();
        long anchorPos = anchor == null ? Readout.NO_ANCHOR : anchor.pos().asLong();
        String anchorDimension = anchor == null ? "" : anchor.dimension().location().toString();

        PacketDistributor.sendToPlayer(player, new Readout(
                pos.asLong(), data, seedName, substrateName, conditionText, substrateId,
                cache, bedIcons, anchorPos, anchorDimension));
    }

    /** 16 张床的种子标识符，空床给空串——页面拿它当图标和名字的唯一来源。 */
    private static List<String> bedIcons(AutoFarmBlockEntity farm) {
        List<String> icons = new ArrayList<>(AutoFarmBlockEntity.SEED_SLOTS);
        for (int index = 0; index < AutoFarmBlockEntity.SEED_SLOTS; index++) {
            ItemStack seed = farm.bedSeed(index);
            icons.add(seed.isEmpty() ? ""
                    : BuiltInRegistries.ITEM.getKey(seed.getItem()).toString());
        }
        return icons;
    }

    /** 开屏时把机器坐标告诉这一个客户端。 */
    public static void link(ServerPlayer player, BlockPos pos) {
        PacketDistributor.sendToPlayer(player, new Link(pos.asLong()));
    }
}
