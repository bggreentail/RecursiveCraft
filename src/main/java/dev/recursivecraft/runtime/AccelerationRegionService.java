package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;

/**
 * 加速选区 —— 照 {@link DemagnetRegionService} 那份「磁铁禁区」逐条复刻的**第三个选区来源**
 * （规范 03 §4「新增一种选区要动哪些地方」）：
 *
 * <ul>
 *   <li><b>数据源</b>：跟物品（升级 NBT 里的 {@code accel_regions}），与磁铁禁区同构但键名分开；</li>
 *   <li><b>类型</b>：{@code RegionType.ACCELERATION}（浅绿），不进木棍的 {@code SELECTABLE}；</li>
 *   <li><b>线格式 / 镜像</b>：复用 {@code Entry}，镜像走 {@code RegionPayloads.AccelState}；</li>
 *   <li><b>可见性</b>：与磁铁禁区一致 —— <b>只在选区模式里可见</b>（常驻挂一圈绿框会烦）；</li>
 *   <li><b>手势</b>：完全照旧（左键角一 / 右键角二 / 右键空气或回车确定 / ESC 退出）；</li>
 *   <li><b>多出来的一条</b>：每条选区带自己的 <b>加速倍率</b>（管理列表里那根加速条），
 *       存取走 {@code action="speed"}，值一样归一到 2 的幂、夹在 JDT 上限内。</li>
 * </ul>
 *
 * <p>面板与删除 / 改名面板都与磁铁禁区<b>共用同一套</b>（规范 03 §4-8：别另写一套），
 * 只有「当前在操作哪份列表」这个字符串不同（{@code accel_region} / {@code demagnet}）。
 */
public final class AccelerationRegionService {
    /** 一份列表的上限，与磁铁禁区 / 玩家级选区同口径。 */
    private static final int MAX_REGIONS = RegionService.MAX_REGIONS;
    private static final double REACH_SQR = 64.0 * 64.0;
    private static final int MAX_EDGE = 128;
    /** 选区列表里那条默认名。 */
    private static final String NAME_PREFIX = "加速区域 ";
    /** 新建选区的默认倍率下限（真正的默认值取升级页当前的倍率，见 {@link #defaultSpeed}）。 */
    private static final int MIN_SPEED = 2;
    /**
     * 单条选区一次最多收多少台机器。
     *
     * <p>纯粹是兜底：选区可以框到 128³，理论上能罩住成千上万个方块实体，
     * 每 5 tick 逐块实体解析一遍会明显吃掉服务端时间。正常用法（一间厂房）远达不到这个数。
     */
    private static final int MAX_TARGETS_PER_REGION = 256;

    private record Selection(String dimension, BlockPos first, long expires) {
    }

    private static final Map<ServerPlayer, Selection> SELECTING = new WeakHashMap<>();
    private record RandomArea(ResourceLocation dimension,BlockPos min,BlockPos max) { }
    private static final class RandomScan {
        final Map<RandomArea,RegionRandomTickIndex> indexes=new java.util.HashMap<>();
        int nextRegion;
    }
    private static final Map<ServerPlayer,RandomScan> RANDOM_SCANS=new WeakHashMap<>();
    static void clearTargetCache(){RANDOM_SCANS.clear();}
    static boolean contains(net.minecraft.nbt.ListTag regions,ServerLevel level,BlockPos pos) {
        for(var value:regions)if(value instanceof CompoundTag region&&region.getBoolean("enabled")
                &&region.getString("dimension").equals(level.dimension().location().toString())) {
            var a=BlockPos.of(region.getLong("a"));var b=BlockPos.of(region.getLong("b"));
            if(pos.getX()>=Math.min(a.getX(),b.getX())&&pos.getX()<=Math.max(a.getX(),b.getX())
                    &&pos.getY()>=Math.min(a.getY(),b.getY())&&pos.getY()<=Math.max(a.getY(),b.getY())
                    &&pos.getZ()>=Math.min(a.getZ(),b.getZ())&&pos.getZ()<=Math.max(a.getZ(),b.getZ()))return true;
        }return false;
    }

    private AccelerationRegionService() {
    }

    /** 新建的选区用「升级页当前那一档倍率」起步，别让玩家建完还要自己再拉一次条。 */
    private static int defaultSpeed(NetworkLinkerUpgradeData data) {
        return ExperienceAccelerationService.clampFactor(
                Math.max(MIN_SPEED, data.accelerationMultiplier()));
    }

