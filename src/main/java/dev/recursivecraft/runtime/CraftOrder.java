package dev.recursivecraft.runtime;

import appeng.api.stacks.AEKey;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public final class CraftOrder {
    private final UUID id;
    private final UUID owner;
    private final GlobalPos networkAnchor;
    private UUID containerPlannerId;
    public UUID containerPlannerId() { return containerPlannerId; }
    public void containerPlannerId(UUID id) { containerPlannerId=id; }
    private final CraftResource target;
    private final long requested;
    private List<OrderStep> steps;
    private final long createdAt;
    private Status status;
    private String message;
    private dev.recursivecraft.planner.OrderProgress progress;
    private int executionStep = -1;
    private long nextActionTick;
    private long[] stepActionTicks;
    private final java.util.ArrayList<MachineWait> machineWaits;
    private long finishedAt;
    /** This order's machine speed; persisted independently of other orders. */
    private int acceleration;
    private long observedTicks;
    private long inputWaitTicks;
    private long machineWaitTicks;
    private long networkWaitTicks;
    private long runningTicks;
    private long powerSamples;
    private double powerRateSum;
    private double powerPeak;
    /**
     * G2：订单提交时冻结的「化学配方用量覆盖表」快照。计划阶段会把玩家的手动用量修正写进
     * 玩家级覆盖表，如果已经跑起来的订单每 tick 再去读那张实时表，重新规划物品后就会读到漂移的
     * {@code outputCount}/{@code 输入量}，与机器通道创建时算出的 {@code expectedAmount} 失配，
     * 机器永远收不满、订单卡在 {@code WAITING_MACHINE}。冻结快照后，一个订单只用它被规划时的那套用量跑到底。
     */
    private java.util.Map<String, Long> amountOverrides = java.util.Map.of();
    private boolean ignoreItemComponents;
    private long storageBytes;
    private UUID nativeGeneration;
    private int nativeBaseline;
    private int nativeTotal;
    private String nativeCpuName = "";
    private String nativeCpuId = "";
    private boolean nativeObserved;
    public UUID nativeGeneration() { return nativeGeneration; }
    public int nativeBaseline() { return nativeBaseline; }
    public int nativeTotal() { return nativeTotal; }
    public String nativeCpuName() { return nativeCpuName; }
    public String nativeCpuId() { return nativeCpuId; }
    public boolean nativeObserved() { return nativeObserved; }
    public void nativeCpu(String id, boolean observed) {
        nativeCpuId = id == null ? "" : id;
        nativeObserved = observed;
    }
    public int completedSteps() {
        int count = 0; for (int i = 0; i < steps.size(); i++) if (stepComplete(i)) count++; return count;
    }
    public void nativeJob(UUID generation, int baseline, int total, String name) {
        nativeGeneration = generation; nativeBaseline = baseline; nativeTotal = total; nativeCpuName = name;
    }
    public void clearNativeJob() { nativeJob(null, 0, 0, ""); nativeCpu("", false); }
    /** Order-owned resources are invisible to other AE users until settlement. */
    private final Map<AEKey, Long> sandbox = new LinkedHashMap<>();
    private boolean isolated;
    private boolean recoveryLocked;
    private boolean reservationRollback;
    private net.minecraft.nbt.CompoundTag reservationAttempt = new net.minecraft.nbt.CompoundTag();
    public net.minecraft.nbt.CompoundTag reservationAttempt() { return reservationAttempt.copy(); }
    public void reservationAttempt(net.minecraft.nbt.CompoundTag value) { reservationAttempt = value.copy(); }
    public void clearReservationAttempt() { reservationAttempt = new net.minecraft.nbt.CompoundTag(); }
    public void freezeUncertainReservation() {
        recoveryLocked = true;
        status = Status.PAUSED;
        message = "order.recursivecraft.reservation_uncertain";
        isolated = !sandbox.isEmpty();
    }
    public boolean recoveryLocked() { return recoveryLocked; }
    /** Raw saved data remains authoritative until it can be decoded in full. */
    public void freezeRecovery() {
        recoveryLocked = true;
        status = Status.PAUSED;
        message = "order.recursivecraft.saved_data_frozen";
        isolated = true;
    }
    public boolean reservationRollback() { return reservationRollback; }
    public void reservationRollback(boolean value) { reservationRollback = value; }
    /** Persistent origin, so automatic stock rules recover their own live work after reload. */
    private UUID replenishmentRule;
    public UUID replenishmentRule() { return replenishmentRule; }
    public void replenishmentRule(UUID rule) { replenishmentRule = rule; }

    public CraftOrder(
            UUID id,
            UUID owner,
            GlobalPos networkAnchor,
            CraftResource target,
            long requested,
            List<OrderStep> steps,
            long createdAt) {
        this(id, owner, networkAnchor, target, requested, steps, createdAt,
                steps.isEmpty() ? Status.COMPLETE : Status.QUEUED,
                "", 0, 0, createdAt, List.of(), steps.isEmpty() ? createdAt : 0);
    }

    public CraftOrder(
            UUID id,
            UUID owner,
            GlobalPos networkAnchor,
            CraftResource target,
            long requested,
            List<OrderStep> steps,
            long createdAt,
            Status status,
            String message,
            int currentStep,
            long completedOperations,
            long nextActionTick,
            List<MachineWait> machineWaits,
            long finishedAt) {
        this.id = id;
        this.owner = owner;
        this.networkAnchor = networkAnchor;
        this.target = target;
        this.requested = requested;
        this.steps = List.copyOf(steps);
        this.createdAt = createdAt;
        this.status = status;
        this.message = message;
        this.progress = new dev.recursivecraft.planner.OrderProgress(
                steps.stream().mapToLong(OrderStep::operations).toArray(), currentStep, completedOperations);
        this.nextActionTick = nextActionTick;
        this.stepActionTicks = new long[steps.size()];
        this.machineWaits = new java.util.ArrayList<>(machineWaits);
        this.finishedAt = finishedAt;
    }

    public UUID id() { return id; }
    public UUID owner() { return owner; }
    public GlobalPos networkAnchor() { return networkAnchor; }
    public CraftResource target() { return target; }
    public long requested() { return requested; }
    public List<OrderStep> steps() { return steps; }
    public long createdAt() { return createdAt; }
    public Status status() { return status; }
    public String message() { return message; }
    public int currentStep() { return progress.firstIncomplete(); }
    private int selectedStep() { return executionStep >= 0 ? executionStep : currentStep(); }
    public int executionStepIndex() { return selectedStep(); }
    public long completedOperations() { return completedOperations(selectedStep()); }
    public long completedOperations(int index) { return index < steps.size() ? progress.completed(index) : 0; }
    public boolean stepComplete(int index) { return progress.done(index); }
    public boolean stepReady(int index) { return progress.ready(index); }
    public void selectExecutionStep(int index) { executionStep = index; }
    public void setDependencies(List<int[]> dependencies) { progress.dependencies(dependencies); }
    public long[] progressSnapshot() { return progress.snapshot(); }
    public boolean isolated() { return isolated; }
    public void isolated(boolean value) { isolated = value; }
    public Map<AEKey, Long> sandbox() { return Map.copyOf(sandbox); }
    public long sandboxAmount(AEKey key) { return sandbox.getOrDefault(key, 0L); }
    public long sandboxTake(AEKey key, long amount, boolean simulate) {
        long taken = Math.min(Math.max(0, amount), sandboxAmount(key));
        if (!simulate && taken > 0) {
            long left = sandboxAmount(key) - taken;
            if (left == 0) sandbox.remove(key); else sandbox.put(key, left);
        }
        return taken;
    }
    public void sandboxPut(AEKey key, long amount) {
        if (key == null || amount <= 0) return;
        sandbox.merge(key, amount, Math::addExact);
    }
    public long returnedAmount(int index) {
        long per = steps.get(index).outputPerCraft();
        long completed = completedOperations(index);
        long total = multiplySaturated(per, completed);
        for (MachineWait wait : machineWaits) {
            if (wait.stepIndex() != index) continue;
            long partial = Math.max(0, multiplySaturated(per, wait.operations()) - wait.expectedAmount());
            total = total > Long.MAX_VALUE - partial ? Long.MAX_VALUE : total + partial;
        }
        return total;
    }
    private static long multiplySaturated(long left, long right) {
        return left <= 0 || right <= 0 ? 0 : left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }
    public void restoreProgress(long[] snapshot) { progress.restore(snapshot); }

    /** No in-flight inputs may be discarded. Completed work stays in the persisted history. */
    public void replaceRemaining(List<OrderStep> remaining, long gameTime) {
        if (!machineWaits.isEmpty() || remaining.isEmpty() || terminal()) throw new IllegalStateException("Unsafe order repair");
        var rebuilt = new java.util.ArrayList<OrderStep>();
        for (int i = 0; i < steps.size(); i++) {
            long done = progress.completed(i);
            var step = steps.get(i);
            if (done > 0) rebuilt.add(new OrderStep(step.recipeId(), step.family(), step.output(), done,
                    step.outputPerCraft(), step.preferredIngredients()));
        }
        int history = rebuilt.size();
        rebuilt.addAll(remaining);
        steps = List.copyOf(rebuilt);
        progress = new dev.recursivecraft.planner.OrderProgress(steps.stream().mapToLong(OrderStep::operations).toArray(), history, 0);
        stepActionTicks = new long[steps.size()];
        executionStep = -1;
        restartNow(gameTime);
    }

    /** Keep already consumed work and every outstanding machine receipt when an
     * existing saved order is coalesced by a newer scheduler. No materials move. */
    public void mergeSteps(List<OrderStep> merged, int[] mapping) {
        if (mapping.length != steps.size()) throw new IllegalArgumentException("Invalid merge mapping");
        long[] totals = dev.recursivecraft.planner.OrderProgress.mergeSnapshot(
                steps.stream().mapToLong(OrderStep::operations).toArray(), mapping, merged.size());
        if (!java.util.Arrays.equals(totals, merged.stream().mapToLong(OrderStep::operations).toArray()))
            throw new IllegalArgumentException("Merge changed operation totals");
        long[] counts = dev.recursivecraft.planner.OrderProgress.mergeSnapshot(progress.snapshot(), mapping, merged.size());
        var waits = new java.util.ArrayList<MachineWait>();
        for (var wait : machineWaits) waits.add(new MachineWait(wait.dimension(), wait.position(), wait.blockId(),
                wait.output(), wait.expectedAmount(), wait.baseline(), wait.operations(), mapping[wait.stepIndex()], wait.supply()));
        var next = new dev.recursivecraft.planner.OrderProgress(merged.stream().mapToLong(OrderStep::operations).toArray(), 0, 0);
        next.restore(counts);
        steps = List.copyOf(merged);
        progress = next;
        stepActionTicks = new long[merged.size()];
        machineWaits.clear(); machineWaits.addAll(waits);
        executionStep = -1;
    }
    public long nextActionTick() { return nextActionTick; }
    public long stepActionTick(int step) { return stepActionTicks[step]; }
    public MachineWait machineWait() { return machineWaits.isEmpty() ? null : machineWaits.getFirst(); }
    public List<MachineWait> machineWaits() { return List.copyOf(machineWaits); }
    public List<MachineWait> machineWaits(int step) {
        return machineWaits.stream().filter(wait -> wait.stepIndex() == step).toList();
    }
    public long finishedAt() { return finishedAt; }
    public int acceleration() { return acceleration; }
    public void setAcceleration(int factor) { acceleration = Math.max(0, factor); }

    public void observeTick(long gameTime) {
        if (gameTime <= observedTicks || terminal()) return;
        observedTicks = gameTime;
        switch (status) {
            case WAITING_INPUTS -> inputWaitTicks++;
            case WAITING_MACHINE -> machineWaitTicks++;
            case WAITING_NETWORK -> networkWaitTicks++;
            case RUNNING, QUEUED -> runningTicks++;
            default -> { }
        }
    }

    public void observePower(double fePerTick) {
        if (!Double.isFinite(fePerTick) || fePerTick < 0) return;
        powerSamples++;
        powerRateSum += fePerTick;
        powerPeak = Math.max(powerPeak, fePerTick);
    }

    public long inputWaitTicks() { return inputWaitTicks; }
    public long observedTicks() { return observedTicks; }
    public long machineWaitTicks() { return machineWaitTicks; }
    public long networkWaitTicks() { return networkWaitTicks; }
    public long runningTicks() { return runningTicks; }
    public long powerSamples() { return powerSamples; }
    public double powerRateSum() { return powerRateSum; }
    public double averagePower() { return powerSamples == 0 ? Double.NaN : powerRateSum / powerSamples; }
    public double peakPower() { return powerSamples == 0 ? Double.NaN : powerPeak; }
    public void restoreTelemetry(long observed, long inputs, long machine, long network, long running,
                                 long samples, double sum, double peak) {
        observedTicks = Math.max(0, observed);
        inputWaitTicks = Math.max(0, inputs);
        machineWaitTicks = Math.max(0, machine);
        networkWaitTicks = Math.max(0, network);
        runningTicks = Math.max(0, running);
        powerSamples = Math.max(0, samples);
        powerRateSum = Double.isFinite(sum) ? Math.max(0, sum) : 0;
        powerPeak = Double.isFinite(peak) ? Math.max(0, peak) : 0;
    }

    /** G2：本订单专属的用量覆盖快照（提交时冻结，之后不再随玩家表变化）。 */
    public java.util.Map<String, Long> amountOverrides() { return amountOverrides; }

    public void setAmountOverrides(java.util.Map<String, Long> overrides) {
        amountOverrides = overrides == null || overrides.isEmpty()
                ? java.util.Map.of() : java.util.Map.copyOf(overrides);
    }
    public boolean ignoreItemComponents() { return ignoreItemComponents; }
    public void ignoreItemComponents(boolean ignore) { ignoreItemComponents = ignore; }
    public long storageBytes() { return storageBytes; }
    public void storageBytes(long bytes) { storageBytes = Math.max(0, bytes); }

    /** 当前流程真正在干活的那台机器（取本步骤的第一条机器通道）。 */
    public MachineWait activeMachineWait() {
        return machineWaits(selectedStep()).stream().findFirst().orElse(null);
    }

    public OrderStep activeStep() {
        int index = selectedStep();
        return index >= 0 && index < steps.size() ? steps.get(index) : null;
    }

    public boolean terminal() {
        return status == Status.COMPLETE || status == Status.CANCELLED || status == Status.ERROR;
    }

    public void waitFor(Status next, String reason, long retryAt) {
        if (recoveryLocked) return;
        status = next;
        message = reason;
        if (executionStep >= 0) stepActionTicks[executionStep] = retryAt;
        else nextActionTick = retryAt;
    }

    public void beginMachineWait(MachineWait wait) {
        machineWaits.add(wait);
        status = Status.WAITING_MACHINE;
        message = "order.recursivecraft.waiting_machine";
    }

    void remapMachineWait(MachineWait previous, MachineWait replacement) {
        int i=machineWaits.indexOf(previous);
        if(i>=0)machineWaits.set(i,replacement);
    }

    public void clearMachineWait() {
        machineWaits.forEach(CraftOrder::requireSettledSupply);
        machineWaits.clear();
    }

    public void removeMachineWait(MachineWait wait) {
        requireSettledSupply(wait);
        machineWaits.remove(wait);
    }

    /**
     * Removes an abandoned machine lane without counting its operations. The
     * scheduler will therefore allocate those operations to the remaining or a
     * newly attached machine on its next pass.
     */
    public void requeueMachineWait(MachineWait wait, long nextTick) {
        requireSettledSupply(wait);
        if (!machineWaits.remove(wait)) return;
        status = Status.RUNNING;
        message = "order.recursivecraft.running";
        stepActionTicks[wait.stepIndex()] = nextTick;
    }

    public void scheduleCleanup(long nextTick) {
        nextActionTick = nextTick;
    }

    public long inFlightOperations() {
        return inFlightOperations(selectedStep());
    }

    public long inFlightOperations(int step) {
        long total = 0;
        for (MachineWait wait : machineWaits) {
            if (wait.stepIndex() != step) continue;
            if (Long.MAX_VALUE - total < wait.operations()) return Long.MAX_VALUE;
            total += wait.operations();
        }
        return total;
    }

    public void completeOneOperation(long nextTick) {
        completeOperations(1, nextTick);
    }

    public void completeOperations(long operations, long nextTick) {
        OrderStep step = activeStep();
        if (step == null) {
            complete(nextTick);
            return;
        }
        progress.complete(selectedStep(), operations);
        stepActionTicks[selectedStep()] = nextTick;
        if (currentStep() >= steps.size()) {
            complete(nextTick);
        } else {
            status = Status.RUNNING;
            message = "order.recursivecraft.running";
        }
    }

    public void recordMachineOutput(MachineWait wait, long collected) {
        int index = machineWaits.indexOf(wait);
        if (index < 0 || collected <= 0) return;
        machineWaits.set(index, new MachineWait(
                wait.dimension(), wait.position(), wait.blockId(), wait.output(),
                Math.max(0, wait.expectedAmount() - collected),
                wait.baseline(), wait.operations(), wait.stepIndex(), wait.supply()));
    }

    public void completeMachineWait(MachineWait wait, long nextTick) {
        requireSettledSupply(wait);
        if (!machineWaits.remove(wait)) return;
        int previousStep = executionStep;
        executionStep = wait.stepIndex();
        completeOperations(wait.operations(), nextTick);
        executionStep = previousStep;
    }

    public void cancel(long gameTime) {
        if (recoveryLocked) return;
        status = Status.CANCELLED;
        message = "order.recursivecraft.cancelled";
        finishedAt = gameTime;
        nextActionTick = gameTime;
    }

    public boolean pause(long gameTime) {
        if (terminal() || status == Status.PAUSED) return false;
        status = Status.PAUSED;
        message = "order.recursivecraft.paused";
        nextActionTick = gameTime;
        return true;
    }

    public boolean resume(long gameTime) {
        if (recoveryLocked || status != Status.PAUSED) return false;
        status = Status.RUNNING;
        message = "order.recursivecraft.running";
        nextActionTick = gameTime;
        java.util.Arrays.fill(stepActionTicks, gameTime);
        return true;
    }

    /**
     * G1「重新开始任务」：把订单整体拉回运行态，并把所有步骤的重试时间清零，
     * 让调度器立刻重新评估——不新建任务，已完成的进度一律保留。
     * 与 {@link #resume} 的区别是不要求当前处于暂停态（卡住的任务通常停在等待态）。
     */
    public void restartNow(long gameTime) {
        if (recoveryLocked || terminal()) return;
        status = Status.RUNNING;
        message = "order.recursivecraft.running";
        nextActionTick = gameTime;
        java.util.Arrays.fill(stepActionTicks, gameTime);
    }

    public void fail(String reason, long gameTime) {
        if (recoveryLocked) return;
        status = Status.ERROR;
        message = reason;
        // Keep outstanding machine reservations until cleanup has reclaimed their contents.
        finishedAt = gameTime;
    }

    private void complete(long gameTime) {
        machineWaits.forEach(CraftOrder::requireSettledSupply);
        status = Status.COMPLETE;
        message = "order.recursivecraft.complete";
        machineWaits.clear();
        finishedAt = gameTime;
    }

    private static void requireSettledSupply(MachineWait wait) {
        if (wait.supply() != null && (wait.supply().pending() || wait.supply().uncertain))
            throw new IllegalStateException("Cannot discard owned machine supply before delivery or refund");
    }

    public enum Status {
        QUEUED,
        RUNNING,
        WAITING_NETWORK,
        WAITING_INPUTS,
        WAITING_MACHINE,
        PAUSED,
        COMPLETE,
        CANCELLED,
        ERROR
    }

    public record MachineWait(
            ResourceKey<Level> dimension,
            BlockPos position,
            ResourceLocation blockId,
            CraftResource output,
            long expectedAmount,
            long baseline,
            long operations,
            int stepIndex, MachineSupplyBatch supply) {
        public MachineWait(ResourceKey<Level> dimension, BlockPos position, ResourceLocation blockId,
                CraftResource output, long expectedAmount, long baseline, long operations, int stepIndex) {
            this(dimension, position, blockId, output, expectedAmount, baseline, operations, stepIndex, null);
        }
        public MachineWait {
            position = position.immutable();
            expectedAmount = Math.max(0, expectedAmount);
            operations = Math.max(1, operations);
        }
    }
}
