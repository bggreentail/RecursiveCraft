package dev.recursivecraft.runtime;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;

public final class DemagnetRegionService {
    private record Selection(String dimension,BlockPos first,long expires) {}
    private static final Map<ServerPlayer,Selection> SELECTING=new WeakHashMap<>();
    public static CompoundTag act(ServerPlayer player,NetworkLinkerAccess.Handle handle,NetworkLinkerUpgradeData data,
                                  String action,String value,int index) {
        var regions=data.demagRegions();var response=new CompoundTag();
        String dimension=player.level().dimension().location().toString();
        long now=player.level().getGameTime();
        if(action.equals("begin") && regions.size()<64) {
            SELECTING.put(player,new Selection(dimension,null,now+12000));response.putBoolean("selecting",true);
        } else if(action.equals("cancel")) SELECTING.remove(player);
        else if(action.equals("create")) {
            // 客户端把两角一起发过来（左键两角 + **右键空气确定**，照 zifeng 那套）
            if(regions.size()<64) {
                String[] parts=value.split(",");
                if(parts.length==2) {
                    BlockPos a,b;
                    try{a=BlockPos.of(Long.parseLong(parts[0]));b=BlockPos.of(Long.parseLong(parts[1]));}
                    catch(NumberFormatException ignored){return response;}
                    boolean reachable=a.distToCenterSqr(player.position())<=64*64
                            && b.distToCenterSqr(player.position())<=64*64;
                    boolean sizeOk=Math.abs(a.getX()-b.getX())<128
                            && Math.abs(a.getY()-b.getY())<128 && Math.abs(a.getZ()-b.getZ())<128;
                    if(reachable && sizeOk) {
                        String defaultName="消磁区域 "+(regions.size()+1);
                        var region=new CompoundTag();region.putString("name",defaultName);
                        region.putString("dimension",dimension);
                        region.putLong("a",a.asLong());region.putLong("b",b.asLong());
                        region.putBoolean("enabled",true);regions.add(region);
                        response.putInt("created",regions.size()-1);
                        response.putString("created_name",defaultName);
                    }
                }
            }
            // 选完**不退出选区模式**：可以接着框下一个，直到按 ESC
            SELECTING.put(player,new Selection(dimension,null,now+12000));
            response.putBoolean("selecting",true);
        }
        else if(action.equals("point")) {
            var selection=SELECTING.get(player);
            if(selection==null || selection.expires()<now || !dimension.equals(selection.dimension())) {
                SELECTING.remove(player);return response;
            }
            BlockPos pos;
            try{pos=BlockPos.of(Long.parseLong(value));}catch(NumberFormatException ignored){return response;}
            if(pos.distToCenterSqr(player.position())>64*64 || !player.serverLevel().hasChunkAt(pos))return response;
            if(selection.first()==null) {
                SELECTING.put(player,new Selection(dimension,pos,now+12000));response.putBoolean("selecting",true);response.putLong("first",pos.asLong());
            } else {
                if(regions.size()<64) {
                    String defaultName="消磁区域 "+(regions.size()+1);
                    var region=new CompoundTag();region.putString("name",defaultName);
                    region.putString("dimension",dimension);region.putLong("a",selection.first().asLong());region.putLong("b",pos.asLong());
                    region.putBoolean("enabled",true);regions.add(region);
                    // 刚建好一个：告诉客户端「第几个、默认叫什么」，由它弹 AE 风格的命名面板。
                    response.putInt("created",regions.size()-1);
                    response.putString("created_name",defaultName);
                }
                // 选完**不退出选区模式**：清掉第一角、保留选择态，可以接着框下一个，直到按 ESC。
                SELECTING.put(player,new Selection(dimension,null,now+12000));
                response.putBoolean("selecting",true);
            }
        } else if(index>=0 && index<regions.size()) {
            if(action.equals("remove"))regions.remove(index);
            else if(action.equals("toggle"))regions.getCompound(index).putBoolean("enabled",!regions.getCompound(index).getBoolean("enabled"));
            else if(action.equals("rename") && !value.isBlank())regions.getCompound(index).putString("name",value.substring(0,Math.min(48,value.length())));
            // Shift + 滚轮 改形状：把「面向的那一面」涨 / 缩 1 格（几何复核与另外两份共用一套）
            else if(java.util.Set.of("extend","shrink","extend16","shrink16").contains(action)) {
                if(!RegionService.resizeNbt(player,regions.getCompound(index),
                        net.minecraft.core.Direction.byName(value),(action.startsWith("extend")?1:-1) * (action.endsWith("16")?16:1))) {
                    response.putString("feedback",
                            "这一面到头了：玩家要站在选区里，每轴至少留 1 格、边长不超过 128");
                    response.putBoolean("failed",true);
                }
            }
        }
        data.setDemagRegions(regions);data.clearDemag();NetworkLinkerUpgradeRuntime.save(player,handle,data);
        // ★ 每次动完消磁数据都把世界渲染那份镜像推一遍：进选区模式（begin）时客户端就能看到
        // 现有的粉红框；建完/删完也立刻跟着变，不然镜像是登录那一刻的老快照。
        RegionService.syncMagnet(player);
        response.put("regions",regions);return response;
    }
}
