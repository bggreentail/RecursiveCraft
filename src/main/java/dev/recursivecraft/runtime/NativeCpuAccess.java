package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.*;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import java.lang.reflect.InvocationTargetException;

/** Version-scoped optional adapters. Submission always goes through the machine's real scheduler. */
public final class NativeCpuAccess {
    static final String ADV = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU";
    static final String ECO = "cn.dancingsnow.neoecoae.api.me.ECOCraftingCPU";
    private NativeCpuAccess() { }

    static boolean supported(ICraftingCPU cpu) {
        return cpu instanceof CraftingCPUCluster || cpu.getClass().getName().equals(ADV)
                || cpu.getClass().getName().equals(ECO);
    }
    static Object cluster(ICraftingCPU cpu) {
        if (cpu instanceof CraftingCPUCluster) return cpu;
        if (cpu.getClass().getName().equals(ECO)) return call(cpu, "getCluster");
        if (cpu.getClass().getName().equals(ADV)) {
            try { var f = cpu.getClass().getDeclaredField("cluster"); f.setAccessible(true); return f.get(cpu); }
            catch (ReflectiveOperationException e) { throw new IllegalStateException("Unsupported AdvancedAE CPU", e); }
        }
        return null;
    }
    public static boolean split(ICraftingCPU cpu) {
        return cpu.getClass().getName().equals(ADV) || cpu.getClass().getName().equals(ECO);
    }
    static boolean pool(ICraftingCPU cpu) {
        if (!split(cpu)) return false;
        return cpu.getClass().getName().equals(ADV)
                ? call(cluster(cpu), "getRemainingCapacityCPU") == cpu : call(cpu, "getPlan") == null;
    }
    static Object logic(ICraftingCPU cpu) {
        if (cpu instanceof CraftingCPUCluster standard) return standard.craftingLogic;
        if (cpu.getClass().getName().equals(ECO)) return call(cpu, "getLogic");
        try { return cpu.getClass().getField("craftingLogic").get(cpu); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException("Unsupported CPU receipt interface", e); }
    }
    static ICraftingSubmitResult submit(IGrid grid, ICraftingCPU cpu, ICraftingPlan plan, IActionSource source) {
        // AdvancedAE's CraftingService mixin ignores an AdvCraftingCPU target. Address its owning cluster directly.
        Object cluster = cluster(cpu);
        if (cluster instanceof CraftingCPUCluster standard) return standard.submitJob(grid, plan, source, null);
        return (ICraftingSubmitResult) invoke(cluster, "submitJob",
                new Class<?>[]{IGrid.class, ICraftingPlan.class, IActionSource.class, ICraftingRequester.class},
                grid, plan, source, null);
    }
    static long waiting(ICraftingCPU cpu, AEKey key) {
        return (long) invoke(logic(cpu), "getWaitingFor", new Class<?>[]{AEKey.class}, key);
    }
    static void receipt(ICraftingCPU cpu, AEKey key, long amount) {
        // Direct delivery, never a storage insertion: no token can enter a real inventory.
        invoke(logic(cpu), "insert", new Class<?>[]{AEKey.class, long.class, Actionable.class}, key, amount, Actionable.MODULATE);
    }
    static String identity(ICraftingCPU cpu) {
        Object cluster = cluster(cpu);
        if (cluster == null) return "";
        Object location;
        Object level;
        if (cpu.getClass().getName().equals(ECO)) {
            var controller = call(cluster, "getController");
            location = call(controller, "getBlockPos"); level = call(controller, "getLevel");
        } else { location = call(cluster, "getBoundsMin"); level = call(cluster, "getLevel"); }
        var world = (net.minecraft.world.level.Level) level;
        String base = cpu.getClass().getName() + ":" + world.dimension().location() + ":" + location;
        if (pool(cpu)) return base + ":pool";
        if (cpu.getClass().getName().equals(ADV)) {
            try { var field = cpu.getClass().getDeclaredField("uniqueId"); field.setAccessible(true); return base + ":" + field.get(cpu); }
            catch (ReflectiveOperationException ex) { throw new IllegalStateException("AdvancedAE child identity unavailable", ex); }
        }
        if (cpu.getClass().getName().equals(ECO)) {
            var owner = call(cpu, "getOwner");
            var children = (Object[])call(owner, "getCpus");
            for (int i=0;i<children.length;i++) if (children[i]==cpu) return base + ":" + call(owner,"getBlockPos") + ":" + i;
        }
        return base;
    }
    private static Object call(Object object, String method) { return invoke(object, method, new Class<?>[0]); }
    private static Object invoke(Object object, String name, Class<?>[] signature, Object... args) {
        try { return object.getClass().getMethod(name, signature).invoke(object, args); }
        catch (InvocationTargetException e) { throw new IllegalStateException("CPU adapter failed: " + name, e.getCause()); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException("CPU adapter unavailable: " + name, e); }
    }
}
