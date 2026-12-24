package dev.recursivecraft.runtime;

import java.util.HashSet;
import java.util.Map;
import java.util.WeakHashMap;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FlowingFluid;

/** Holds only successfully drained, authorized cells dry while their absorber remains active. */
public final class FluidDrainGuard {
    private static final Map<NetworkLinkerUpgradeData,Area> AREAS=new WeakHashMap<>();
    private static final class Area {
        ServerLevel level;BlockPos center;String filter;long expires;
        final java.util.Set<Long> cleared=new HashSet<>();
    }
    public static void refresh(NetworkLinkerUpgradeData data,ServerPlayer player,int radius) {
        Area area=AREAS.computeIfAbsent(data,ignored->new Area());
        if(area.level!=player.serverLevel() || !data.fluidFilter().equals(area.filter))area.cleared.clear();
        area.level=player.serverLevel();area.filter=data.fluidFilter();area.expires=area.level.getGameTime()+2;
        BlockPos center=player.blockPosition();
        if(!center.equals(area.center))area.cleared.removeIf(p->!within(BlockPos.of(p),center,radius));
        area.center=center;
    }
    public static boolean within(BlockPos pos,BlockPos center,int radius) {
        return Math.abs(pos.getX()-center.getX())<=radius && Math.abs(pos.getY()-center.getY())<=radius
                && Math.abs(pos.getZ()-center.getZ())<=radius;
    }
    public static void drained(NetworkLinkerUpgradeData data,BlockPos pos) {
        Area area=AREAS.get(data);if(area!=null)area.cleared.add(pos.asLong());
    }
    public static boolean blocks(ServerLevel level,BlockPos target,Fluid fluid) {
        if(MiningJobs.blocksFluid(level,target))return true;
        if(AREAS.isEmpty())return false;
        Fluid source=fluid instanceof FlowingFluid flowing?flowing.getSource():fluid;
        String wire=null;
        for(Area area:AREAS.values()) {
            if(area.level!=level || area.expires<level.getGameTime() || !area.cleared.contains(target.asLong()))continue;
            if(area.filter.isBlank())return true;
            if(wire==null)wire=CraftResource.fluid(source).wire();
            if(area.filter.equals(wire))return true;
        }
        return false;
    }
    public static void clean() {AREAS.values().removeIf(area->area.level==null || area.expires<area.level.getGameTime());}
    public static void clear() {AREAS.clear();}
}
