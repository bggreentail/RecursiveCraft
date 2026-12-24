package dev.recursivecraft.runtime;

import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.network.RegionPayloads;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 玩家级「选区」：世界里的一个长方体，带类型（颜色）与坐标。
 *
 * <p><b>本版（V1）所有类型都是空功能</b> —— 只把选区本身做出来：框选、配色、瞄准高亮、Delete 删除。
 * 类型色只是「以后挂什么功能」的占位，落地时换的是 {@link RegionType} 那一个枚举。
 *
 * <p>数据存<b>玩家级</b>（不是物品级）：木棍只是 V1 的临时触发键，以后换成真正的工具物品时，
 * 选区仍然跟着玩家走，不需要迁移。
 */
public final class RegionService {
    /** 一个玩家最多存多少个选区。 */
    public static final int MAX_REGIONS = 64;
    /** 单次框选每条边的上限（格）。 */
    public static final int MAX_EDGE = 128;
    /** 角点离玩家的上限（格）：与菜单 stillValid 同口径，防止隔着半张地图框选。 */
    private static final double REACH_SQR = 64.0 * 64.0;
    private static final String STORE_NAME = "recursivecraft_regions";

    /**
     * 选区类型。颜色就是设计稿里那三档；将来接功能时在这里加字段即可。
     *
     * @param label 中文短名（提示条与确认面板都直接用它）
     * @param color ARGB（世界渲染用不透明主色，面 alpha 另算）
     */
    public enum RegionType {
        MINING("挖掘区", 0xFFF2B23A),
        ISOLATION("隔离区", 0xFFE0483F),
        ACTION("操作区", 0xFF3FB6E0),
        /** 磁铁禁区（网络链接器升级里的「消磁区域」）：只由那份设置下发，木棍不产生。 */
        MAGNET("磁铁禁区", 0xFFFF5CC8),
        /**
         * 加速选区（时间瓶升级里的「加速选区」）：只由那份设置下发，木棍不产生。
         *
         * <p>★ 新类型**一律追加在枚举末尾**：线格式只传 {@code type} 序号，中间插一条会让
         * 老客户端把新序号解释成别的类型（规范 03 §6-8）。
         */
        ACCELERATION("加速区", 0xFF8CE07A), MINING_UPGRADE("挖掘区", 0xFFFFBD61);

        /** 木棍能选的类型：磁铁禁区不在其中（它是链接器升级那边的设置）。 */
        private static final RegionType[] SELECTABLE = {MINING, ISOLATION, ACTION};

        private final String label;
        private final int color;

        RegionType(String label, int color) {
            this.label = label;
            this.color = color;
        }

        public String label() {
            return label;
        }

        public int color() {
            return color;
        }

        public RegionType next() {
            for (int index = 0; index < SELECTABLE.length; index++) {
                if (SELECTABLE[index] == this) return SELECTABLE[(index + 1) % SELECTABLE.length];
            }
            return SELECTABLE[0];
        }

        public static RegionType byOrdinal(int ordinal) {
            RegionType[] all = values();
            return all[Math.floorMod(ordinal, all.length)];
        }
    }

    /** 一个选区：两个角 + 类型 + 维度。两角不保证有序，取范围时统一走 {@link #box()}。 */
    public record Region(RegionType type, String dimension, BlockPos a, BlockPos b) {
        public BlockPos min() {
            return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                    Math.min(a.getZ(), b.getZ()));
        }

