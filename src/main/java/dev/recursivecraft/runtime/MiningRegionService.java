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

/** Mining regions use the common region gestures and source indices. */
public final class MiningRegionService {
    /** Each picked point uses normal reach; the completed region has no size/count cap. */
    private static final double REACH_SQR = 64.0 * 64.0;
    private static final String NAME_PREFIX = "挖掘区域 ";

    private record Selection(String dimension, BlockPos first, long expires) {
    }

    private static final Map<ServerPlayer, Selection> SELECTING = new WeakHashMap<>();
    private MiningRegionService() {
    }

    /** 新建的选区用「升级页当前那一档倍率」起步，别让玩家建完还要自己再拉一次条。 */
    private static int defaultSpeed(NetworkLinkerUpgradeData data){return 4;}

    public static CompoundTag act(ServerPlayer player, NetworkLinkerAccess.Handle handle,
                                  NetworkLinkerUpgradeData data, String action, String value, int index) {
        var regions = data.miningRegions();
        var response = new CompoundTag();
        String dimension = player.level().dimension().location().toString();
        long now = player.level().getGameTime();
        if(action.equals("settings")) {
            if(index>=0&&index<regions.size())dev.recursivecraft.content.MiningRegionMenu.open(player,index,regions.getCompound(index));
            return response;
        }
        if(action.equals("hotkey")) {
            int aimed=-1;double best=Double.MAX_VALUE;
            var eye=player.getEyePosition();var end=eye.add(player.getLookAngle().scale(32));
            for(int i=0;i<regions.size();i++){
                var region=regions.getCompound(i);if(!dimension.equals(region.getString("dimension")))continue;
                var point=RegionService.box(BlockPos.of(region.getLong("a")),BlockPos.of(region.getLong("b"))).clip(eye,end);
                if(point.isPresent()&&point.get().distanceToSqr(eye)<best){best=point.get().distanceToSqr(eye);aimed=i;}
            }
            if(aimed>=0){var region=regions.getCompound(aimed);region.putBoolean("enabled",!region.getBoolean("enabled"));}
            else {boolean any=false;for(var t:regions)any|=((CompoundTag)t).getBoolean("enabled");for(var t:regions)((CompoundTag)t).putBoolean("enabled",!any);}
            response.putBoolean("quiet",true);
        } else if (action.equals("begin")) {
            SELECTING.put(player, new Selection(dimension, null, now + 12000));
            response.putBoolean("selecting", true);
        } else if (action.equals("cancel")) {
            SELECTING.remove(player);
        } else if (action.equals("create")) {
            // 客户端把两角一起发过来（左键两角 + 右键空气 / 回车确定，照 zifeng 那套）
            {
                String[] parts = value.split(",");
                if (parts.length == 2) {
                    BlockPos a, b;
                    try {
                        a = BlockPos.of(Long.parseLong(parts[0]));
                        b = BlockPos.of(Long.parseLong(parts[1]));
                    } catch (NumberFormatException ignored) {
                        return response;
                    }
                    if (reachable(player, a, b) && inWorld(player, a, b)) {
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
                if (reachable(player, selection.first(), pos)
                        && inWorld(player, selection.first(), pos)) {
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
            if (action.equals("remove")) {
                var job=MiningJobs.get(player.server).job(player.getUUID(),region);
                if(!job.tool.getItem(0).isEmpty()||!job.empty()) {response.putString("feedback","请先取回工具，等待产物存入 AE 后再删除选区");response.putBoolean("failed",true);}
                else regions.remove(index);
            }
            else if(action.equals("whitelist"))region.putBoolean("whitelist",!region.getBoolean("whitelist"));
            else if(action.equals("filter_add")||action.equals("filter_carried")){
                var id=ResourceLocation.tryParse(value);var list=region.getList("filter",net.minecraft.nbt.Tag.TAG_STRING);
                if(id!=null&&net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(id)&&!id.equals(ResourceLocation.parse("minecraft:air"))
                        &&list.size()<64&&list.stream().noneMatch(t->t.getAsString().equals(value)))list.add(net.minecraft.nbt.StringTag.valueOf(value));
                region.put("filter",list);
                // A filter is a ghost marker: copying it never moves the cursor stack.
            } else if(action.equals("filter_remove")){
                var list=region.getList("filter",net.minecraft.nbt.Tag.TAG_STRING);list.removeIf(t->t.getAsString().equals(value));region.put("filter",list);
            }
            else if (action.equals("toggle")) region.putBoolean("enabled", !region.getBoolean("enabled"));
            else if (action.equals("rename") && !value.isBlank()) {
                region.putString("name", value.substring(0, Math.min(48, value.length())));
            } else if (action.equals("speed")) {
                // Server-authoritative rows per tick, bounded by the global scheduler.
                int requested;
                try {
                    requested = Integer.parseInt(value);
                } catch (NumberFormatException ignored) {
                    return response;
                }
                region.putInt("speed", Math.clamp(requested,1,256));
            } else if (java.util.Set.of("extend","shrink","extend16","shrink16").contains(action)) {
                // Shift + 滚轮 改形状：把「面向的那一面」涨 / 缩 1 格（几何复核与另外两份共用一套）
                if (!RegionService.resizeNbt(player, region,
                        net.minecraft.core.Direction.byName(value), (action.startsWith("extend") ? 1 : -1) * (action.endsWith("16") ? 16 : 1), Integer.MAX_VALUE)) {
                    response.putString("feedback",
                            "这一面到头了：玩家要站在选区里，每轴至少留 1 格，且不能超出世界边界");
                    response.putBoolean("failed", true);
                }
            }
        }
        data.setMiningRegions(regions);
        NetworkLinkerUpgradeRuntime.save(player, handle, data);
        // 每次动完都把世界渲染那份镜像推一遍：进选区模式时就能看到现有的绿框，建/删/改也立刻跟上。
        RegionService.syncMining(player);
        response.put("regions", regions);
        return response;
    }

    private static boolean reachable(ServerPlayer player, BlockPos a, BlockPos b) {
        // The first corner can be far away after walking to the second corner.
        return Math.min(a.distToCenterSqr(player.position()), b.distToCenterSqr(player.position())) <= REACH_SQR;
    }
    private static boolean inWorld(ServerPlayer player, BlockPos a, BlockPos b) {
        return !player.level().isOutsideBuildHeight(a) && !player.level().isOutsideBuildHeight(b)
                && player.level().getWorldBorder().isWithinBounds(a) && player.level().getWorldBorder().isWithinBounds(b);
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
        region.putBoolean("enabled", false);
        region.putUUID("id",java.util.UUID.randomUUID());
        region.putInt("speed", speed);
        return region;
    }

}
