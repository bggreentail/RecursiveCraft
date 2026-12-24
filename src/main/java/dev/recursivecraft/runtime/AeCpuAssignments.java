package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import java.util.*;

/** Runtime lookup supplements native jobs; only alpha is a mod-owned allocation. */
final class AeCpuAssignments {
    private record Assignment(IGrid grid, ICraftingCPU cpu, CraftOrder order) { }
    private static final Map<UUID, Assignment> ASSIGNED = new HashMap<>();
    private static final Map<UUID, Long> MISSING_SINCE = new HashMap<>();
    private AeCpuAssignments() { }
    static void retain(Set<UUID> active) {
        for (UUID id : List.copyOf(ASSIGNED.keySet())) if (!active.contains(id)) release(id);
        MISSING_SINCE.keySet().retainAll(active);
    }
    static boolean canRunNow(IGrid grid, long bytes, boolean ignored) {
        if (bytes <= AeCraftingCapacity.BASE_STORAGE && !claimedBase(grid)) return true;
        return AeCraftingCapacity.cpus(grid).stream().anyMatch(c -> NativeCpuAccess.supported(c.nativeCpu())
                && !c.busy() && c.storage() >= bytes);
    }
    /** A single order must fit one free native CPU or the unclaimed alpha slot. */
    static long availableStorage(IGrid grid) {
        return availableStorage(AeCraftingCapacity.cpus(grid), !claimedBase(grid));
    }
    static long availableStorage(List<AeCraftingCapacity.Cpu> cpus, boolean baseAvailable) {
        long nativeBytes = cpus.stream()
                .filter(c -> NativeCpuAccess.supported(c.nativeCpu()) && !c.busy())
                .mapToLong(AeCraftingCapacity.Cpu::storage).max().orElse(0);
        return Math.max(baseAvailable ? AeCraftingCapacity.BASE_STORAGE : 0, nativeBytes);
    }
    static int lanes(CraftOrder order, IGrid grid) { return lanes(order, grid, false, "", false); }
    static int lanes(CraftOrder order, IGrid grid, boolean manual, String selected) {
        return lanes(order, grid, manual, selected, false);
    }
    static int lanes(CraftOrder order, IGrid grid, boolean manual, String selected, boolean ignored) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        var player = server == null ? null : server.getPlayerList().getPlayer(order.owner());
        return lanes(order, grid, manual, selected, player == null ? IActionSource.empty() : IActionSource.ofPlayer(player));
    }
    static int lanes(CraftOrder order, IGrid grid, boolean manual, String selected, IActionSource source) {
        reconcile(grid);
        long bytes = order.storageBytes() > 0 ? order.storageBytes() : AeCraftingCapacity.requiredBytes(order.steps());
        if (order.nativeGeneration() != null) {
            ICraftingCPU cpu = find(grid, order);
            if (cpu != null) {
                observed(order, grid, cpu); ASSIGNED.put(order.id(), new Assignment(grid, cpu, order));
                acknowledge(order, cpu);
                return order.status() == CraftOrder.Status.PAUSED ? 0 : lanes(cpu);
            }
            missing(order, grid);
            return 0;
        }
        var old = ASSIGNED.get(order.id());
        if (old != null && old.grid() == grid && old.cpu() == null) return 1;
        if (manual && (selected == null || selected.isEmpty()) && claimBase(order, grid, bytes)) return 1;
        var cpus = new ArrayList<>(AeCraftingCapacity.cpus(grid));
        cpus.sort(Comparator.<AeCraftingCapacity.Cpu>comparingInt(c -> manual && c.id().equals(selected) ? 0 : 1)
                .thenComparing(Comparator.comparingLong(AeCraftingCapacity.Cpu::storage).reversed()));
        for (var candidate : cpus) {
            if (candidate.busy() || candidate.storage() < bytes || !NativeCpuAccess.supported(candidate.nativeCpu())) continue;
            int baseline = order.completedSteps(), remaining = order.steps().size() - baseline;
            if (remaining <= 0) return 1;
            order.nativeJob(UUID.randomUUID(), baseline, remaining, candidate.name());
            order.nativeCpu(candidate.id(), false);
            var plan = new NativeOrderPlan(new GenericStack(NativeOrderPlan.key(order), remaining), bytes);
            var result = NativeCpuAccess.submit(grid, candidate.nativeCpu(), plan, source);
            if (!result.successful()) { order.clearNativeJob(); continue; }
            ICraftingCPU actual = find(grid, order);
            if (actual != null) {
                observed(order, grid, actual);
                ASSIGNED.put(order.id(), new Assignment(grid, actual, order)); return lanes(actual);
            }
            return 0; // Keep generation while the service refreshes its CPU list.
        }
        return claimBase(order, grid, bytes) ? 1 : 0;
    }
    private static int lanes(ICraftingCPU cpu) { return cpu.getCoProcessors() == Integer.MAX_VALUE
            ? Integer.MAX_VALUE : Math.max(0, cpu.getCoProcessors()) + 1; }
    static ICraftingCPU find(IGrid grid, CraftOrder order) {
        if (order.nativeGeneration() == null) return null;
        var key = NativeOrderPlan.key(order);
        for (var cpu : grid.getCraftingService().getCpus()) {
            var status = cpu.getJobStatus();
            if (status != null && key.equals(status.crafting().what())) return cpu;
        }
        return null;
    }
    static void acknowledge(CraftOrder order, ICraftingCPU cpu) {
        var key = NativeOrderPlan.key(order);
        long waiting = NativeCpuAccess.waiting(cpu, key);
        long confirmed = order.nativeTotal() - waiting;
        long actual = Math.max(0, order.completedSteps() - order.nativeBaseline());
        if (confirmed > actual) {
            order.waitFor(CraftOrder.Status.PAUSED, "order.recursivecraft.native_receipt_mismatch", 0); return;
        }
        long delta = Math.min(waiting, actual - confirmed);
        if (delta > 0) NativeCpuAccess.receipt(cpu, key, delta);
    }
    static void sync(CraftOrder order, IGrid grid) {
        if (order.nativeGeneration() == null) return;
        var cpu = find(grid, order);
        if (cpu != null) {
            observed(order, grid, cpu);
            if (order.status() == CraftOrder.Status.CANCELLED || order.status() == CraftOrder.Status.ERROR) cpu.cancelJob();
            else acknowledge(order, cpu);
        } else if (!order.terminal()) {
            missing(order, grid);
        }
        if (order.terminal() && (cpu == null || !cpu.isBusy())) {
            order.clearNativeJob(); ASSIGNED.remove(order.id()); MISSING_SINCE.remove(order.id());
        }
    }
    private static void observed(CraftOrder order, IGrid grid, ICraftingCPU cpu) {
        MISSING_SINCE.remove(order.id());
        if (!order.nativeCpuId().isEmpty()) { order.nativeCpu(order.nativeCpuId(), true); return; }
        String id = AeCraftingCapacity.cpus(grid).stream()
                .filter(c -> NativeCpuAccess.split(cpu)
                        && NativeCpuAccess.pool(c.nativeCpu())
                        && NativeCpuAccess.cluster(c.nativeCpu()) == NativeCpuAccess.cluster(cpu))
                .map(AeCraftingCapacity.Cpu::id).findFirst().orElseGet(() -> AeCraftingCapacity.cpus(grid).stream()
                        .filter(c -> c.nativeCpu() == cpu).map(AeCraftingCapacity.Cpu::id).findFirst().orElse(""));
        order.nativeCpu(id, true);
    }
    private static void missing(CraftOrder order, IGrid grid) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || order.terminal()) return;
        long now = server.overworld().getGameTime();
        long elapsed = now - MISSING_SINCE.computeIfAbsent(order.id(), ignored -> now);
        boolean machinePresent = !order.nativeCpuId().isEmpty() && AeCraftingCapacity.cpus(grid).stream()
                .anyMatch(c -> order.nativeCpuId().equals(c.id()));
        if (order.nativeObserved() && machinePresent && elapsed >= 2) {
            OrderService.cancelFromAe(server, order, grid);
            return;
        }
        if (!machinePresent && elapsed >= 40)
            order.waitFor(CraftOrder.Status.PAUSED, "order.recursivecraft.native_cpu_lost", 0);
    }
    /** Cancel stale generations restored from a differently timed CPU/chunk save before admitting new work. */
    static void reconcile(IGrid grid) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var data = dev.recursivecraft.data.CraftlineSavedData.get(server);
        for (var cpu : List.copyOf(grid.getCraftingService().getCpus())) {
            var status = cpu.getJobStatus(); if (status == null) continue;
            var id = NativeOrderPlan.orderId(status.crafting().what()); if (id == null) continue;
            var order = data.order(id);
            if (order == null || order.nativeGeneration() == null || !NativeOrderPlan.key(order).equals(status.crafting().what())) cpu.cancelJob();
        }
    }
    static void reset(CraftOrder order, IGrid grid) {
        var cpu = find(grid, order); if (cpu != null) cpu.cancelJob();
        order.clearNativeJob(); ASSIGNED.remove(order.id()); MISSING_SINCE.remove(order.id());
    }
    private static boolean claimBase(CraftOrder order, IGrid grid, long bytes) {
        if (bytes > AeCraftingCapacity.BASE_STORAGE || claimedBase(grid)) return false;
        ASSIGNED.put(order.id(), new Assignment(grid, null, order)); return true;
    }
    static void release(UUID id) {
        var old = ASSIGNED.remove(id);
        if (old != null && old.cpu() != null) sync(old.order(), old.grid());
    }
    static boolean claimed(ICraftingCPU cpu) { return ASSIGNED.values().stream().anyMatch(a -> a.cpu() == cpu); }
    static boolean claimedBase(IGrid grid) { return claimedBaseOrder(grid) != null; }
    static UUID claimedBaseOrder(IGrid grid) {
        return ASSIGNED.values().stream().filter(a -> a.grid() == grid && a.cpu() == null)
                .map(a -> a.order().id()).findFirst().orElse(null);
    }
    static UUID claimedOrder(IGrid grid, ICraftingCPU cpu) {
        var status = cpu.getJobStatus(); return status == null ? null : NativeOrderPlan.orderId(status.crafting().what());
    }
    static int claimedOrders(IGrid grid) {
        return (int) grid.getCraftingService().getCpus().stream().filter(c -> claimedOrder(grid, c) != null).count()
                + (claimedBase(grid) ? 1 : 0);
    }
    static List<UUID> quantumChildOrders(IGrid grid, ICraftingCPU pool) {
        if (!NativeCpuAccess.split(pool)) return List.of();
        Object parent = NativeCpuAccess.cluster(pool);
        return grid.getCraftingService().getCpus().stream()
                .filter(c -> NativeCpuAccess.split(c) && NativeCpuAccess.cluster(c) == parent)
                .map(c -> claimedOrder(grid, c)).filter(Objects::nonNull).sorted().toList();
    }
    static int quantumChildren(IGrid grid, ICraftingCPU pool) { return quantumChildOrders(grid, pool).size(); }
    static long[] quantumChildBytes(IGrid grid, ICraftingCPU pool) {
        return quantumChildOrders(grid, pool).stream().mapToLong(id -> grid.getCraftingService().getCpus().stream()
                .filter(c -> id.equals(claimedOrder(grid, c))).mapToLong(ICraftingCPU::getAvailableStorage).findFirst().orElse(0)).toArray();
    }
    static long quantumReserved(IGrid grid, ICraftingCPU pool) { return 0; }
}
