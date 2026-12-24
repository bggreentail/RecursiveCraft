package dev.recursivecraft.runtime;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.planner.OrderDependencies;
import dev.recursivecraft.planner.OrderWorkBudget;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.content.VillagerTradeStationBlockEntity;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeInventorySnapshotCache;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.RecipeFamilies;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.network.CraftlinePayloads;
import java.util.Comparator;
import dev.recursivecraft.runtime.NativeOrderRecipeResolver.NativeOrderRecipe;
import dev.recursivecraft.runtime.NativeOrderRecipeResolver.RecipeKey;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.ItemStack;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.networking.IGrid;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

public final class OrderService {
    private static final int RETRY_INTERVAL = 1;
    private static final int MACHINE_POLL_INTERVAL = 1;
    private static final int MAX_ACTIVE_PER_PLAYER = 64;
    private static final Map<CraftOrder, Object> DEPENDENCY_VERSIONS = new java.util.WeakHashMap<>();
    private static final Map<CraftOrder, OrderInputClaims> INPUT_CLAIMS = new java.util.WeakHashMap<>();
    private static final Map<CraftOrder, Long> NEXT_REPAIR = new java.util.WeakHashMap<>();
    private static final Map<CraftOrder, Integer> NEXT_STEPS = new java.util.WeakHashMap<>();

    private OrderService() {
    }

    public static CraftOrder submit(ServerPlayer player, GlobalPos anchor, ResourceLocation target, long count) {
        PlanningService.PlanningResult planning = PlanningService.plan(player, anchor, target, count);
        if (!planning.craftable()) {
            throw new IllegalStateException(planning.error());
        }
        return createOrder(player, anchor, new CraftResource(CraftResource.Kind.ITEM, target), count, planning.steps(),false,planning.seedReserves());
    }