    public static CompoundTag act(ServerPlayer player, NetworkLinkerAccess.Handle handle,
                                  NetworkLinkerUpgradeData data, String action, String value, int index) {
        var regions = data.accelRegions();
        var response = new CompoundTag();
        String dimension = player.level().dimension().location().toString();
        long now = player.level().getGameTime();
        if (action.equals("begin") && regions.size() < MAX_REGIONS) {
            SELECTING.put(player, new Selection(dimension, null, now + 12000));
            response.putBoolean("selecting", true);
        } else if (action.equals("cancel")) {
            SELECTING.remove(player);
        } else if (action.equals("create")) {
            // 客户端把两角一起发过来（左键两角 + 右键空气 / 回车确定，照 zifeng 那套）
            if (regions.size() < MAX_REGIONS) {
                String[] parts = value.split(",");
                if (parts.length == 2) {
                    BlockPos a, b;
                    try {
                        a = BlockPos.of(Long.parseLong(parts[0]));
                        b = BlockPos.of(Long.parseLong(parts[1]));
                    } catch (NumberFormatException ignored) {
                        return response;
                    }
                    if (reachable(player, a, b) && inSize(a, b)) {
                        regions.add(newRegion(regions.size(), dimension, a, b, defaultSpeed(data)));
                        response.putInt("created", regions.size() - 1);
                        response.putString("created_name", defaultName(regions.size() - 1));
                    }
                }
            }
            // 选完**不退出选区模式**：可以接着框下一个，直到按 ESC
            SELECTING.put(player, new Selection(dimension, null, now + 12000));
            response.putBoolean("selecting", true);
        } else if (action.equals("point")) {
            Selection selection = SELECTING.get(player);
            if (selection == null || selection.expires() < now || !dimension.equals(selection.dimension())) {
                SELECTING.remove(player);
                return response;
            }
            BlockPos pos;
            try {
                pos = BlockPos.of(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                return response;
            }
            if (pos.distToCenterSqr(player.position()) > REACH_SQR || !player.serverLevel().hasChunkAt(pos)) {
                return response;
            }
            if (selection.first() == null) {
                SELECTING.put(player, new Selection(dimension, pos, now + 12000));
                response.putBoolean("selecting", true);
                response.putLong("first", pos.asLong());
            } else {
                if (regions.size() < MAX_REGIONS && reachable(player, selection.first(), pos)
                        && inSize(selection.first(), pos)) {
                    regions.add(newRegion(regions.size(), dimension, selection.first(), pos, defaultSpeed(data)));
                    // 刚建好一个：告诉客户端「第几个、默认叫什么」，由它弹 AE 风格的命名面板。
                    response.putInt("created", regions.size() - 1);
                    response.putString("created_name", defaultName(regions.size() - 1));
                }
                // 清掉第一角、保留选择态，可以接着框下一个，直到按 ESC。
                SELECTING.put(player, new Selection(dimension, null, now + 12000));
                response.putBoolean("selecting", true);
            }
        } else if (index >= 0 && index < regions.size()) {
            CompoundTag region = regions.getCompound(index);
            if (action.equals("remove")) regions.remove(index);
            else if (action.equals("toggle")) region.putBoolean("enabled", !region.getBoolean("enabled"));
            else if (action.equals("rename") && !value.isBlank()) {
                region.putString("name", value.substring(0, Math.min(48, value.length())));
            } else if (action.equals("speed")) {
                // 管理列表里那根加速条：值一样归一到「2 的幂、不超过 JDT 上限」
                int requested;
                try {
                    requested = Integer.parseInt(value);
                } catch (NumberFormatException ignored) {
                    return response;
                }
                region.putInt("speed", ExperienceAccelerationService.clampFactor(requested));
            } else if (java.util.Set.of("extend","shrink","extend16","shrink16").contains(action)) {
                // Shift + 滚轮 改形状：把「面向的那一面」涨 / 缩 1 格（几何复核与另外两份共用一套）
                if (!RegionService.resizeNbt(player, region,
                        net.minecraft.core.Direction.byName(value), (action.startsWith("extend") ? 1 : -1) * (action.endsWith("16") ? 16 : 1))) {
                    response.putString("feedback",
                            "这一面到头了：玩家要站在选区里，每轴至少留 1 格、边长不超过 128");
                    response.putBoolean("failed", true);
                }
            }
        }
        data.setAccelRegions(regions);
        NetworkLinkerUpgradeRuntime.save(player, handle, data);
        // 每次动完都把世界渲染那份镜像推一遍：进选区模式时就能看到现有的绿框，建/删/改也立刻跟上。
        RegionService.syncAccel(player);
        response.put("regions", regions);
        return response;
    }

    private static boolean reachable(ServerPlayer player, BlockPos a, BlockPos b) {
        return a.distToCenterSqr(player.position()) <= REACH_SQR
                && b.distToCenterSqr(player.position()) <= REACH_SQR;
    }

    private static boolean inSize(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) < MAX_EDGE
                && Math.abs(a.getY() - b.getY()) < MAX_EDGE
                && Math.abs(a.getZ() - b.getZ()) < MAX_EDGE;
    }

