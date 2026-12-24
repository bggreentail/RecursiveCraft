package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reassembles large manual previews before replacing the visible tree. */
final class PlanningPreviewAssembler {
    private long batchId = -1;
    private int total;
    private final Map<Integer, CraftlinePayloads.PlanPreview> parts = new HashMap<>();

    void clear() {
        batchId = -1;
        total = 0;
        parts.clear();
    }

    CraftlinePayloads.PlanPreview accept(CraftlinePayloads.PlanPreviewSegment segment) {
        if (segment.total() < 1 || segment.index() < 0 || segment.index() >= segment.total()) return null;
        if (batchId != segment.batchId() || total != segment.total()) {
            clear();
            batchId = segment.batchId();
            total = segment.total();
        }
        parts.put(segment.index(), segment.part());
        if (parts.size() != total) return null;
        var first = parts.get(0);
        if (first == null) return null;
        var missing = new ArrayList<CraftlinePayloads.MaterialView>();
        var steps = new ArrayList<CraftlinePayloads.StepView>();
        var nodes = new ArrayList<CraftlinePayloads.TreeNodeView>();
        var expanded = new ArrayList<String>();
        var requiredMaterials=new ArrayList<CraftlinePayloads.MaterialView>();
        for (int index = 0; index < total; index++) {
            var part = parts.get(index);
            if (part == null || !part.target().equals(first.target()) || part.count() != first.count()
                    || part.clientRequestId() != first.clientRequestId() || part.reserveSeeds() != first.reserveSeeds()
                    || part.hasCycles() != first.hasCycles()) {
                clear();
                return null;
            }
            missing.addAll(part.missing());
            steps.addAll(part.steps());
            nodes.addAll(part.nodes());
            expanded.addAll(part.expanded());
            requiredMaterials.addAll(part.requiredMaterials());
        }
        clear();
        return new CraftlinePayloads.PlanPreview(first.target(), first.count(), first.craftable(),
                first.complete(), first.pendingNodes(), first.error(), missing, steps, nodes,
                expanded, first.gooAutoRefill(), first.manualMode(), first.searching(), first.searchStopReason(),
                first.ignoreItemComponents(), first.clientRequestId(), first.reserveSeeds(), first.hasCycles(),requiredMaterials);
    }
}