    public static CraftOrder submitPlanned(
            ServerPlayer player,
            GlobalPos anchor,
            CraftResource target,
            long count,
            java.util.List<OrderStep> steps) {
        return submitPlanned(player, anchor, target, count, steps, false);
    }
    public static CraftOrder submitPlanned(ServerPlayer player, GlobalPos anchor,
            CraftResource target, long count, java.util.List<OrderStep> steps, boolean ignoreComponents) {
        return submitPlanned(player,anchor,target,count,steps,ignoreComponents,Map.of());
    }
    public static CraftOrder submitPlanned(ServerPlayer player, GlobalPos anchor,
            CraftResource target, long count, java.util.List<OrderStep> steps, boolean ignoreComponents,
            Map<CraftResource,Long> seedReserves) {
        if (count < 1 || count > 1_000_000L || steps.isEmpty()
                || !steps.getLast().output().equals(target)) {
            throw new IllegalStateException("error.recursivecraft.order_failed");
        }
        if ((UpgradePlanning.upgrade(target) != null || MimeticUpgradePlanning.upgrade(target) != null) && count != 1)
            throw new IllegalStateException("error.recursivecraft.invalid_amount");
        var network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            throw new IllegalStateException("error.recursivecraft.network_permission");
        }
        return createOrder(player, anchor, target, count, steps, ignoreComponents,seedReserves);
    }

    private static CraftOrder createOrder(
            ServerPlayer player,
            GlobalPos anchor,
            CraftResource target,
            long count,
            java.util.List<OrderStep> steps) {
        return createOrder(player, anchor, target, count, steps, false);
    }
    private static CraftOrder createOrder(ServerPlayer player, GlobalPos anchor, CraftResource target,
            long count, java.util.List<OrderStep> steps, boolean ignoreComponents) {
        return createOrder(player,anchor,target,count,steps,ignoreComponents,Map.of());
    }
    private static CraftOrder createOrder(ServerPlayer player, GlobalPos anchor, CraftResource target,
            long count, java.util.List<OrderStep> steps, boolean ignoreComponents,Map<CraftResource,Long> seedReserves) {
        if (steps.stream().anyMatch(step -> step.family().equals(LightningGeneration.FAMILY))) {
            var network = AeNetworkLink.resolve(player.server, anchor).orElseThrow();
            String error = LightningGeneration.capacity(network.grid(), player);
            if (!error.isEmpty()) throw new IllegalStateException(error);
        }
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        if (data.recoveryBlocked(player.server, anchor))
            throw new IllegalStateException("order.recursivecraft.saved_data_frozen");
        long active = data.activeOrders().stream().filter(order -> order.owner().equals(player.getUUID())).count();
        if (active >= MAX_ACTIVE_PER_PLAYER) {
            throw new IllegalStateException("error.recursivecraft.too_many_orders");
        }
        steps = ignoreComponents ? steps : mergeEquivalentSteps(player, data, anchor, steps).steps();
        CraftOrder order = new CraftOrder(
                UUID.randomUUID(), player.getUUID(), anchor, target, count,
                steps, player.serverLevel().getGameTime());
        var plannerHost=dev.recursivecraft.content.ContainerPlannerBlockEntity.find(player.server,anchor);
        if(plannerHost!=null)order.containerPlannerId(plannerHost.identity());
        // G2：把此刻的玩家级用量覆盖表冻结进订单，之后即使玩家重新规划物品改写了覆盖表，
        // 在跑订单也只按自己这套用量执行，不会因 expectedAmount 与 outputPerCraft 漂移而卡死。
        order.setAmountOverrides(data.recipeAmountOverrides(player.getUUID()));
        order.ignoreItemComponents(ignoreComponents);
        var network = AeNetworkLink.resolve(player.server, anchor).orElseThrow();
        var requirements = OrderMaterialRequirements.calculate(steps, null, Map.of(),
                step -> orderSpec(player, data, anchor, step, order.amountOverrides(), ignoreComponents),
                ignoreComponents,OrderMaterialRequirements.completionStock(target,count,seedReserves,
                        java.util.Optional.ofNullable(JeiSelectionPlanning.snapshot(player,target)).map(ExternalRecipeSnapshot::toSpec).orElse(null)));
        long requiredBytes = AeCraftingCapacity.requiredBytes(steps, requirements);
        var profile = dev.recursivecraft.data.TerminalProgressionData.get(player.server)
                .profile(player.getUUID(), anchor);
        if (!AeCpuAssignments.canRunNow(network.grid(), requiredBytes, profile.quantumCpuUpgrade))
            throw new IllegalStateException(CraftingStorageNotice.encode(requiredBytes,
                    AeCpuAssignments.availableStorage(network.grid())));
        order.storageBytes(requiredBytes);
        if (AeCpuAssignments.lanes(order, network.grid(), profile.manualCpu,
                profile.selectedCpuId, profile.quantumCpuUpgrade) == 0 && order.nativeGeneration() == null)
            throw new IllegalStateException(CraftingStorageNotice.encode(requiredBytes,
                    AeCpuAssignments.availableStorage(network.grid())));
        try {
            OrderMaterialReservation.reserve(player, network.grid(), order, requirements);
        } catch (RuntimeException failure) {
            if (!order.recoveryLocked()) order.fail(order.sandbox().isEmpty() ? "order.recursivecraft.reservation_failed"
                    : "order.recursivecraft.reservation_refund_pending", player.serverLevel().getGameTime());
            data.putOrder(order);
            try { AeCpuAssignments.reset(order, network.grid()); }
            catch (RuntimeException resetFailure) { failure.addSuppressed(resetFailure); }
            RecursiveCraftMod.LOGGER.error("Material reservation failed for order {}; remaining assets={}",
                    order.id(), order.sandbox(), failure);
            throw failure;
        }
        data.putOrder(order);
        return order;
    }

    private static RecipeSpec<CraftResource> orderSpec(ServerPlayer player, CraftlineSavedData data,
            GlobalPos anchor, OrderStep step, Map<String, Long> overrides) {
        return orderSpec(player, data, anchor, step, overrides, false);
    }

    static long requiredStorageBytes(ServerPlayer player, GlobalPos anchor,
            List<OrderStep> steps, boolean ignoreComponents) {
        return requiredStorageBytes(player,anchor,steps,ignoreComponents,Map.of());
    }
    static long requiredStorageBytes(ServerPlayer player, GlobalPos anchor,
            List<OrderStep> steps, boolean ignoreComponents,Map<CraftResource,Long> completionStock) {
        return AeCraftingCapacity.requiredBytes(steps,materialRequirements(player,anchor,steps,ignoreComponents,completionStock));
    }
    static Map<CraftResource,Long> materialRequirements(ServerPlayer player,GlobalPos anchor,
            List<OrderStep> steps,boolean ignoreComponents,Map<CraftResource,Long> completionStock) {
        var data = CraftlineSavedData.get(player.server);
        var overrides = data.recipeAmountOverrides(player.getUUID());
        return OrderMaterialRequirements.calculate(steps, null, Map.of(),
                new OrderRecipeMemo(step -> orderSpec(player, data, anchor, step, overrides, ignoreComponents)),
                ignoreComponents,completionStock);
    }
    private static RecipeSpec<CraftResource> orderSpec(ServerPlayer player, CraftlineSavedData data,
            GlobalPos anchor, OrderStep step, Map<String, Long> overrides, boolean ignoreComponents) {
        NativeOrderRecipe nativeRecipe = NativeOrderRecipeResolver.resolve(player.server, player, step, ignoreComponents);
        var external = nativeRecipe == null ? BindingService.externalRecipeFor(
                player.server, data, anchor, step.recipeId(), step.output()) : null;
        return RecipeAmountOverrides.apply(nativeRecipe != null ? nativeRecipe.spec()
                : external == null ? null : external.toSpec(), overrides);
    }

    private record MergedSteps(List<OrderStep> steps, int[] mapping) { }

    private static MergedSteps mergeEquivalentSteps(ServerPlayer player, CraftlineSavedData data,
                                                       GlobalPos anchor, List<OrderStep> source) {
        record MergeKey(RecipeKey recipe, long outputPerCraft) { }
        var work = new java.util.ArrayList<dev.recursivecraft.planner.OrderCoalescer.Work<MergeKey, String>>();
        for (OrderStep step : source) {
            NativeOrderRecipe nativeRecipe = NativeOrderRecipeResolver.resolve(player.server, player, step);
            var external = nativeRecipe == null ? BindingService.externalRecipeFor(
                    player.server, data, anchor, step.recipeId(), step.output()) : null;
            var spec = nativeRecipe != null ? nativeRecipe.spec() : external == null ? null : external.toSpec();
            Set<String> inputs = new HashSet<>(), outputs = new HashSet<>();
            addDependencyResource(outputs, step.output());
            boolean barrier = spec == null || step.family().equals("recursivecraft:trade")
                    || step.family().equals("crafting") && (nativeRecipe == null
                    || !CraftingExecutor.plainRecipe(nativeRecipe.holder()));
            if (spec != null) {
                addSelectedInputs(inputs, step, spec);
                spec.byproducts().forEach(value -> addDependencyResource(outputs, value.resource()));
            }
            work.add(new dev.recursivecraft.planner.OrderCoalescer.Work<>(
                    new MergeKey(new RecipeKey(nativeRecipe == null ? step.recipeId() : nativeRecipe.holder().id(),
                            step.family(), step.output(), canonicalInputs(step, spec),false), step.outputPerCraft()),
                    step.operations(), inputs, outputs, barrier));
        }
        var groups = dev.recursivecraft.planner.OrderCoalescer.mergeAcyclic(work);
        var merged = groups.stream().map(group -> {
            OrderStep step = source.get(group.source());
            return new OrderStep(step.recipeId(), step.family(), step.output(), group.operations(),
                    step.outputPerCraft(), step.preferredIngredients());
        }).toList();
        return new MergedSteps(merged, dev.recursivecraft.planner.OrderCoalescer.mapping(work, groups));
    }

    private static void ensureDependencies(
            MinecraftServer server, ServerPlayer player, CraftlineSavedData data, CraftOrder order) {
        Object version = server.getRecipeManager();
        if (DEPENDENCY_VERSIONS.get(order) == version) return;
        var merged = order.ignoreItemComponents()
                ? new MergedSteps(order.steps(), java.util.stream.IntStream.range(0, order.steps().size()).toArray())
                : mergeEquivalentSteps(player, data, order.networkAnchor(), order.steps());
        if (!merged.steps().equals(order.steps())) {
            order.mergeSteps(merged.steps(), merged.mapping());
            data.changed();
        }
        List<OrderDependencies.Flow<String>> accesses = new java.util.ArrayList<>();
        List<RecipeSpec<CraftResource>> specs = new java.util.ArrayList<>();
        for (OrderStep step : order.steps()) {
            NativeOrderRecipe nativeRecipe = NativeOrderRecipeResolver.resolve(server, player, step, order.ignoreItemComponents());
            ExternalRecipeSnapshot external = nativeRecipe != null ? null : BindingService.externalRecipeFor(
                    server, data, order.networkAnchor(), step.recipeId(), step.output());
            RecipeSpec<CraftResource> spec = nativeRecipe != null ? nativeRecipe.spec()
                    : external == null ? null : external.toSpec();
            spec = RecipeAmountOverrides.apply(spec, order.amountOverrides());
            specs.add(spec);
            Set<String> inputs = new HashSet<>(), outputs = new HashSet<>();
            addDependencyResource(outputs, step.output());
            boolean barrier = spec == null || step.family().equals("recursivecraft:trade");
            if (spec != null) {
                addSelectedInputs(inputs, step, spec);
                spec.byproducts().forEach(output -> addDependencyResource(outputs, output.resource()));
            }
            if (step.family().equals("crafting") && (nativeRecipe == null
                    || !CraftingExecutor.plainRecipe(nativeRecipe.holder()))) barrier = true;
            accesses.add(new OrderDependencies.Flow<>(inputs, outputs, barrier));

        }
        order.setDependencies(OrderDependencies.streaming(accesses));
        INPUT_CLAIMS.put(order, OrderInputClaims.of(order.steps(), specs, order.ignoreItemComponents()));
        DEPENDENCY_VERSIONS.put(order, version);
    }

    private static void addSelectedInputs(Set<String> inputs, OrderStep step, RecipeSpec<CraftResource> spec) {
        for (int index = 0; index < spec.ingredients().size(); index++) {
            var ingredient = spec.ingredients().get(index);
            CraftResource selected = index < step.preferredIngredients().size() ? step.preferredIngredients().get(index) : null;
            if (selected != null && ingredient.alternatives().contains(selected)) addDependencyResource(inputs, selected);
            else ingredient.alternatives().forEach(resource -> addDependencyResource(inputs, resource));
        }
    }

    private static List<CraftResource> canonicalInputs(OrderStep step, RecipeSpec<CraftResource> spec) {
        if (spec == null) return step.preferredIngredients();
        var result = new java.util.ArrayList<CraftResource>();
        for (int i = 0; i < spec.ingredients().size(); i++) {
            var alternatives = spec.ingredients().get(i).alternatives();
            CraftResource selected = i < step.preferredIngredients().size() ? step.preferredIngredients().get(i) : null;
            if (selected != null && alternatives.contains(selected)) result.add(selected);
            else if (alternatives.size() == 1) result.add(alternatives.getFirst());
            else return step.preferredIngredients();
        }
        return List.copyOf(result);
    }

    private static void addDependencyResource(Set<String> resources, CraftResource resource) {
        if (resource == null) return;
        // Component variants share a conservative reservation; fluid recipes may consume buckets.
        resources.add(resource.kind() + "|" + resource.id());
        if (resource.kind() == CraftResource.Kind.ITEM) {
            var item = BuiltInRegistries.ITEM.get(resource.id());
            var remainder = item.getCraftingRemainingItem();
            if (remainder != null) resources.add(CraftResource.Kind.ITEM + "|" + BuiltInRegistries.ITEM.getKey(remainder));
        } else if (resource.kind() == CraftResource.Kind.FLUID) {
            var bucket = BuiltInRegistries.FLUID.get(resource.id()).getBucket();
            if (bucket != null) resources.add(CraftResource.Kind.ITEM + "|" + BuiltInRegistries.ITEM.getKey(bucket));
            resources.add(CraftResource.Kind.ITEM + "|minecraft:bucket");
        }
    }

    public static boolean cancel(ServerPlayer player, UUID orderId) {
        return cancel(player, orderId, true);
    }
    /** Background stock control must not discard an unrelated interactive planning session. */
    public static boolean cancelReplenishment(ServerPlayer player, UUID orderId) {
        var order=CraftlineSavedData.get(player.server).order(orderId);
        return order != null && order.replenishmentRule() != null && cancel(player, orderId, false);
    }
    private static boolean cancel(ServerPlayer player, UUID orderId, boolean clearPlan) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null || order.recoveryLocked() || order.terminal()
                || (!order.owner().equals(player.getUUID()) && !player.hasPermissions(2))) {
            return false;
        }
        order.cancel(player.serverLevel().getGameTime());
        AeNetworkLink.resolve(player.server, order.networkAnchor()).ifPresent(n -> AeCpuAssignments.sync(order, n.grid()));
        OrderAccelerationService.onOrderClosed(player.server, order);
        if(clearPlan) {
            PlanningSessionService.discard(player.getUUID(), order.networkAnchor());
            data.clearLastPlan(player.getUUID());
        }
        AeNetworkLink.resolve(player.server, order.networkAnchor())
                .ifPresent(network -> AeInventorySnapshotCache.invalidate(network.grid()));
        data.changed();
        return true;
    }

    /** AE's cancel button is authoritative for the order owning that native job. */
    static void cancelFromAe(MinecraftServer server, CraftOrder order, appeng.api.networking.IGrid grid) {
        if (order.recoveryLocked() || order.terminal()) return;
        order.cancel(server.overworld().getGameTime());
        OrderAccelerationService.onOrderClosed(server, order);
        PlanningSessionService.discard(order.owner(), order.networkAnchor());
        CraftlineSavedData data = CraftlineSavedData.get(server);
        data.clearLastPlan(order.owner());
        AeInventorySnapshotCache.invalidate(grid);
        data.changed();
    }

    public static boolean togglePause(ServerPlayer player, UUID orderId) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null || order.recoveryLocked() || order.terminal()
                || (!order.owner().equals(player.getUUID()) && !player.hasPermissions(2))) {
            return false;
        }
        long gameTime = player.serverLevel().getGameTime();
        if (order.status() == CraftOrder.Status.PAUSED && order.message().startsWith("order.recursivecraft.native_")) {
            var network = AeNetworkLink.resolve(player.server, order.networkAnchor()).orElse(null);
            if (network == null) return false;
            AeCpuAssignments.reset(order, network.grid());
        }
        boolean changed = order.status() == CraftOrder.Status.PAUSED
                ? !order.message().equals("order.recursivecraft.alias_receipt_review") && order.resume(gameTime)
                : order.pause(gameTime);
        if (changed) data.changed();
        return changed;
    }

    /**
     * G1「重新开始任务」：检查订单当前状态与它占用的机器——
     * 把机器里残留的内容强制回收回 AE（{@code force=true} 的显式回收，
     * 与「进料前例行清理」不同，可以清掉正在跑的机器），
     * 然后把这些机器通道作废并重新排队，最后把订单拉回运行态让调度器立刻重新发料。
     *
     * <p>全程不新建任务、不动已完成进度；已经做出来的产物在回收时一并回网。
     *
     * @return 结果语言键，供终端提示使用。
     */
    public static String restart(ServerPlayer player, UUID orderId) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null || order.recoveryLocked() || order.terminal()
                || (!order.owner().equals(player.getUUID()) && !player.hasPermissions(2))) {
            return "error.recursivecraft.order_not_restarted";
        }
        MinecraftServer server = player.server;
        long gameTime = player.serverLevel().getGameTime();
        AeNetworkLink.ResolvedNetwork network =
                AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            return "error.recursivecraft.order_restart_offline";
        }
        try (var isolated = OrderSandbox.enter(order, network.grid())) {
        // 「检查材料情况」：等待输入材料的订单，卡点在材料侧而不是机器侧，提示要分开说。
        boolean waitingInputs = order.status() == CraftOrder.Status.WAITING_INPUTS;
        // machineWaits() 返回快照，因此可以在遍历中安全地把通道逐个摘掉。
        java.util.List<CraftOrder.MachineWait> lanes = order.machineWaits();
        // 先全部回收成功，再统一重排队——避免回收失败时留下「半清空」的机器。
        int cleared = 0;
        for (var wait : lanes) if (wait.supply() != null) wait.supply().returning = true;
        data.changed();
        for (CraftOrder.MachineWait wait : lanes) {
            if (wait.supply() != null && !wait.supply().refund(player, network.grid())) {
                data.changed(); return "error.recursivecraft.order_restart_reclaim_failed";
            }
            if (wait.supply() != null && !wait.supply().matches(BindingService.bindingForWait(server, data, order.networkAnchor(), wait))) continue;
            if (waitDestroyed(server, wait)) continue;
            MachineExecutor.ReclaimResult reclaim =
                    MachineExecutor.reclaimAll(player, network.grid(), wait);
            if (!reclaim.complete()) {
                data.changed();
                return "error.recursivecraft.order_restart_reclaim_failed";
            }
            cleared++;
        }
        for (CraftOrder.MachineWait wait : lanes) {
            requeueSuppliedWait(order, wait, gameTime + 1);
        }
        order.restartNow(gameTime);
        AeInventorySnapshotCache.invalidate(network.grid());
        data.changed();
        if (cleared == 0 && !waitingInputs) {
            return "message.recursivecraft.order_restart_no_blockage";
        }
        return waitingInputs
                ? "message.recursivecraft.order_restarted_waiting_inputs"
                : "message.recursivecraft.order_restarted";
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer());
    }

    /** 配方索引期要评估方块掉落（见 ServerLevelHint），服务端一起来就把 level 备好。 */
    public static void onServerStarted(net.neoforged.neoforge.event.server.ServerStartedEvent event) {
        dev.recursivecraft.minecraft.ServerLevelHint.set(event.getServer().overworld());
    }

    static void tick(MinecraftServer server) {
        dev.recursivecraft.minecraft.ServerLevelHint.set(server.overworld());
        JdtGooReviveService.onServerTick(server);
        OrderVisualsService.beginTick();
        CraftlineSavedData data = CraftlineSavedData.get(server);
        MachineIdentity.migrate(server, data);
        List<CraftOrder> scheduled = data.ordersToTick().stream()
                .filter(order -> !order.recoveryLocked())
                .sorted(Comparator.comparingLong(CraftOrder::createdAt).thenComparing(CraftOrder::id))
                .toList();
        AeCpuAssignments.retain(scheduled.stream()
                .filter(order -> !order.terminal())
                .map(CraftOrder::id).collect(java.util.stream.Collectors.toSet()));
        Set<MachineSlot> reservedMachines = reservedMachines(data);
        long gameTime = server.overworld().getGameTime();
        for (CraftOrder order : scheduled) {
            order.observeTick(gameTime);
            if (gameTime % 20 == 0) sampleOrderPower(server, order);
        }
        if (!scheduled.isEmpty() && gameTime % 20 == 0) data.changed();
        MachineRefunds.flush(server, gameTime);
        MachineRecoveryService.tick(server, gameTime);
        OrderWorkBudget budget = OrderWorkBudget.withoutDeadline(Long.MAX_VALUE, Integer.MAX_VALUE);
        java.util.Map<dev.recursivecraft.data.TerminalProgressionData.Profile,OrderWorkBudget> growthBudgets=new java.util.HashMap<>();
        OrderWorkBudget debugBudget=null;
        int orderOffset = scheduled.isEmpty() ? 0 : (int) (gameTime % scheduled.size());
        for (int orderIndex = 0; orderIndex < scheduled.size() && budget.hasTime(); orderIndex++) {
            CraftOrder order = scheduled.get((orderOffset + orderIndex) % scheduled.size());
            try {
            if (order.containerPlannerId()!=null) {
                var planner=dev.recursivecraft.content.ContainerPlannerBlockEntity.find(server,order.networkAnchor());
                if(planner==null||!planner.identity().equals(order.containerPlannerId())||!planner.healthy())continue;
            }
            if (order.nativeGeneration() != null) {
                var receiptNetwork = AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
                if (receiptNetwork != null) AeCpuAssignments.sync(order, receiptNetwork.grid());
            }
            if (order.status() == CraftOrder.Status.PAUSED) continue;
            if (order.nextActionTick() > gameTime) continue;
            if (order.status() == CraftOrder.Status.CANCELLED || order.status() == CraftOrder.Status.ERROR) {
                drainCancelledOrder(server, data, order, reservedMachines, gameTime);
                continue;
            }
            if (order.status() == CraftOrder.Status.COMPLETE && order.isolated()) {
                ServerPlayer owner = server.getPlayerList().getPlayer(order.owner());
                var targetNetwork = AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
                if (owner != null && targetNetwork != null && AeNetworkLink.canAccess(owner, targetNetwork.grid()))
                    OrderMaterialReservation.settle(owner, targetNetwork.grid(), order);
                continue;
            }
            if (order.terminal()) continue;
            ServerPlayer player = server.getPlayerList().getPlayer(order.owner());
            if (player == null) {
                order.waitFor(CraftOrder.Status.WAITING_NETWORK,
                        "order.recursivecraft.owner_offline", gameTime + RETRY_INTERVAL);
                data.changed();
                continue;
            }
            AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(server, order.networkAnchor()).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
                order.waitFor(CraftOrder.Status.WAITING_NETWORK,
                        "order.recursivecraft.network_offline", gameTime + RETRY_INTERVAL);
                data.changed();
                continue;
            }
            ensureDependencies(server, player, data, order);
            var profile=dev.recursivecraft.data.TerminalProgressionData.get(server).profile(player.getUUID(),order.networkAnchor());
            boolean debug=dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player);
            int parallel=AeCpuAssignments.lanes(order, network.grid(), profile.manualCpu,
                    profile.selectedCpuId, profile.quantumCpuUpgrade);
            if (parallel == 0) {
                if (order.status() == CraftOrder.Status.PAUSED) { data.changed(); continue; }
                if (!order.message().equals("order.recursivecraft.waiting_cpu")) {
                    order.waitFor(CraftOrder.Status.WAITING_MACHINE,
                            "order.recursivecraft.waiting_cpu", gameTime + 1);
                    data.changed();
                }
                continue;
            }
            if (debug) parallel = Math.max(1, profile.baselineParallel);
            OrderWorkBudget speedBudget;
            if(debug) {
                if(debugBudget==null)debugBudget=budget.child(profile.baselineOperations,profile.baselineDispatch);
                OrderWorkBudget parent=debugBudget;
                speedBudget=growthBudgets.computeIfAbsent(profile,ignored->
                        parent.child(profile.operationsLimit(true),Integer.MAX_VALUE));
            } else {
                speedBudget=growthBudgets.computeIfAbsent(profile,ignored->
                        budget.child(profile.operationsLimit(false),Integer.MAX_VALUE));
            }
            OrderWorkBudget orderBudget = speedBudget.child(Long.MAX_VALUE,
                    Math.max(0, parallel - VirtualRecipeOrderFlow.physicalWaits(order)));
            int size = order.steps().size();
            int offset = size == 0 ? 0 : NEXT_STEPS.getOrDefault(order, 0) % size;
            boolean madeProgress;
            do {
                madeProgress = false;
                for (int scanned = 0; scanned < size && budget.hasTime(); scanned++) {
                    int stepIndex = (offset + scanned) % size;
                    NEXT_STEPS.put(order, (stepIndex + 1) % size);
                    if (order.stepActionTick(stepIndex) > gameTime) continue;
                    if (!order.stepReady(stepIndex) && order.machineWaits(stepIndex).isEmpty()) continue;
                    OrderWorkBudget stepBudget = orderBudget.admitStep();
                    if (stepBudget == null) break;
                    long before = order.returnedAmount(stepIndex);
                    order.selectExecutionStep(stepIndex);
                    try (var isolated = OrderSandbox.enter(order, network.grid(), stepIndex, INPUT_CLAIMS.get(order))) {
                        processStep(server, data, order, player, network, reservedMachines, gameTime, stepIndex, stepBudget);
                    }
                    if (order.status() == CraftOrder.Status.COMPLETE && order.isolated())
                        OrderMaterialReservation.settle(player, network.grid(), order);
                    AeCpuAssignments.sync(order, network.grid());
                    madeProgress |= order.returnedAmount(stepIndex) > before;
                    if (order.terminal()) break;
                }
                // A finished workbench step can unlock an earlier node in this
                // scan immediately. Never spin on blocked inputs or machine waits.
            } while (madeProgress && !order.terminal() && orderBudget.allowance(1) > 0);
            // Execute the committed route; stalled stock never triggers a new recipe solve.
            } catch (RuntimeException exception) {
                RecursiveCraftMod.LOGGER.error("Recursive order {} failed during server tick", order.id(), exception);
                if (!order.terminal()) {
                    int failedStep=order.executionStepIndex();
                    if(failedStep<0 || failedStep>=order.steps().size())failedStep=-1;
                    order.fail(OrderFailureNotice.encode(exception,failedStep), gameTime);
                }
                data.changed();
            } finally {
                order.selectExecutionStep(-1);
            }
        }
        OrderVisualsService.flush(server, scheduled, gameTime);
    }

    private static void sampleOrderPower(MinecraftServer server, CraftOrder order) {
        double rate = 0;
        boolean measured = false;
        Set<MachineSlot> sampled = new HashSet<>();
        for (CraftOrder.MachineWait wait : order.machineWaits()) {
            if (!sampled.add(MachineSlot.of(wait))) continue;
            var level = server.getLevel(wait.dimension());
            if (level == null || !level.isLoaded(wait.position())) continue;
            for (PowerGridMeter.Device device : PowerGridMeter.devices(level, wait.position(), 0)) {
                double used = device.consumption();
                if (Double.isFinite(used)) {
                    rate += Math.max(0, used);
                    measured = true;
                }
            }
        }
        if (measured) order.observePower(rate);
    }

    private static void processStep(
            MinecraftServer server, CraftlineSavedData data, CraftOrder order, ServerPlayer player,
            AeNetworkLink.ResolvedNetwork network, Set<MachineSlot> reservedMachines, long gameTime,
            int stepIndex, OrderWorkBudget budget) {
            OrderStep step = order.activeStep();
            if (step == null) {
                completeOperations(player, order, 1, gameTime);
                data.changed();
                return;
            }
            if (step.family().equals("recursivecraft:trade")) {
                long remaining = Math.max(0, step.operations() - order.completedOperations());
                int requested = (int) budget.allowance(Math.min(256, remaining));
                if (requested == 0 || !budget.beginOperation()) return;
                var result = VillagerTradeStationBlockEntity.executePlanningRecipe(
                        player, order.networkAnchor(), step.recipeId(), requested);
                if (result.completed() > 0) {
                    budget.used(result.completed());
                    recordMachineQuestOutput(player, order.networkAnchor(), step.output(),
                            safeMultiply(step.outputPerCraft(), result.completed()), true);
                    completeOperations(player, order, result.completed(), gameTime);
                }
                if (result.completed() < requested && !order.terminal()) {
                    if (result.error().equals("offer_changed") || result.error().equals("index_changed")) {
                        order.fail("order.recursivecraft.recipe_unavailable", gameTime);
                    } else {
                        String message = result.error().equals("network_full")
                                ? "order.recursivecraft.network_full"
                                : result.error().equals("network_offline")
                                        ? "order.recursivecraft.machine_offline"
                                        : "order.recursivecraft.waiting_inputs";
                        order.waitFor(result.error().equals("network_offline")
                                        ? CraftOrder.Status.WAITING_MACHINE
                                        : CraftOrder.Status.WAITING_INPUTS,
                                message, gameTime + RETRY_INTERVAL);
                    }
                }
                data.changed();
                return;
            }

            if (step.family().equals(JeiSelectionPlanning.FAMILY)) {
                // The mother node is a planning barrier. Its children have already
                // completed; no fake bundle item is created or consumed.
                if (budget.beginOperation()) {
                    budget.used(1);
                    completeOperations(player, order, 1, gameTime);
                    data.changed();
                }
                return;
            }

            NativeOrderRecipe nativeRecipe = NativeOrderRecipeResolver.resolve(server, player, step, order.ignoreItemComponents());
            RecipeHolder<?> holder = nativeRecipe == null ? null : nativeRecipe.holder();
            ExternalRecipeSnapshot external = nativeRecipe != null ? null : BindingService.externalRecipeFor(
                    server, data, order.networkAnchor(), step.recipeId(), step.output());
            RecipeSpec<CraftResource> recipeSpec = nativeRecipe != null
                    ? nativeRecipe.spec()
                    : external == null ? null : external.toSpec();
            recipeSpec = RecipeAmountOverrides.apply(
                    recipeSpec, order.amountOverrides());
            if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(step.family())) {
                processVirtualEnchanter(server, data, order, player, network, reservedMachines,
                        gameTime, stepIndex, budget, holder, recipeSpec);
                data.changed();
                return;
            }
            if (recipeSpec == null) {
                order.fail("order.recursivecraft.recipe_unavailable", gameTime);
                data.changed();
                return;
            }

            if (step.family().equals(UpgradePlanning.FAMILY)) {
                if (step.operations() != 1 || order.completedOperations() > 0 || !budget.beginOperation()) return;
                var upgrade = UpgradePlanning.upgrade(step.output());
                String error = upgrade != null
                        ? UpgradePlanning.execute(player, network.grid(), order.networkAnchor(), upgrade, step.preferredIngredients())
                        : MimeticUpgradePlanning.execute(player, network.grid(), order.networkAnchor(),
                                MimeticUpgradePlanning.upgrade(step.output()), step.preferredIngredients());
                if (error.isEmpty()) { budget.used(1); completeOperations(player, order, 1, gameTime); }
                else order.waitFor(CraftOrder.Status.WAITING_INPUTS, error, gameTime + RETRY_INTERVAL);
                data.changed();
                return;
            }

            if (step.family().equals(ChiselAutomation.FAMILY)) {
                if (!budget.beginOperation()) return;
                String error = ChiselAutomation.execute(player, network.grid(), order.networkAnchor(),
                        step.recipeId(), step.output(), step.preferredIngredients());
                if (error.isEmpty()) { budget.used(1); completeOperations(player, order, 1, gameTime); }
                else order.waitFor(CraftOrder.Status.WAITING_INPUTS, error, gameTime + RETRY_INTERVAL);
                data.changed();
                return;
            }

            if (holder != null && holder.value() instanceof dev.recursivecraft.content.PentaclePackageRecipe pack) {
                if (!budget.beginOperation()) return;
                String error = PentaclePackageCrafting.craft(player, network.grid(), order.networkAnchor(), pack, step.preferredIngredients());
                if (error.isEmpty()) { budget.used(1); completeOperations(player, order, 1, gameTime); }
                else order.waitFor(CraftOrder.Status.WAITING_INPUTS, error, gameTime + RETRY_INTERVAL);
                data.changed();
                return;
            }

            boolean collectionBlocked = false;
            String collectionMessage = "order.recursivecraft.machine_processing";
            // 工作机器回传速度 = 配置基准 × (逻辑矩阵数 + 1)：矩阵是成长属性，矩阵越多，
            // 每台机器每刻能回传到 AE 的产物越多（合成、投料会随矩阵提速，回传必须同步跟上）。
            long matrixFactor = MatrixSpeed.multiplier(server, order.owner(), order.networkAnchor());
            long speedFactor = Math.max(1, order.acceleration());
            long returnFactor = matrixFactor > Long.MAX_VALUE / speedFactor
                    ? Long.MAX_VALUE : matrixFactor * speedFactor;
            long returnLimit = order.machineWaits(stepIndex).isEmpty() ? Long.MAX_VALUE
                    : MatrixSpeed.scale(RecursiveCraftConfig.orderMachineReturnBase(), returnFactor);
            var pollingLanes = new ArrayList<>(order.machineWaits(stepIndex));
            if (!pollingLanes.isEmpty()) java.util.Collections.rotate(pollingLanes, -(int) (gameTime % pollingLanes.size()));
            int polledLanes = 0;
            for (CraftOrder.MachineWait wait : pollingLanes) {
                if (polledLanes++ > 0 && !budget.hasTime()) break;
                MachineBinding liveBinding = BindingService.bindingForWait(server, data, order.networkAnchor(), wait);
                boolean stillAssigned = liveBinding != null
                        && BindingService.matchesNetwork(server, liveBinding, order.networkAnchor(), network.grid())
                        && liveBinding.recipeFamilies().contains(step.family());
                var worldJob = WorldInteractionBuffer.get(server).jobs.get(GlobalPos.of(wait.dimension(), wait.position()));
                if(wait.supply()==null&&stillAssigned&&worldJob==null&&net.neoforged.fml.ModList.get().isLoaded("mekanism")
                        &&MekanismConversionExecutor.recoverLegacy(player,network.grid(),order.networkAnchor(),wait,holder,recipeSpec)){
                    reservedMachines.remove(MachineSlot.of(wait));budget.releaseDispatch();order.requeueMachineWait(wait,gameTime+1);
                    AeInventorySnapshotCache.invalidate(network.grid());data.changed();continue;
                }
                stillAssigned |= worldJob != null && worldJob.owner.equals(player.getUUID())
                        && AeNetworkLink.same(worldJob.network, order.networkAnchor());
                boolean destroyed = waitDestroyed(server, wait);
                if (step.family().equals("useless_mod:advanced_alloy_furnace") && wait.supply() != null
                        && !wait.supply().returning() && !wait.supply().coversNativeInputs(recipeSpec, wait.operations())) {
                    // Old unit-count plans cannot complete their promised native batch. Normal
                    // error cleanup refunds the owned supplies and machine residue; replan with real counts.
                    order.fail("order.recursivecraft.recipe_amounts_changed", gameTime);
                    data.changed();
                    return;
                }
                if (wait.supply() != null) {
                    var supply = wait.supply();
                    if (!stillAssigned || destroyed || !supply.matches(liveBinding)) {
                        supply.returning = true;
                        supply.refund(player, network.grid());
                        // Never send to or empty a replacement machine, and never silently recreate a spent batch.
                        order.fail("order.recursivecraft.supply_target_changed", gameTime);
                        data.changed();
                        return;
                    }
                    if (supply.returning()) {
                        var cleanup = MachineExecutor.reclaimAll(player, network.grid(), wait);
                        if (cleanup.complete()) {
                            requeueSuppliedWait(order, wait, gameTime + 1);
                            reservedMachines.remove(MachineSlot.of(wait)); budget.releaseDispatch();
                        } else { collectionBlocked = true; collectionMessage = cleanup.message(); }
                        data.changed();
                        continue;
                    }
                    supply.send(server.getLevel(wait.dimension()), wait.position(), gameTime);
                    if (supply.pending() || supply.uncertain) {
                        collectionBlocked = true;
                        collectionMessage = supply.message().isEmpty() ? "order.recursivecraft.supply_blocked" : supply.message();
                    }
                    data.changed();
                }
                if (!stillAssigned || destroyed) {
                    if (!destroyed) {
                        MachineExecutor.ReclaimResult recovery = MachineExecutor.reclaimAll(
                                player, network.grid(), wait);
                        if (!recovery.complete()) {
                            collectionBlocked = true;
                            collectionMessage = recovery.message();
                            continue;
                        }
                    }
                    reservedMachines.remove(MachineSlot.of(wait));
                    budget.releaseDispatch();
                    order.requeueMachineWait(wait, gameTime + 1);
                    AeInventorySnapshotCache.invalidate(network.grid());
                    continue;
                }
                // Repair old multi-operation Powah reservations once their visible output has
                // been collected. Reclaim the excess inputs and retry them one recipe at a time.
                if (wait.supply() == null && MachineBatchPolicy.singleRecipe(wait.blockId()) && wait.operations() > 1
                        && step.outputPerCraft() > 0 && wait.expectedAmount() % step.outputPerCraft() == 0) {
                    var level = server.getLevel(wait.dimension());
                    if (level != null && level.isLoaded(wait.position())
                            && MachineAccess.countExtractable(level, wait.position(),
                            wait.output().itemStack(player.registryAccess())) == 0) {
                        var recovery = MachineExecutor.reclaimAll(player, network.grid(), wait);
                        if (!recovery.complete()) {
                            collectionBlocked = true;
                            collectionMessage = recovery.message();
                            continue;
                        }
                        long alreadyReturned = Math.max(0, wait.operations() - wait.expectedAmount() / step.outputPerCraft());
                        order.requeueMachineWait(wait, gameTime + 1);
                        if (alreadyReturned > 0) completeOperations(player, order, alreadyReturned, gameTime + 1);
                        reservedMachines.remove(MachineSlot.of(wait));
                        budget.releaseDispatch();
                        AeInventorySnapshotCache.invalidate(network.grid());
                        continue;
                    }
                }
                MachineExecutor.CollectResult result = MachineExecutor.collect(
                        player, network.grid(), wait, recipeSpec.byproducts(), returnLimit);
                if (!result.success()) {
                    if (result.message().equals("order.recursivecraft.probabilistic_shortfall")
                            || result.message().equals("order.recursivecraft.ritual_no_entity")
                            || result.message().equals("order.recursivecraft.ritual_no_output")
                            || result.message().equals("order.recursivecraft.ritual_interrupted")) order.fail(result.message(), gameTime);
                    collectionBlocked = true;
                    collectionMessage = result.message();
                } else {
                    if (!(net.neoforged.fml.ModList.get().isLoaded("occultism")
                            && OccultismRitualOutcomes.entityRecipe(holder, player.registryAccess()))) {
                        recordMachineQuestOutput(player, order.networkAnchor(), wait.output(), result.collected(), true);
                    }
                }
                if (result.success() && result.complete()
                        && (wait.supply() == null || !wait.supply().pending() && !wait.supply().uncertain)) {
                    reservedMachines.remove(MachineSlot.of(wait));
                    budget.releaseDispatch();
                    boolean wasTerminal = order.terminal();
                    order.completeMachineWait(wait, gameTime + 1);
                    sendCompletionToast(player, order, wasTerminal);
                } else if (result.success() && result.collected() > 0) {
                    order.recordMachineOutput(wait, result.collected());
                    // Collection proves forward progress. Refill the same physical lane without releasing ownership.
                    long remaining=step.operations()-order.completedOperations(stepIndex)-order.inFlightOperations(stepIndex);
                    if(!step.family().equals("brewing") && remaining>0 && wait.supply()!=null && !wait.supply().pending() && !wait.supply().uncertain
                            && !wait.supply().returning() && liveBinding!=null && budget.hasTime()
                            && !MachineRecoveryService.blocked(server,liveBinding)) {
                        long unreceived=Math.max(0,wait.expectedAmount()-result.collected());
                        // Reserve equivalent shares for other compatible lanes; filled lanes return surplus on later passes.
                        int lanes=Math.max(1,BindingService.machinesFor(server,data,order.networkAnchor(),step.family()).size());
                        long share=ceilDiv(remaining,lanes);
                        var extra=MachineReplenishment.feed(player,network.grid(),liveBinding,recipeSpec,
                                step.preferredIngredients(),share,ceilDiv(unreceived,step.outputPerCraft()));
                        if(extra!=null&&extra.success()) {
                            var latest=order.machineWaits(stepIndex).stream().filter(w->w.position().equals(wait.position())&&w.dimension().equals(wait.dimension())).findFirst().orElseThrow();
                            latest.supply().append(extra.supply());
                            order.remapMachineWait(latest,new CraftOrder.MachineWait(latest.dimension(),latest.position(),latest.blockId(),latest.output(),
                                    Math.addExact(latest.expectedAmount(),extra.expected()),latest.baseline(),Math.addExact(latest.operations(),extra.operations()),stepIndex,latest.supply()));
                            data.changed();
                        }
                    }
                }
                if (result.success() && result.collected() > 0) {
                    dev.recursivecraft.mycelium.MycelialService.pulse(server.getLevel(wait.dimension()),wait.position(),order.networkAnchor(),true);
                    AeMachineWakeup.inventoryChanged(server.getLevel(wait.dimension()), wait.position());
                    OrderVisualsService.receipt(order, stepIndex, result.collected(), wait, !result.complete());
                }
            }
            if (order.terminal() || order.stepComplete(stepIndex)) {
                data.changed();
                return;
            }
            // A blocked lane keeps its reservation; healthy free lanes may still receive work.

            if (step.family().equals("crafting")) {
                if (holder == null || step.output().kind() != CraftResource.Kind.ITEM) {
                    order.fail("order.recursivecraft.recipe_unavailable", gameTime);
                    data.changed();
                    return;
                }
                long remaining = Math.max(0, step.operations() - order.completedOperations());
                long limit = budget.allowance(remaining);
                long completed = 0;
                CraftingExecutor.Attempt result = null;
                Map<AEItemKey, Long> questOutputs = new LinkedHashMap<>();
                Map<AEItemKey, Long> returnedInputs = new LinkedHashMap<>();
                while (completed < limit && budget.beginOperation()) {
                    var batch = CraftingExecutor.craftBatch(
                            player, network.grid(), holder, step.preferredIngredients(),
                            Math.min(512, limit - completed));
                    result = batch.attempt();
                    if (!result.success()) break;
                    AEItemKey outputKey = AEItemKey.of(result.output());
                    if (outputKey != null) questOutputs.merge(outputKey,
                            safeMultiply(result.output().getCount(), batch.operations()), OrderService::safeAdd);
                    result.returns().forEach(stack -> addQuestStack(returnedInputs, stack));
                    completed += batch.operations();
                    budget.used(batch.operations());
                }
                recordQuestStacks(player, order.networkAnchor(), questOutputs, true);
                recordQuestStacks(player, order.networkAnchor(), returnedInputs, false);
                if (completed > 0) completeOperations(player, order, completed, gameTime);
                if (completed < limit && !order.terminal() && result != null && !result.success()) {
                    order.waitFor(CraftOrder.Status.WAITING_INPUTS,
                            result.message(), gameTime + RETRY_INTERVAL);
                }
                data.changed();
                return;
            }

            if (step.family().equals("smithing")) {
                if (holder == null || step.output().kind() != CraftResource.Kind.ITEM) {
                    order.fail("order.recursivecraft.recipe_unavailable", gameTime);
                    data.changed();
                    return;
                }
                long remaining = Math.max(0, step.operations() - order.completedOperations());
                long limit = budget.allowance(remaining);
                long completed = 0;
                CraftingExecutor.Attempt result = null;
                Map<AEItemKey, Long> questOutputs = new LinkedHashMap<>();
                while (completed < limit && budget.beginOperation()) {
                    result = SmithingExecutor.craftOne(
                            player, network.grid(), holder, step.preferredIngredients());
                    if (!result.success()) break;
                    addQuestStack(questOutputs, result.output());
                    completed++;
                    budget.used(1);
                }
                recordQuestStacks(player, order.networkAnchor(), questOutputs, true);
                if (completed > 0) completeOperations(player, order, completed, gameTime);
                if (completed < limit && !order.terminal() && result != null && !result.success()) {
                    order.waitFor(CraftOrder.Status.WAITING_INPUTS,
                            result.message(), gameTime + RETRY_INTERVAL);
                }
                data.changed();
                return;
            }

            if (step.family().equals("stonecutting")) {
                if (holder == null || step.output().kind() != CraftResource.Kind.ITEM) {
                    order.fail("order.recursivecraft.recipe_unavailable", gameTime);
                    data.changed();
                    return;
                }
                long remaining = Math.max(0, step.operations() - order.completedOperations());
                long limit = budget.allowance(remaining);
                long completed = 0;
                CraftingExecutor.Attempt result = null;
                Map<AEItemKey, Long> questOutputs = new LinkedHashMap<>();
                while (completed < limit && budget.beginOperation()) {
                    result = StonecuttingExecutor.craftOne(
                            player, network.grid(), holder, step.preferredIngredients());
                    if (!result.success()) break;
                    addQuestStack(questOutputs, result.output());
                    completed++;
                    budget.used(1);
                }
                recordQuestStacks(player, order.networkAnchor(), questOutputs, true);
                if (completed > 0) completeOperations(player, order, completed, gameTime);
                if (completed < limit && !order.terminal() && result != null && !result.success()) {
                    order.waitFor(CraftOrder.Status.WAITING_INPUTS,
                            result.message(), gameTime + RETRY_INTERVAL);
                }
                data.changed();
                return;
            }

            List<MachineBinding> machines = new ArrayList<>(BindingService.machinesFor(
                    server, data, order.networkAnchor(), step.family()));
            if (!machines.isEmpty()) java.util.Collections.rotate(machines, -(int) (gameTime % machines.size()));
            long undispatched = Math.max(0,
                    step.operations() - order.completedOperations() - order.inFlightOperations());
            List<MachineBinding> availableMachines = machines.stream()
                    .filter(binding -> !reservedMachines.contains(MachineSlot.of(binding)))
                    .filter(binding -> !MachineRecoveryService.blocked(server, binding))
                    .filter(binding -> MachineDispatchBackoff.ready(server, binding, step.recipeId(), order, stepIndex, gameTime))
                    .toList();
            // Keep twenty-use fuel batches on one owned lane; splitting them over empty stands overcharges powder.
            if (undispatched <= 0 || step.family().equals("brewing") && !order.machineWaits(stepIndex).isEmpty()) {
                order.waitFor(CraftOrder.Status.WAITING_MACHINE,
                        collectionBlocked ? collectionMessage : "order.recursivecraft.machine_processing",
                        gameTime + MACHINE_POLL_INTERVAL);
                data.changed();
                return;
            }
            if (availableMachines.isEmpty()) {
                order.waitFor(CraftOrder.Status.WAITING_MACHINE,
                        machines.isEmpty() ? "order.recursivecraft.machine_offline"
                                : collectionBlocked ? collectionMessage : "order.recursivecraft.machine_processing",
                        gameTime + RETRY_INTERVAL);
                data.changed();
                return;
            }

            var dispatchFeedback = new MachineDispatchFeedback();
            int machinesLeft = availableMachines.size();
            for (MachineBinding binding : availableMachines) {
                if (undispatched <= 0 || order.terminal()) break;
                // 凝胶是「单方块六面自并行」的机器：它自己就是 6 路并行，不该再占用「并行机器数」预算，
                // 否则默认并行=1 时绑了多块凝胶也同时只有一块能拿到料（表现为没有平均分配）。
                boolean slotMachine = binding.recipeFamilies().stream()
                        .anyMatch(JustDireGooCompat.families()::contains);
                if (!slotMachine && !budget.dispatch()) break;
                long fairShare = step.family().equals("brewing") ? undispatched : ceilDiv(undispatched, machinesLeft--);
                MachineExecutor.FeedResult feed = MachineExecutor.feedBatch(
                        player, network.grid(), binding, holder, recipeSpec, step.output(),
                        step.preferredIngredients(), fairShare);
                if (!feed.success()) {
                    if (!slotMachine) budget.releaseDispatch();
                    MachineDispatchBackoff.failed(server, binding, step.recipeId(), order, stepIndex, gameTime);
                    dispatchFeedback.failed(feed.message());
                    if (!feed.retryable()) order.fail(feed.message(), gameTime);
                    continue;
                }
                MachineDispatchBackoff.clear(server, binding, step.recipeId(), order, stepIndex);
                var newWait = new CraftOrder.MachineWait(
                        binding.dimension(), binding.position(), binding.blockId(), step.output(),
                        feed.expected(), feed.baseline(), feed.operations(), stepIndex, feed.supply());
                order.beginMachineWait(newWait);
                AeMachineWakeup.inventoryChanged(server.getLevel(binding.dimension()), binding.position());
                OrderVisualsService.receipt(order,stepIndex,0,newWait,true);
                reservedMachines.add(MachineSlot.of(binding));
                undispatched -= feed.operations();
                if (step.family().equals("brewing")) break;
            }
            if (!order.terminal()) {
                if (!order.machineWaits(stepIndex).isEmpty()) {
                    order.waitFor(CraftOrder.Status.WAITING_MACHINE,
                            collectionBlocked ? collectionMessage : "order.recursivecraft.waiting_machine",
                            gameTime + MACHINE_POLL_INTERVAL);
                } else {
                    String retryMessage = dispatchFeedback.message(budget.hasTime(), budget.hasDispatchCapacity());
                    boolean machineBlocked = retryMessage.equals("order.recursivecraft.machine_input_full")
                            || retryMessage.equals("order.recursivecraft.machine_item_input_full")
                            || retryMessage.equals("order.recursivecraft.machine_fluid_input_full")
                            || retryMessage.equals("order.recursivecraft.waiting_parallel")
                            || retryMessage.equals("order.recursivecraft.waiting_server_budget")
                            || retryMessage.equals("order.recursivecraft.machine_processing")
                            || retryMessage.equals("order.recursivecraft.clear_machine_output")
                            || retryMessage.equals("order.recursivecraft.machine_offline");
                    order.waitFor(machineBlocked
                                    ? CraftOrder.Status.WAITING_MACHINE : CraftOrder.Status.WAITING_INPUTS,
                            retryMessage, gameTime + RETRY_INTERVAL);
                }
            }
            data.changed();
    }

    private static String canonicalOrderFamily(String family) {
        return family.equals("enderio:enchanter") ? "enderio:enchanting" : family;
    }

    /** Bound stations unlock GUI recipes. They are never processing lanes. */
    private static void processVirtualEnchanter(MinecraftServer server, CraftlineSavedData data,
            CraftOrder order, ServerPlayer player, AeNetworkLink.ResolvedNetwork network,
            Set<MachineSlot> reservedMachines, long gameTime, int stepIndex, OrderWorkBudget budget,
            RecipeHolder<?> holder, RecipeSpec<CraftResource> spec) {
        var step = order.activeStep();
        if (spec == null || !dev.recursivecraft.minecraft.GuiOnlyRecipes.supports(holder)) {
            order.fail("order.recursivecraft.recipe_unavailable", gameTime);
            return;
        }
        // Restore durable virtual outboxes, including orders saved by older versions.
        for (var receipt : new ArrayList<>(order.machineWaits(stepIndex))) {
            if (receipt.supply() != null && !receipt.supply().refund(player, network.grid())) {
                order.waitFor(CraftOrder.Status.WAITING_INPUTS, receipt.supply().message(), gameTime + 1);
                return;
            }
            var pos = GlobalPos.of(receipt.dimension(), receipt.position());
            var job = WorldInteractionBuffer.get(server).jobs.get(pos);
            if (job == null) {
                VirtualRecipeOrderFlow.missingReceipt(order, receipt, gameTime);
                reservedMachines.remove(MachineSlot.of(receipt));
                continue;
            }
            if (!player.getUUID().equals(job.owner) || !AeNetworkLink.same(order.networkAnchor(), job.network)
                    || !spec.id().equals(job.recipe) || !receipt.output().equals(job.output)) {
                order.waitFor(CraftOrder.Status.WAITING_INPUTS, "order.recursivecraft.clear_machine_output", gameTime + 1);
                return;
            }
            if (!job.triggered) {
                var refund = WorldInteractionExecutor.reclaim(player, network.grid(), pos);
                if (!refund.complete()) {
                    order.waitFor(CraftOrder.Status.WAITING_INPUTS, refund.message(), gameTime + 1);
                    return;
                }
                VirtualRecipeOrderFlow.missingReceipt(order, receipt, gameTime);
                reservedMachines.remove(MachineSlot.of(receipt));
                continue;
            }
            if (!collectVirtualEnchanter(order, player, network.grid(), receipt, gameTime)) return;
            reservedMachines.remove(MachineSlot.of(receipt));
        }
        if (order.terminal() || order.stepComplete(stepIndex)) return;
        long remaining = step.operations() - order.completedOperations(stepIndex);
        long requested = budget.allowance(Math.min(remaining, VirtualRecipeBatch.MAX_OPERATIONS));
        if (requested <= 0) return;
        var stations = BindingService.machinesFor(server, data, order.networkAnchor(), canonicalOrderFamily(step.family()));
        var station = stations.stream()
                .filter(binding -> binding.blockId().toString().equals(dev.recursivecraft.minecraft.GuiOnlyRecipes.machine(holder)))
                .filter(binding -> !reservedMachines.contains(MachineSlot.of(binding)))
                .findFirst().orElse(null);
        if (station == null) {
            order.waitFor(CraftOrder.Status.WAITING_INPUTS, "order.recursivecraft.machine_offline", gameTime + 1);
            return;
        }
        if (!budget.beginOperation()) return;
        var result = GuiOnlyRecipeExecutor.feed(player, network.grid(), station, holder, spec,
                step.preferredIngredients(), requested);
        if (!result.success()) {
            if (!result.retryable()) order.fail(result.message(), gameTime);
            else order.waitFor(CraftOrder.Status.WAITING_INPUTS, result.message(), gameTime + 1);
            return;
        }
        budget.used(result.operations());
        var receipt = new CraftOrder.MachineWait(station.dimension(), station.position(), station.blockId(),
                step.output(), result.expected(), 0, result.operations(), stepIndex);
        // This record is a durable output receipt, never permission to feed physical slots.
        order.beginMachineWait(receipt);
        if (!collectVirtualEnchanter(order, player, network.grid(), receipt, gameTime))
            reservedMachines.add(MachineSlot.of(station));
    }

    private static boolean collectVirtualEnchanter(CraftOrder order, ServerPlayer player, IGrid grid,
            CraftOrder.MachineWait receipt, long gameTime) {
        var result = WorldInteractionExecutor.collect(player, grid, receipt);
        if (!result.success()) {
            order.waitFor(CraftOrder.Status.WAITING_INPUTS, result.message(), gameTime + 1);
            return false;
        }
        recordMachineQuestOutput(player, order.networkAnchor(), receipt.output(), result.collected(), true);
        boolean wasTerminal = order.terminal();
        boolean settled = VirtualRecipeOrderFlow.settle(order, receipt, result.collected(), result.complete(), gameTime);
        sendCompletionToast(player, order, wasTerminal);
        if (result.collected() > 0) OrderVisualsService.receipt(order, receipt.stepIndex(), result.collected(), receipt, !settled);
        if (!settled) order.waitFor(CraftOrder.Status.WAITING_INPUTS, "order.recursivecraft.network_full", gameTime + 1);
        return settled;
    }

    private static void completeOperations(
            ServerPlayer player, CraftOrder order, long operations, long nextTick) {
        int index = order.activeStep() == null ? -1 : order.executionStepIndex();
        boolean wasTerminal = order.terminal();
        order.completeOperations(operations, nextTick);
        if (index >= 0 && Set.of("crafting", "smithing", "stonecutting", "recursivecraft:trade", "recursivecraft:pentacle_package", UpgradePlanning.FAMILY, ChiselAutomation.FAMILY).contains(order.steps().get(index).family())) {
            OrderVisualsService.receipt(order,index,safeMultiply(operations,order.steps().get(index).outputPerCraft()),null,false);
        }
        sendCompletionToast(player, order, wasTerminal);
    }

    private static void addQuestStack(Map<AEItemKey, Long> values, ItemStack stack) {
        AEItemKey key = AEItemKey.of(stack);
        if (key != null && !stack.isEmpty()) values.merge(key, (long) stack.getCount(), OrderService::safeAdd);
    }

    private static void recordQuestStacks(
            ServerPlayer player, GlobalPos anchor, Map<AEItemKey, Long> values, boolean crafted) {
        values.forEach((key, amount) -> {
            if (crafted) QuestProgressHooks.recursiveInsertion(player, anchor, key.toStack(), amount);
            else QuestProgressHooks.suppressInsertion(player, anchor, key.toStack(), amount);
        });
    }

    private static void recordMachineQuestOutput(
            ServerPlayer player, GlobalPos anchor, CraftResource output, long amount, boolean crafted) {
        if (amount <= 0 || output.kind() != CraftResource.Kind.ITEM) return;
        ItemStack stack = BuiltInRegistries.ITEM.get(output.id()).getDefaultInstance();
        if (stack.isEmpty()) return;
        if (crafted) QuestProgressHooks.recursiveInsertion(player, anchor, stack, amount);
        else QuestProgressHooks.suppressInsertion(player, anchor, stack, amount);
    }

    private static long safeAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static void sendCompletionToast(
            ServerPlayer player, CraftOrder order, boolean wasTerminal) {
        if (!wasTerminal && order.status() == CraftOrder.Status.COMPLETE) {
            // G4：任务一完成就把该任务占用的机器加速撤掉；如果这是他最后一个在跑的任务，
            // 玩家级倍率也一并归零——否则加速条会停在原档位，而且机器收尾期间仍会按原倍率扣费。
            OrderAccelerationService.onOrderClosed(player.server, order);
            MachineInferenceService.markCrafted(order.networkAnchor(), order.target());
            PacketDistributor.sendToPlayer(player,
                    new CraftlinePayloads.OrderCompleted(order.target().wire(), order.requested()),
                    new net.minecraft.network.protocol.common.custom.CustomPacketPayload[0]);
        }
    }

    private static void drainCancelledOrder(
            MinecraftServer server,
            CraftlineSavedData data,
            CraftOrder order,
            Set<MachineSlot> reservedMachines,
            long gameTime) {
        ServerPlayer player = server.getPlayerList().getPlayer(order.owner());
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(
                server, order.networkAnchor()).orElse(null);
        if (player == null || network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            order.scheduleCleanup(gameTime + RETRY_INTERVAL);
            data.changed();
            return;
        }
        if (order.machineWaits().isEmpty()) {
            if (order.isolated()) OrderMaterialReservation.settle(player, network.grid(), order);
            finishCancelledCleanup(server, data, order);
            return;
        }
        try (var isolated = OrderSandbox.enter(order, network.grid())) {
        for (CraftOrder.MachineWait wait : order.machineWaits()) {
            if (wait.supply() != null) {
                if (!wait.supply().refund(player, network.grid())) continue;
                var binding = BindingService.bindingForWait(server, data, order.networkAnchor(), wait);
                if (!wait.supply().matches(binding)) {
                    order.removeMachineWait(wait); reservedMachines.remove(MachineSlot.of(wait)); continue;
                }
            }
            if (waitDestroyed(server, wait)) {
                order.removeMachineWait(wait);
                reservedMachines.remove(MachineSlot.of(wait));
                continue;
            }
            MachineExecutor.ReclaimResult result = MachineExecutor.reclaimAll(
                    player, network.grid(), wait);
            if (result.complete()) {
                order.removeMachineWait(wait);
                reservedMachines.remove(MachineSlot.of(wait));
            }
        }
        }
        if (!order.machineWaits().isEmpty()) {
            order.scheduleCleanup(gameTime + MACHINE_POLL_INTERVAL);
        } else {
            if (order.isolated()) OrderMaterialReservation.settle(player, network.grid(), order);
            finishCancelledCleanup(server, data, order);
        }
        data.changed();
    }

    private static void requeueSuppliedWait(CraftOrder order, CraftOrder.MachineWait wait, long nextTick) {
        long per = order.steps().get(wait.stepIndex()).outputPerCraft();
        long completed = wait.supply() == null || per <= 0 ? 0
                : Math.max(0, wait.operations() - ceilDiv(wait.expectedAmount(), per));
        order.requeueMachineWait(wait, nextTick);
        if (completed > 0) {
            int old = order.executionStepIndex();
            order.selectExecutionStep(wait.stepIndex());
            order.completeOperations(completed, nextTick);
            order.selectExecutionStep(old);
        }
    }

    private static void finishCancelledCleanup(
            MinecraftServer server, CraftlineSavedData data, CraftOrder order) {
        PlanningSessionService.discard(order.owner(), order.networkAnchor());
        data.clearLastPlan(order.owner());
        AeNetworkLink.resolve(server, order.networkAnchor())
                .ifPresent(network -> AeInventorySnapshotCache.invalidate(network.grid()));
    }

    private static boolean waitDestroyed(MinecraftServer server, CraftOrder.MachineWait wait) {
        if (WorldInteractionBuffer.get(server).jobs.containsKey(GlobalPos.of(wait.dimension(), wait.position()))) return false;
        var level = server.getLevel(wait.dimension());
        if (level == null) return true;
        if (!level.isLoaded(wait.position())) return false;
        ResourceLocation current = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(wait.position()).getBlock());
        return !wait.blockId().equals(current)
                || !VanillaStationSupport.supports(level, wait.position());
    }

    private static long ceilDiv(long value, long divisor) {
        return value / divisor + (value % divisor == 0 ? 0 : 1);
    }

    static Set<MachineSlot> reservedMachines(CraftlineSavedData data) {
        Set<MachineSlot> result = new HashSet<>();
        // Frozen orders still own their physical machine until recovery resolves the receipt.
        data.ordersToTick().forEach(order -> order.machineWaits().forEach(wait -> result.add(MachineSlot.of(wait))));
        return result;
    }

    record MachineSlot(ResourceKey<Level> dimension, BlockPos position) {
        MachineSlot {
            position = position.immutable();
        }

        static MachineSlot of(MachineBinding binding) {
            return new MachineSlot(binding.dimension(), binding.position());
        }

        static MachineSlot of(CraftOrder.MachineWait wait) {
            return new MachineSlot(wait.dimension(), wait.position());
        }
    }


}

