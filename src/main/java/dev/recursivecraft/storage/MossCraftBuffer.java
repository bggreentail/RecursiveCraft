package dev.recursivecraft.storage;

import appeng.api.config.Actionable;
import appeng.api.implementations.blockentities.IChestOrDrive;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.cells.StorageCell;
import appeng.helpers.IPriorityHost;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Grid-local settlement and draining. Only real, online disk inventories contribute capacity. */
public final class MossCraftBuffer implements IGridService, IGridServiceProvider {
    private final IGrid grid;
    private int ticks, cursor;
    public MossCraftBuffer(IGrid grid) { this.grid = grid; }
    private record Disk(IChestOrDrive host, int slot, StorageCell cell, int priority) {
        boolean live(IGrid grid) {
            var node = host.getActionableNode();
            return node != null && node.isActive() && node.getGrid() == grid
                    && host.getOriginalCellInventory(slot) == cell;
        }
    }
    private List<Disk> disks() {
        var result = new ArrayList<Disk>();
        Set<StorageCell> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var type : grid.getMachineClasses()) {
            if (!IChestOrDrive.class.isAssignableFrom(type)) continue;
            for (Object machine : grid.getMachines(type)) {
                var host = (IChestOrDrive) machine;
                var node = host.getActionableNode();
                if (node == null || !node.isActive() || node.getGrid() != grid) continue;
                int priority = host instanceof IPriorityHost priorities ? priorities.getPriority() : 0;
                for (int slot = 0; slot < host.getCellCount(); slot++) {
                    var cell = host.getOriginalCellInventory(slot);
                    if (cell != null && seen.add(cell)) result.add(new Disk(host, slot, cell, priority));
                }
            }
        }
        result.sort(Comparator.comparingInt(Disk::priority).reversed());
        return result;
    }
    public static boolean present(IGrid grid) {
        return grid != null && grid.getService(MossCraftBuffer.class).disks().stream().anyMatch(d -> d.cell instanceof MossCellInventory);
    }
    /** Genuine crafting returns only. Public cell insertion never invokes this method. */
    public static long store(IGrid grid, AEKey key, long amount, Actionable mode, IActionSource source) {
        if (grid == null || key == null || amount <= 0) return 0;
        var service = grid.getService(MossCraftBuffer.class);
        var disks = service.disks();
        long accepted = service.normal(disks, key, amount, mode, source);
        for (var disk : disks) {
            if (accepted >= amount) break;
            if (disk.cell instanceof MossCellInventory moss && disk.live(grid))
                accepted += moss.insertCraftResult(key, amount - accepted, mode);
        }
        if (accepted > 0 && !mode.isSimulate()) service.invalidate();
        return accepted;
    }
    /** Only fallback portion: retain the caller's ordinary network insertion semantics. */
    public static long overflow(IGrid grid, AEKey key, long amount, Actionable mode) {
        if (grid == null || key == null || amount <= 0) return 0;
        var service = grid.getService(MossCraftBuffer.class);
        long accepted = 0;
        for (var disk : service.disks()) {
            if (accepted >= amount) break;
            if (disk.cell instanceof MossCellInventory moss && disk.live(grid))
                accepted += moss.insertCraftResult(key, amount - accepted, mode);
        }
        if (accepted > 0 && !mode.isSimulate()) service.invalidate();
        return accepted;
    }
    private long normal(List<Disk> disks, AEKey key, long amount, Actionable mode, IActionSource source) {
        long accepted = 0;
        // Two passes preserve AE's preference for existing-key/partitioned disks at each priority.
        int index = 0;
        while (index < disks.size() && accepted < amount) {
            int end = index + 1;
            while (end < disks.size() && disks.get(end).priority == disks.get(index).priority) end++;
            for (int pass = 0; pass < 2; pass++) {
                for (int i = index; i < end && accepted < amount; i++) {
                    var disk = disks.get(i);
                    if (!disk.live(grid) || disk.cell.isPreferredStorageFor(key, source) != (pass == 0)) continue;
                    // MossCellInventory.insert only writes N, including when draining its own B.
                    accepted += disk.cell.insert(key, amount - accepted, mode, source);
                }
            }
            index = end;
        }
        return accepted;
    }
    private void invalidate() {
        grid.getStorageService().invalidateCache();
        dev.recursivecraft.integration.ae2.AeInventorySnapshotCache.invalidate(grid);
    }
    @Override public void onServerEndTick() {
        if (++ticks % 10 != 0 || grid.isEmpty()) return;
        var disks = disks();
        var work = new ArrayList<java.util.Map.Entry<Disk, java.util.Map.Entry<AEKey, Long>>>();
        for (var disk : disks) if (disk.cell instanceof MossCellInventory moss)
            for (var entry : moss.bufferContents().entrySet()) work.add(java.util.Map.entry(disk, entry));
        if (work.isEmpty()) return;
        boolean changed = false;
        for (int i = 0; i < Math.min(16, work.size()); i++) {
            var entry = work.get(Math.floorMod(cursor++, work.size()));
            var disk = entry.getKey();
            if (!disk.live(grid)) continue;
            var key = entry.getValue().getKey();
            long amount = Math.min(entry.getValue().getValue(), Math.max(1L, key.getAmountPerByte()) * 256L);
            long accepted = normal(disks, key, amount, Actionable.MODULATE, IActionSource.ofMachine(disk.host));
            if (accepted > 0) {
                ((MossCellInventory) disk.cell).removeBuffer(key, accepted);
                changed = true;
            }
        }
        if (changed) invalidate();
    }
}
