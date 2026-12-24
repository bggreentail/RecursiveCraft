package dev.recursivecraft.runtime;

import dev.recursivecraft.config.RecursiveCraftConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Shared soft deadline across all dimensions; each machine also bounds its own quantum. */
@EventBusSubscriber(modid = "recursivecraft")
public final class PerformanceWorkScheduler {
    private static final CoalescingWorkQueue<BlockEntity> QUEUE = new CoalescingWorkQueue<>();
    private record ExtraWork(Runnable action,long tick) {}
    private static final java.util.Map<BlockEntity,ExtraWork> EXTRA=new java.util.WeakHashMap<>();
    private static MinecraftServer currentServer;
    private static long tickStart;
    private static double averageMs;
    private static long lastWorkNanos;
    private static int lastCompleted;

    private PerformanceWorkScheduler() { }

    public static void submit(BlockEntity machine, Runnable work) {
        if (!(machine.getLevel() instanceof ServerLevel level) || machine.isRemoved()) return;
        if (currentServer != level.getServer()) {
            QUEUE.clear();
            EXTRA.clear();
            currentServer = level.getServer();
        }
        Runnable guarded=() -> {
            if (!machine.isRemoved() && level.hasChunkAt(machine.getBlockPos())
                    && level.getBlockEntity(machine.getBlockPos()) == machine) work.run();
        };
        EXTRA.put(machine,new ExtraWork(guarded,level.getGameTime()));
        QUEUE.submit(machine, guarded);
    }

    public static void cancel(BlockEntity machine) { QUEUE.cancel(machine);EXTRA.remove(machine); }

    public static Runnable extraWork(BlockEntity machine) {
        ExtraWork work=EXTRA.get(machine);
        return work==null || machine.getLevel()==null || machine.getLevel().getGameTime()-work.tick()>1 ? null : work.action();
    }

    @SubscribeEvent
    public static void beforeTick(ServerTickEvent.Pre event) { tickStart = System.nanoTime(); }

    @SubscribeEvent
    public static void afterTick(ServerTickEvent.Post event) {
        if(event.getServer().overworld().getGameTime()%20==0)
            EXTRA.entrySet().removeIf(entry->entry.getKey().isRemoved() || entry.getKey().getLevel()==null
                    || entry.getKey().getLevel().getGameTime()-entry.getValue().tick()>2);
        long start = System.nanoTime();
        double scale = !RecursiveCraftConfig.ADAPTIVE_MACHINE_BUDGET.get() ? 1
                : averageMs > 45 ? .25 : averageMs > 35 ? .6 : 1;
        long budget = (long) (RecursiveCraftConfig.MACHINE_WORK_MICROS.get() * 1000L * scale);
        lastCompleted = QUEUE.drain(RecursiveCraftConfig.MACHINE_QUANTA_PER_TICK.get(),
                start + budget, System::nanoTime);
        lastWorkNanos = System.nanoTime() - start;
        if (tickStart != 0) averageMs += ((System.nanoTime() - tickStart) / 1_000_000.0 - averageMs) * .05;
    }

    public static String summary() {
        return "机器待调度：" + QUEUE.size() + "，上次执行：" + lastCompleted
                + "，工作耗时：" + String.format(java.util.Locale.ROOT, "%.2f", lastWorkNanos / 1_000_000.0)
                + " ms，采样 Tick：" + String.format(java.util.Locale.ROOT, "%.2f", averageMs) + " ms";
    }

    /** 平滑后的服务端单刻耗时（毫秒）；加速预算据此自适应收缩，别让加速把 TPS 拖垮。 */
    public static double smoothedTickMs() {
        return averageMs;
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        QUEUE.clear(); EXTRA.clear(); currentServer = null; averageMs = 0; tickStart = 0;
        FluidDrainGuard.clear();
        lastWorkNanos = 0; lastCompleted = 0;
    }
}
