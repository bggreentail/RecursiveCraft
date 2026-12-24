package dev.recursivecraft.runtime;

import dev.recursivecraft.network.PowerInfoPayloads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Subscriber-only snapshots of native generation and delivered energy. */
@EventBusSubscriber(modid = "recursivecraft")
public final class PowerInfoService {
    /** 扫描半径（方块）：以玩家为中心，只看已加载区块。 */
    public static final int RADIUS = 64;
    /** 推帧间隔：1 秒（与折线图一个采样点对齐）。 */
    private static final int PUSH_TICKS = 20;
    /** 单帧最多带几行（按功率排序取前几台）；汇总仍然是全部机器。 */
    private static final int MAX_ROWS = 4_096;
    private static final Set<UUID> OPEN = new HashSet<>();

    private PowerInfoService() {
    }

    public static void setOpen(ServerPlayer player, boolean open) {
        if (open && !(player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu)) return;
        if (open && !OPEN.add(player.getUUID())) return;
        if (!open) OPEN.remove(player.getUUID());
        if (open) send(player);
        if (OPEN.isEmpty()) PowerGridMeter.clear();
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        if (OPEN.isEmpty()) return;
        if (event.getServer().getTickCount() % PUSH_TICKS != 0) return;
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            if (OPEN.contains(player.getUUID())) {
                if (player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu) send(player);
                else OPEN.remove(player.getUUID());
            }
        }
        if (OPEN.isEmpty()) PowerGridMeter.clear();
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        OPEN.remove(event.getEntity().getUUID());
        if (OPEN.isEmpty()) PowerGridMeter.clear();
    }

    @SubscribeEvent
    public static void stop(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        OPEN.clear();
        PowerGridMeter.clear();
    }

    private static void send(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        List<PowerGridMeter.Device> devices = new ArrayList<>(
                PowerGridMeter.devices(level, center, RADIUS));
        PowerGridMeter.Totals totals = PowerGridMeter.totals(devices);
        devices.sort(Comparator.comparingDouble((PowerGridMeter.Device device) ->
                Double.isFinite(device.generation()) ? device.generation() : Double.isFinite(device.consumption()) ? device.consumption() : -1).reversed());
        List<PowerInfoPayloads.Row> rows = new ArrayList<>();
        for (PowerGridMeter.Device device : devices) {
            boolean generator = device.kind() == PowerGridMeter.Kind.GENERATOR;
            rows.add(new PowerInfoPayloads.Row(device.pos().asLong(),
                    BuiltInRegistries.BLOCK.getKey(level.getBlockState(device.pos()).getBlock()).toString(),
                    generator ? 0 : device.kind()==PowerGridMeter.Kind.CONSUMER ? 1 : 2,
                    generator ? device.generation() : device.consumption(),
                    device.reportedRate(),
                    device.stored(), device.capacity(), device.rateOut(), device.source(),device.input(),device.prediction(),device.predictionBasis(),device.unit(),device.fePerUnit()));
        }
        int inputs=0,unknown=totals.unknown();double generation=totals.generation(),output=totals.output();long stored=totals.stored(),capacity=totals.capacity();
        for(int x=(center.getX()-RADIUS)>>4;x<=(center.getX()+RADIUS)>>4;x++)for(int z=(center.getZ()-RADIUS)>>4;z<=(center.getZ()+RADIUS)>>4;z++){
            var chunk=level.getChunkSource().getChunkNow(x,z);if(chunk==null)continue;
            for(var be:chunk.getBlockEntities().values())if(be instanceof dev.recursivecraft.content.PowerNodeBlockEntity n&&n.input()&&!n.isRemoved()&&n.getBlockPos().distSqr(center)<=(long)RADIUS*RADIUS){
                inputs++;if(Double.isFinite(n.inputRate()))generation+=n.inputRate();else unknown++;
                if(Double.isFinite(n.outputRate()))output+=n.outputRate();
                stored=safeAdd(stored,n.stored());capacity=safeAdd(capacity,dev.recursivecraft.content.PowerNodeBlockEntity.CAPACITY);
                rows.add(new PowerInfoPayloads.Row(n.getBlockPos().asLong(),"recursivecraft:power_input",0,n.inputRate(),Double.NaN,n.stored(),dev.recursivecraft.content.PowerNodeBlockEntity.CAPACITY,n.outputRate(),"recursivecraft:power_input",n.inputRate(),Double.NaN,"unknown","FE",1,n.customName()));
            }
        }
        rows.sort(Comparator.comparingDouble((PowerInfoPayloads.Row r)->Double.isFinite(r.rate())?r.rate():-1).reversed());
        if(rows.size()>MAX_ROWS)rows=new ArrayList<>(rows.subList(0,MAX_ROWS));
        PacketDistributor.sendToPlayer(player, new PowerInfoPayloads.Snapshot(
                RADIUS, totals.machines()+inputs, totals.generators()+inputs, totals.consumers(),
                generation, totals.consumption(), stored, capacity, rows, output, unknown,totals.prediction(),totals.predicted()));
    }
    private static long safeAdd(long a,long b){return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b;}
}