        public BlockPos max() {
            return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()),
                    Math.max(a.getZ(), b.getZ()));
        }

        /** 外扩半个像素的 AABB，给线框/面片/瞄准求交共用。 */
        public AABB box() {
            return RegionService.box(a, b);
        }

        public int blocks() {
            BlockPos min = min();
            BlockPos max = max();
            return (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1)
                    * (max.getZ() - min.getZ() + 1);
        }
    }

    private RegionService() {
    }

    /** 两个角 → 外扩半像素的 AABB（线框 / 面片 / 瞄准 / 「站在里面吗」共用同一份）。 */
    public static AABB box(BlockPos a, BlockPos b) {
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()),
                Math.max(a.getZ(), b.getZ()));
        return new AABB(min.getX(), min.getY(), min.getZ(),
                max.getX() + 1.0, max.getY() + 1.0, max.getZ() + 1.0);
    }

    /**
     * 「这个点（玩家脚底）在不在选区里」。
     *
     * <p>★ Shift + 滚轮 改形状的门控就是它 —— **不能**改成"准星对准这条选区"：
     * 玩家站在盒子里时，视线两端往往都在盒内，{@code AABB.clip} 这时返回 {@code empty}
     * （规范 03 §6-14 同源），那样就会出现「人在选区里却怎么滚都没反应」。
     */
    public static boolean inside(BlockPos a, BlockPos b, Vec3 point) {
        return point != null && box(a, b).contains(point);
    }

    @Nullable
    public static BlockPos[] resized(BlockPos a, BlockPos b, @Nullable Direction face, int delta) {
        return resized(a,b,face,delta,MAX_EDGE);
    }
    public static BlockPos[] resized(BlockPos a, BlockPos b, @Nullable Direction face, int delta, int maxEdge) {
        if (face == null || delta == 0) return null;
        BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()));
        BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()),
                Math.max(a.getZ(), b.getZ()));
        int x0 = min.getX(), y0 = min.getY(), z0 = min.getZ();
        int x1 = max.getX(), y1 = max.getY(), z1 = max.getZ();
        if (delta < 0) {
            int span = switch (face.getAxis()) { case X -> x1-x0; case Y -> y1-y0; case Z -> z1-z0; };
            if (span == 0) return null;
            delta = Math.max(delta, -span);
        }
        switch (face) {
            case EAST -> x1 += delta;
            case WEST -> x0 -= delta;
            case UP -> y1 += delta;
            case DOWN -> y0 -= delta;
            case SOUTH -> z1 += delta;
            case NORTH -> z0 -= delta;
        }
        // 缩过头：每轴至少留 1 格（0 格 = 这条选区就没了）
        if (x0 > x1 || y0 > y1 || z0 > z1) return null;
        if ((long)x1 - x0 + 1 > maxEdge || (long)y1 - y0 + 1 > maxEdge || (long)z1 - z0 + 1 > maxEdge) return null;
        return new BlockPos[]{new BlockPos(x0, y0, z0), new BlockPos(x1, y1, z1)};
    }

    /**
     * 玩家级选区：把第 {@code index} 条的 {@code face} 面涨 / 缩一格。
     *
     * <p>服务端复核：下标在范围内 → 同维度 → **玩家确实站在这条选区里**（这条手势的前提）
     * → {@link #resized} 的上限。任一条不过返回 {@code false}。
     */
    public static boolean resize(ServerPlayer player, int index, @Nullable Direction face, int delta) {
        Store store = get(player.server);
        List<Region> list = store.regionsOf(player.getUUID());
        if (index < 0 || index >= list.size()) return false;
        Region region = list.get(index);
        if (!region.dimension().equals(player.level().dimension().location().toString())) return false;
        if (!inside(region.a(), region.b(), player.position())) return false;
        BlockPos[] next = resized(region.a(), region.b(), face, delta);
        if (next == null) return false;
        return store.setRegion(player.getUUID(), index,
                new Region(region.type(), region.dimension(), next[0], next[1]));
    }

    /**
     * 磁铁禁区 / 加速选区那两份（数据在升级物品 NBT 里）：就地改第 {@code region} 条的两个角。
     *
     * <p>复核与 {@link #resize} **一字不差**，只是数据落在 {@link CompoundTag} 上 —— 三份列表
     * 共用同一套几何规矩（规范 03 §2.A-6「一份数据一条链路」）。改成功返回 {@code true}。
     */
    public static boolean resizeNbt(ServerPlayer player, @Nullable CompoundTag region,
                                    @Nullable Direction face, int delta) {
        return resizeNbt(player,region,face,delta,MAX_EDGE);
    }
    public static boolean resizeNbt(ServerPlayer player, @Nullable CompoundTag region, @Nullable Direction face, int delta, int maxEdge) {
        if (region == null) return false;
        if (!player.level().dimension().location().toString()
                .equals(region.getString("dimension"))) {
            return false;
        }
        BlockPos a = BlockPos.of(region.getLong("a"));
        BlockPos b = BlockPos.of(region.getLong("b"));
        if (!inside(a, b, player.position())) return false;
        BlockPos[] next = resized(a, b, face, delta, maxEdge);
        if (next == null || player.level().isOutsideBuildHeight(next[0]) || player.level().isOutsideBuildHeight(next[1])
                || !player.level().getWorldBorder().isWithinBounds(next[0]) || !player.level().getWorldBorder().isWithinBounds(next[1])) return false;
        region.putLong("a", next[0].asLong());
        region.putLong("b", next[1].asLong());
        return true;
    }

    public static Store get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new net.minecraft.world.level.saveddata.SavedData.Factory<>(Store::new, Store::load),
                STORE_NAME);
    }

    public static List<Region> list(MinecraftServer server, UUID owner) {
        return get(server).regionsOf(owner);
    }

    /**
     * 落一个选区。服务端复核：同一维度、两个角都够得着、每条边 ≤ {@link #MAX_EDGE}、
     * 总数 ≤ {@link #MAX_REGIONS}。任一条不过就返回 {@code false}（客户端只负责提示）。
     */
    public static boolean add(ServerPlayer player, RegionType type, BlockPos a, BlockPos b) {
        if (type == null || a == null || b == null) return false;
        String dimension = player.level().dimension().location().toString();
        if (a.distToCenterSqr(player.position()) > REACH_SQR
                || b.distToCenterSqr(player.position()) > REACH_SQR) {
            return false;
        }
        Region region = new Region(type, dimension, a, b);
        BlockPos min = region.min();
        BlockPos max = region.max();
        if (max.getX() - min.getX() + 1 > MAX_EDGE
                || max.getY() - min.getY() + 1 > MAX_EDGE
                || max.getZ() - min.getZ() + 1 > MAX_EDGE) {
            return false;
        }
        Store store = get(player.server);
        if (store.regionsOf(player.getUUID()).size() >= MAX_REGIONS) return false;
        store.addRegion(player.getUUID(), region);
        return true;
    }

    /** 按下标删一个选区（下标按 {@link #list} 的顺序，客户端对准的就是这个顺序）。 */
    public static boolean remove(ServerPlayer player, int index) {
        Store store = get(player.server);
        if (!store.removeRegion(player.getUUID(), index)) return false;
        return true;
    }

    /** 把该玩家的选区全量发一份（登录、增删之后都走这里）。 */
    public static void sync(ServerPlayer player) {
        RegionPayloads.send(player, list(player.server, player.getUUID()));
    }

    /** 登录时同步一次（注册在 {@code RecursiveCraftMod} 的事件总线上）。 */
    public static void onLogin(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player);
            syncMagnet(player);
            syncAccel(player);
            syncMining(player);
        }
    }

    /**
     * 把该玩家的**磁铁禁区**（网络链接器升级里的「消磁区域」）下发给客户端渲染。
     *
     * <p>那份设置存在玩家手里的升级数据上（{@code NetworkLinkerUpgradeData#demagRegions}），
     * 不是本模组的玩家级选区，所以单独同步一份：只发当前维度、只发启用中的。
     * 颜色是**粉红**（参考视频里「磁铁隔离选区」那一档）。
     */
    public static void syncMagnet(ServerPlayer player) {
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (handle == null) {
            RegionPayloads.sendMagnet(player, List.of());
            return;
        }
        NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        String dimension = player.level().dimension().location().toString();
        List<RegionPayloads.Entry> entries = new ArrayList<>();
        net.minecraft.nbt.ListTag regions = data.demagRegions();
        for (int index = 0; index < regions.size() && entries.size() < MAX_REGIONS; index++) {
            net.minecraft.nbt.CompoundTag region = regions.getCompound(index);

            if (!dimension.equals(region.getString("dimension"))) continue;
            entries.add(new RegionPayloads.Entry(RegionType.MAGNET.ordinal(), dimension,
                    BlockPos.of(region.getLong("a")), BlockPos.of(region.getLong("b")),
                    // 源下标 = 在 demagRegions() 那份里的第几条（客户端删的时候要用这个）
                    index,
                    // 名字：提示条要显示「对准：磁铁禁区·名字」
                    region.getString("name"),
                    region.getBoolean("enabled")));
        }
        RegionPayloads.sendMagnet(player, entries);
    }

    /**
     * 把该玩家的**加速选区**（时间瓶升级里的「加速选区」）下发给客户端渲染。
     *
     * <p>与磁铁禁区同构：数据同样存在玩家手里的升级数据上（{@code NetworkLinkerUpgradeData#accelRegions}），
     * 同样只发当前维度 + 启用中的条目，颜色由 {@code RegionType.ACCELERATION} 决定（浅绿）。
     * 唯一多出来的字段是每条自己的**加速倍率**，但那份只给管理面板用，世界渲染不需要，
     * 所以不进线格式的 {@link RegionPayloads.Entry}。
     */
    public static void syncAccel(ServerPlayer player) {
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (handle == null) {
            RegionPayloads.sendAccel(player, List.of());
            return;
        }
        NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        String dimension = player.level().dimension().location().toString();
        List<RegionPayloads.Entry> entries = new ArrayList<>();
        net.minecraft.nbt.ListTag regions = data.accelRegions();
        for (int index = 0; index < regions.size() && entries.size() < MAX_REGIONS; index++) {
            net.minecraft.nbt.CompoundTag region = regions.getCompound(index);
            // ★ 关停的条目照样下发（同上）：画淡、仍可瞄准，中键还能把它重新打开
            if (!dimension.equals(region.getString("dimension"))) continue;
            entries.add(new RegionPayloads.Entry(RegionType.ACCELERATION.ordinal(), dimension,
                    BlockPos.of(region.getLong("a")), BlockPos.of(region.getLong("b")),
                    // 源下标 = 在 accelRegions() 那份里的第几条（客户端删/改要用这个）
                    index,
                    region.getString("name"),
                    region.getBoolean("enabled")));
        }
        RegionPayloads.sendAccel(player, entries);
    }

    public static void syncMining(ServerPlayer player) {
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (handle == null) {
            RegionPayloads.sendMining(player, List.of());
            return;
        }
        NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        String dimension = player.level().dimension().location().toString();
        List<RegionPayloads.Entry> entries = new ArrayList<>();
        net.minecraft.nbt.ListTag regions = data.miningRegions();
        for (int index = 0; index < regions.size(); index++) {
            net.minecraft.nbt.CompoundTag region = regions.getCompound(index);
            // ★ 关停的条目照样下发（同上）：画淡、仍可瞄准，中键还能把它重新打开
            if (!dimension.equals(region.getString("dimension"))) continue;
            entries.add(new RegionPayloads.Entry(RegionType.MINING_UPGRADE.ordinal(), dimension,
                    BlockPos.of(region.getLong("a")), BlockPos.of(region.getLong("b")),
                    // 源下标 = 在 miningRegions() 那份里的第几条（客户端删/改要用这个）
                    index,
                    region.getString("name"),
                    region.getBoolean("enabled")));
        }
        RegionPayloads.sendMining(player, entries);
    }

    public static RegionPayloads.Entry toEntry(Region region) {
        return new RegionPayloads.Entry(region.type().ordinal(), region.dimension(),
                region.a(), region.b(), -1, "", true);
    }

    /** 提示语里那种紧凑坐标：{@code 128, 64, -33}。 */
    public static String at(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    public static Region fromEntry(RegionPayloads.Entry entry) {
        return new Region(RegionType.byOrdinal(entry.type()), entry.dimension(),
                entry.a(), entry.b());
    }

    /** 存档：{@code regions} = 每个玩家一串 {@code {type, dimension, a, b}}。 */
    public static final class Store extends net.minecraft.world.level.saveddata.SavedData {
        private final Map<UUID, List<Region>> regions = new LinkedHashMap<>();

        List<Region> regionsOf(UUID owner) {
            return List.copyOf(regions.getOrDefault(owner, List.of()));
        }

        void addRegion(UUID owner, Region region) {
            regions.computeIfAbsent(owner, ignored -> new ArrayList<>()).add(region);
            setDirty();
        }

        boolean removeRegion(UUID owner, int index) {
            List<Region> list = regions.get(owner);
            if (list == null || index < 0 || index >= list.size()) return false;
            list.remove(index);
            if (list.isEmpty()) regions.remove(owner);
            setDirty();
            return true;
        }

        /** 就地换掉第 {@code index} 条（改形状用；返回 {@code false} = 下标不在了）。 */
        boolean setRegion(UUID owner, int index, Region region) {
            List<Region> list = regions.get(owner);
            if (list == null || index < 0 || index >= list.size()) return false;
            list.set(index, region);
            setDirty();
            return true;
        }

        /** 清空某个玩家的全部选区（夹具复位 / 将来「一键清空」都用它）。 */
        public void clearOwner(UUID owner) {
            if (regions.remove(owner) != null) setDirty();
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            CompoundTag players = new CompoundTag();
            regions.forEach((owner, list) -> {
                ListTag entries = new ListTag();
                for (Region region : list) {
                    CompoundTag entry = new CompoundTag();
                    entry.putString("type", region.type().name().toLowerCase(Locale.ROOT));
                    entry.putString("dimension", region.dimension());
                    entry.putLong("a", region.a().asLong());
                    entry.putLong("b", region.b().asLong());
                    entries.add(entry);
                }
                players.put(owner.toString(), entries);
            });
            tag.put("players", players);
            return tag;
        }

        static Store load(CompoundTag tag, HolderLookup.Provider registries) {
            Store store = new Store();
            CompoundTag players = tag.getCompound("players");
            for (String key : players.getAllKeys()) {
                UUID owner;
                try {
                    owner = UUID.fromString(key);
                } catch (IllegalArgumentException ignored) {
                    continue;
                }
                List<Region> list = new ArrayList<>();
                ListTag entries = players.getList(key, Tag.TAG_COMPOUND);
                for (int index = 0; index < entries.size(); index++) {
                    CompoundTag entry = entries.getCompound(index);
                    RegionType type;
                    try {
                        type = RegionType.valueOf(
                                entry.getString("type").toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException ignored) {
                        continue;
                    }
                    list.add(new Region(type, entry.getString("dimension"),
                            BlockPos.of(entry.getLong("a")), BlockPos.of(entry.getLong("b"))));
                }
                if (!list.isEmpty()) store.regions.put(owner, list);
            }
            return store;
        }
    }
}
