package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Presentation-only timeline for the planning tree.
 *
 * <p>One authored motion per round: a hard lock-on on the root, one column wave per
 * depth level, a single closure reflow from the leaves back to the root, then an
 * optional diagnosis pass that ends on the first real gap. This class knows nothing
 * about node contents or geometry; the screen asks for per-key progress and draws.</p>
 *
 * <p>{@link #sync} runs on data changes only. Every query is O(1) over the key map and
 * safe to call for each visible node every frame.</p>
 */
final class PlanningTreeMotion {
    static final long EDGE_MILLIS = 130;
    static final long WIPE_MILLIS = 196;
    static final long LOCK_MILLIS = 340;
    static final long LEVEL_GAP_MILLIS = 110;
    static final long DEEP_GAP_MILLIS = 48;
    static final int DEEP_LEVEL = 4;
    static final long SWEEP_MILLIS = 1024;
    static final long DIAGNOSIS_MILLIS = 1050;
    static final long FLASH_MILLIS = 320;
    static final long MAX_GROWTH_MILLIS = 2800;
    private static final long ROOT_DELAY_MILLIS = 80;
    private static final long CLOSURE_DELAY_MILLIS = 260;
    private static final long DIAGNOSIS_DELAY_MILLIS = 60;
    private static final long BRACKET_START = 190;
    private static final long BRACKET_MILLIS = 120;
    private static final long BRACKET_FADE_START = 330;
    private static final long BRACKET_FADE_MILLIS = 100;
    private static final long PULSE_MILLIS = 180;

    record Entry(String key, String parentKey) { }

    private record Node(long arrival, int depth, String parent) { }

    private Map<String, Node> nodes = Map.of();
    private boolean newPlanPending;
    private boolean roundActive;
    private boolean closureScheduled;
    private long roundStart;
    private long waveEnd;
    private int maxDepth;
    private long sweepStart = -1;
    private long sweepEnd = -1;
    private String problemKey = "";
    private Set<String> criticalKeys = Set.of();
    private List<String> criticalPath = List.of();

    /** A user request starts a timeline; incremental packets within it do not. */
    void requestPlan() {
        newPlanPending = true;
    }

    boolean pending() {
        return newPlanPending;
    }

    /** Consume the reset request once a preview with nodes is accepted. */
    void acceptPlan(boolean hasNodes, long now) {
        if (!newPlanPending || !hasNodes) return;
        clear();
        newPlanPending = false;
        roundActive = true;
        roundStart = now;
        waveEnd = now;
    }

    /**
     * Entries must be parent-first; occurrence keys survive numeric node-id renumbering.
     * New keys form one wave batch from {@code now}; existing arrivals never replay.
     */
    void sync(List<Entry> entries, long now) {
        Map<String, Integer> depths = new HashMap<>(Math.max(16, entries.size() * 2));
        boolean firstBatch = roundActive && nodes.isEmpty();
        List<Entry> additions = new ArrayList<>();
        for (Entry entry : entries) {
            int depth = entry.parentKey().isEmpty() ? 0
                    : depths.getOrDefault(entry.parentKey(), 0) + 1;
            depths.put(entry.key(), depth);
            if (!nodes.containsKey(entry.key())) additions.add(entry);
        }
        Map<String, Node> next = new HashMap<>(Math.max(16, entries.size() * 2));
        for (Entry entry : entries) {
            Node previous = nodes.get(entry.key());
            if (previous != null) {
                next.put(entry.key(), new Node(previous.arrival(), depths.get(entry.key()), entry.parentKey()));
            }
        }
        if (!additions.isEmpty()) {
            int minDepth = additions.stream().mapToInt(entry -> depths.get(entry.key())).min().orElse(0);
            int maxRel = additions.stream().mapToInt(entry -> depths.get(entry.key()) - minDepth).max().orElse(0);
            long base = firstBatch ? roundStart : now;
            int[] ranks = new int[maxRel + 1];
            long[] starts = new long[maxRel + 1];
            long cursor = base + (firstBatch ? LOCK_MILLIS : 0);
            for (int rel = 0; rel <= maxRel; rel++) {
                starts[rel] = cursor;
                cursor += firstBatch && rel < 3 ? (rel == 0 ? 20 : 325)
                        : rel + 1 <= DEEP_LEVEL ? LEVEL_GAP_MILLIS : DEEP_GAP_MILLIS;
            }
            for (Entry entry : additions) {
                int rel = depths.get(entry.key()) - minDepth;
                long arrival = entry.parentKey().isEmpty()
                        ? base + ROOT_DELAY_MILLIS
                        : starts[rel] + EDGE_MILLIS
                        + (firstBatch && rel <= 3 ? Math.min(5, ranks[rel]++) * 27L : 0);
                // Pathological depth cannot buy itself a longer wait than one round.
                long ceiling = base + MAX_GROWTH_MILLIS;
                next.put(entry.key(), new Node(Math.min(arrival, ceiling), depths.get(entry.key()), entry.parentKey()));
            }
        }
        nodes = Map.copyOf(next);
        maxDepth = nodes.values().stream().mapToInt(Node::depth).max().orElse(0);
        if (!closureScheduled || !additions.isEmpty()) {
            waveEnd = nodes.values().stream().mapToLong(Node::arrival).max().orElse(now);
        }
        if (roundActive && closureScheduled && sweepStart < 0) scheduleClosure(now);
    }

    /** The preview first reported itself complete; the reflow waits for the last wave. */
    void acceptComplete(long now) {
        if (!roundActive || closureScheduled) return;
        closureScheduled = true;
        scheduleClosure(now);
    }

    private void scheduleClosure(long now) {
        if (nodes.isEmpty()) return;
        sweepStart = Math.max(now, waveEnd) + CLOSURE_DELAY_MILLIS;
        sweepEnd = sweepStart + SWEEP_MILLIS;
    }

    /** First real gap on the critical route; the diagnosis pass ends on it. */
    void markProblem(String key) {
        String normalized = key == null ? "" : key;
        if (normalized.isEmpty() && problemKey.isEmpty()) return;
        problemKey = normalized;
        if (normalized.isEmpty()) {
            criticalKeys = Set.of();
            criticalPath = List.of();
            return;
        }
        List<String> path = new ArrayList<>();
        Set<String> onPath = new HashSet<>();
        String cursor = key;
        for (int guard = 0; guard < nodes.size(); guard++) {
            Node node = nodes.get(cursor);
            if (node == null) break;
            path.add(cursor);
            onPath.add(cursor);
            if (node.parent().isEmpty()) break;
            cursor = node.parent();
        }
        java.util.Collections.reverse(path);
        criticalPath = List.copyOf(path);
        criticalKeys = Set.copyOf(onPath);
    }

    long arrival(String key) {
        return nodes.get(key).arrival();
    }

    boolean visible(String key, long now) {
        Node node = nodes.get(key);
        return node != null && now >= node.arrival();
    }

    /** 0 before the wipe, 1 once the card is fully revealed. */
    float cardWipe(String key, long now) {
        Node node = nodes.get(key);
        return node == null ? 0 : unit((now - node.arrival()) / (float) WIPE_MILLIS);
    }

    /** Incoming beam progress; the root has no beam and reads as settled. */
    float edgeProgress(String key, long now) {
        Node node = nodes.get(key);
        if (node == null) return 0;
        if (node.parent().isEmpty()) return 1;
        return unit((now - node.arrival() + EDGE_MILLIS) / (float) EDGE_MILLIS);
    }

    /** 0..1 "stamp" progress: the status spine and branch underline draw in after arrival. */
    float settle(String key, long now) {
        Node node = nodes.get(key);
        if (node == null || now < node.arrival()) return 0;
        return unit((now - node.arrival()) / 160F);
    }

    float flash(String key, long now) {
        Node node = nodes.get(key);
        if (node == null || now < node.arrival()) return 0;
        return 1 - unit((now - node.arrival()) / (float) FLASH_MILLIS);
    }

    /** 0..1 bracket growth on the root card; 1 once the lock-on is over. */
    float lockProgress(long now) {
        if (!roundActive) return 1;
        return unit((now - roundStart - BRACKET_START) / (float) BRACKET_MILLIS);
    }

    /** Opacity of the lock brackets: they hold while the root card wipes, then release. */
    float lockFade(long now) {
        if (!roundActive || now < roundStart + BRACKET_START) return 0;
        return 1 - unit((now - roundStart - BRACKET_FADE_START) / (float) BRACKET_FADE_MILLIS);
    }

    boolean grown(long now) {
        return now >= waveEnd;
    }

    boolean sweeping(long now) {
        return sweepStart >= 0 && now >= sweepStart && now < sweepEnd;
    }

    float sweepProgress(long now) {
        if (sweepStart < 0) return 0;
        return unit((now - sweepStart) / (float) SWEEP_MILLIS);
    }

    // Slots share a bounded timeline; never wait one full duration per level on deep graphs.
    float reflow(String key, long now) {
        Node node=nodes.get(key);
        if (!sweeping(now) || node==null || node.parent().isEmpty()) return 0;
        float slot=sweepProgress(now)*(maxDepth+1)-(maxDepth-node.depth());
        return slot>=1 ? 0 : unit((slot-.54F)/.46F);
    }

    float reflowGlow(String key,long now) {
        Node node=nodes.get(key);
        if(node==null || sweepStart<0) return 0;
        long start=sweepStart+(long)(maxDepth-node.depth())*SWEEP_MILLIS/(maxDepth+1);
        return now<start ? 0 : 1-unit((now-start)/310F);
    }

    float resonance(long now) {
        if(!roundActive)return 0;
        long base=sweepStart>=0 && now>=sweepStart ? sweepEnd-325 : roundStart;
        float p=(now-base)/720F;
        return p>0 && p<1?p:0;
    }

    // Keep the JEI seed visible immediately, without cancelling later server waves.
    void revealSeed(long now) {
        Map<String, Node> seed=new HashMap<>();
        nodes.forEach((key,node)->seed.put(key,new Node(now-FLASH_MILLIS-1,node.depth(),node.parent())));
        nodes=Map.copyOf(seed);
        waveEnd=now;
    }

    float rootFlash(long now) {
        if (sweepStart < 0 || now < sweepStart) return 0;
        float fade = 1 - unit((now - sweepEnd) / 220F);
        return unit((sweepProgress(now) - .82F) / .18F) * fade;
    }

    boolean diagnosing(long now) {
        long start = diagnosisStart();
        return start >= 0 && !problemKey.isEmpty() && now >= start && now < start + DIAGNOSIS_MILLIS;
    }

    /** Veil strength for the focus pass; fades out instead of cutting. */
    float diagnosisFade(long now) {
        long start = diagnosisStart();
        if (start < 0 || now < start) return 0;
        float fadeIn = unit((now - start) / 80F);
        float fadeOut = 1 - unit((now - (start + DIAGNOSIS_MILLIS - 140)) / 140F);
        return Math.min(fadeIn, fadeOut);
    }

    float diagnosisProgress(long now) {
        return unit((now - sweepEnd - DIAGNOSIS_DELAY_MILLIS) / (float) DIAGNOSIS_MILLIS);
    }

    /** Forward progress of the critical route, root to gap. */
    float diagnosisRoute(String key, long now) {
        if (!diagnosing(now) || !criticalKeys.contains(key)) return 0;
        Node node = nodes.get(key);
        if (node == null || node.parent().isEmpty()) return 0;
        int count=Math.max(1,criticalPath.size()-1);
        return unit((diagnosisProgress(now)*count/.78F-(node.depth()-1))/.64F);
    }

    /** Two pulses that end on the gap card's status rail. */
    float diagnosisPulse(String key, long now) {
        if (!diagnosing(now) || !key.equals(problemKey)) return 0;
        float phase = (now - diagnosisStart() - 690) / (float) PULSE_MILLIS;
        if (phase < 0) return 0;
        if (phase >= 2) return 0;
        return (float) Math.sin((phase % 1) * Math.PI);
    }

    boolean onCriticalPath(String key) {
        return criticalKeys.contains(key);
    }

    boolean hasProblem() {
        return !problemKey.isEmpty();
    }

    List<String> criticalPath() {
        return criticalPath;
    }

    long waveEnd() {
        return waveEnd;
    }

    long sweepStart() {
        return sweepStart;
    }

    long sweepEnd() {
        return sweepEnd;
    }

    long diagnosisStart() {
        return sweepEnd < 0 ? -1 : sweepEnd + DIAGNOSIS_DELAY_MILLIS;
    }

    /** Finish the current timeline: everything settled, no reflow or diagnosis. */
    void finish(long now) {
        // Repeated wheel/drag events on an already settled plan must not copy its node map.
        if (!roundActive && sweepStart < 0 && now-waveEnd > FLASH_MILLIS) return;
        if (nodes.isEmpty()) {
            roundActive = false;
            return;
        }
        Map<String, Node> settled = new HashMap<>(nodes.size() * 2);
        nodes.forEach((key, node) -> settled.put(key, new Node(Math.min(node.arrival(), now - FLASH_MILLIS - 1),
                node.depth(), node.parent())));
        nodes = Map.copyOf(settled);
        waveEnd = Math.min(waveEnd, now - FLASH_MILLIS - 1);
        roundActive = false;
        closureScheduled = true;
        sweepStart = -1;
        sweepEnd = -1;
    }

    void clear() {
        nodes = Map.of();
        roundActive = false;
        closureScheduled = false;
        roundStart = 0;
        waveEnd = 0;
        maxDepth = 0;
        sweepStart = -1;
        sweepEnd = -1;
        problemKey = "";
        criticalKeys = Set.of();
        criticalPath = List.of();
    }

    private static float unit(float value) {
        return Math.max(0, Math.min(1, value));
    }
}