    private static String defaultName(int ordinal) {
        return NAME_PREFIX + (ordinal + 1);
    }

    private static CompoundTag newRegion(int ordinal, String dimension, BlockPos a, BlockPos b, int speed) {
        CompoundTag region = new CompoundTag();
        region.putString("name", defaultName(ordinal));
        region.putString("dimension", dimension);
        region.putLong("a", a.asLong());
        region.putLong("b", b.asLong());
        region.putBoolean("enabled", true);
        region.putInt("speed", speed);
        return region;
    }

    /* ═════════════════ 消费端：选区内的机器持续加速 ═════════════════ */

    /** 一台要持续加速的机器：它所在的维度 / 坐标 / 这条选区给它的倍率。 */
    public record Target(ServerLevel level, BlockPos pos, int factor) {
    }

    /**
     * 该玩家**所有启用中的加速选区**里、当前能加速的机器。
     *
     * <p>由 {@link OrderAccelerationService#follow} 每 5 tick 调一次，结果并进它那份
     * 「保留白名单」里 —— 两份加速（订单那条、选区这条）共用 {@code retainContinuous}，
     * 必须一次算全再收口，否则两边会互相把对方刚挂上的加速撤掉。
     *
     * <p>方块实体沿用 {@link MachineAccelerationRunner#resolve} 的真实更新路径。
     * 普通作物和树苗没有方块实体，另以共享预算增量扫描已加载区块节并轮转候选，
     * 不强制加载区块，也不在一次调用中遍历整个长方体。
     */
    public static List<Target> targets(ServerPlayer player, NetworkLinkerUpgradeData data) {
        var regions = data.accelRegions();
        if (regions.isEmpty()) {RANDOM_SCANS.remove(player);return List.of();}
        MinecraftServer server = player.server;
        List<Target> result = new ArrayList<>();
        var scan=RANDOM_SCANS.computeIfAbsent(player,p->new RandomScan());
        var randomBudget=new RegionRandomTickIndex.Budget();
        java.util.Set<RandomArea> kept=new java.util.HashSet<>();
        for (int offset = 0; offset < regions.size(); offset++) {
            int index=Math.floorMod(scan.nextRegion+offset,regions.size());
            CompoundTag region = regions.getCompound(index);
            if (!region.getBoolean("enabled")) continue;
            ResourceLocation id = ResourceLocation.tryParse(region.getString("dimension"));
            if (id == null) continue;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, id));
            if (level == null) continue;
            BlockPos a = BlockPos.of(region.getLong("a"));
            BlockPos b = BlockPos.of(region.getLong("b"));
            BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                    Math.min(a.getZ(), b.getZ()));
            BlockPos max = new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()),
                    Math.max(a.getZ(), b.getZ()));
            int factor = ExperienceAccelerationService.clampFactor(
                    region.contains("speed") ? region.getInt("speed") : MIN_SPEED);
            int before = result.size();
            for (int cx = min.getX() >> 4; cx <= (max.getX() >> 4); cx++) {
                for (int cz = min.getZ() >> 4; cz <= (max.getZ() >> 4); cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) continue;
                    for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                        if (result.size() - before >= MAX_TARGETS_PER_REGION) break;
                        BlockPos pos = entry.getKey();
                        if (pos.getX() < min.getX() || pos.getX() > max.getX()
                                || pos.getY() < min.getY() || pos.getY() > max.getY()
                                || pos.getZ() < min.getZ() || pos.getZ() > max.getZ()) continue;
                        if (MachineAccelerationRunner.resolve(player, level, pos) == null) continue;
                        result.add(new Target(level, pos, factor));
                    }
                }
            }
            // Crops have no BlockEntity: enumerating the chunk's BE map can
            // never find them, despite the shared runner supporting randomTick.
            var area=new RandomArea(id,min,max);kept.add(area);
            var random=scan.indexes.computeIfAbsent(area,aKey->new RegionRandomTickIndex());
            random.discover(level,min,max,randomBudget);
            int inspected=Math.min(random.positions.size(),MAX_TARGETS_PER_REGION*4);
            while(inspected-->0&&result.size()-before<MAX_TARGETS_PER_REGION) {
                var pos=random.positions.removeFirst();
                if(!level.hasChunkAt(pos)||!RegionHarvestService.candidate(level.getBlockState(pos)))continue;
                random.positions.add(pos);
                if(MachineAccelerationRunner.resolve(player,level,pos)!=null||RegionHarvestService.harvestable(level.getBlockState(pos)))result.add(new Target(level,pos,factor));
            }
        }
        scan.indexes.keySet().retainAll(kept);scan.nextRegion=(scan.nextRegion+1)%regions.size();
        return result;
    }
}
