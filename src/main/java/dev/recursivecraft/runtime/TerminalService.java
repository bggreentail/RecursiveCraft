package dev.recursivecraft.runtime;

import appeng.menu.MenuOpener;
import appeng.menu.locator.ItemMenuHostLocator;
import appeng.menu.locator.MenuLocators;
import appeng.menu.me.common.MEStorageMenu;
import appeng.integration.modules.curios.CuriosIntegration;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.MinecraftRecipeIndex;
import dev.recursivecraft.network.CraftlinePayloads;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

public final class TerminalService {
    private static final java.util.concurrent.atomic.AtomicLong PREVIEW_BATCH_IDS =
            new java.util.concurrent.atomic.AtomicLong();
    private static final long SAVED_PLAN_REFRESH_TICKS = 100;
    private static final Map<UUID, SavedPlanEvaluation> SAVED_PLAN_CACHE = new ConcurrentHashMap<>();
    // The recursive screen has no container menu. Preserve its actual originating terminal across refreshes.
    private static final Map<ServerPlayer, ItemStack> OPENED_TERMINALS = new java.util.WeakHashMap<>();
    private static final int MAX_CHECKLIST_DEFINITIONS = 512;
    private static final Map<ChecklistDefinitionKey, ChecklistDefinition> CHECKLIST_DEFINITIONS =
            new ConcurrentHashMap<>();

    private TerminalService() {
    }

    public static void open(ServerPlayer player, ItemStack linker, String notice) {
        open(player, linker, notice, "tree");
    }

    public static void open(ServerPlayer player, ItemStack linker, String notice, String page) {
        open(player, linker, notice, page, true);
    }

    private static void open(ServerPlayer player, ItemStack linker, String notice, String page, boolean restorePlan) {
        GlobalPos anchor = linker.is(ModContent.NETWORK_LINKER.get())
                ? AeNetworkLink.read(linker).orElse(null) : null;
        if (anchor == null) {
            send(player, new CraftlinePayloads.TerminalState(
                    "", false, List.of(), List.of(),
                    notice.isEmpty() ? "error.recursivecraft.network_not_linked" : notice,
                    page, List.of(), List.of()));
            return;
        }
        openAtAnchor(player, anchor, notice, page, restorePlan);
    }

    private static void openAtAnchor(
            ServerPlayer player, GlobalPos anchor, String notice, String page, boolean restorePlan) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        data.pruneTerminalOrders(player.getUUID(), anchor, 10);
        boolean online = AeNetworkLink.resolve(player.server, anchor)
                .filter(network -> AeNetworkLink.canAccess(player, network.grid())).isPresent();
        List<CraftlinePayloads.BindingView> bindings = BindingService.activeBindings(
                        player.server, data, anchor).stream()
                .map(binding -> new CraftlinePayloads.BindingView(
                        binding.dimension().location().toString(), binding.position().asLong(),
                        binding.blockId().toString(),
                        binding.recipeFamilies().stream().sorted().reduce((a, b) -> a + ", " + b).orElse("")))
                .toList();
        List<CraftlinePayloads.OrderView> orders = data.ordersFor(player.getUUID(), anchor).stream()
                .map(order -> {
                    OrderStep active = order.activeStep();
                    return new CraftlinePayloads.OrderView(
                            order.id(), order.target().wire(), order.requested(), order.status().name(),
                            order.message(), order.currentStep(), order.steps().size(), order.completedOperations(),
                            active == null ? 0 : active.operations(),
                            !order.terminal(), order.acceleration());
                }).toList();
        List<CraftlinePayloads.SavedPlanView> savedPlans = online
                ? savedPlanViews(player, data, anchor) : List.of();
        String anchorText = anchor.dimension().location() + " @ "
                + anchor.pos().getX() + ", " + anchor.pos().getY() + ", " + anchor.pos().getZ();
        send(player, new CraftlinePayloads.TerminalState(
                anchorText, online, bindings, orders, notice, page,
                List.of(), savedPlans));
        if (restorePlan && online && page.equals("tree")) {
            PlanningSessionService.Session restored = PlanningSessionService.restoreAsync(player, anchor);
            if (restored != null) {
                if (restored.latest() != null) sendPreview(player, restored.latest());
                else ClientPlanningService.request(player, restored);
            }
        }
    }

    /** Opens the recursive planner for a material requested from a blueprint row. */
    public static void previewAtAnchor(
            ServerPlayer player, GlobalPos anchor, String rawTarget, long count) {
        CraftResource target = CraftResource.parse(rawTarget);
        player.closeContainer();
        openAtAnchor(player, anchor, "", "tree", false);
        if (target == null) {
            send(player, emptyPreview(rawTarget, count, "error.recursivecraft.unknown_resource"));
            return;
        }
        ClientPlanningService.request(player,
                PlanningSessionService.beginAsync(player, anchor, target, count, null));
    }

    public static void openModTerminal(ServerPlayer player, String page) {
        ItemStack sourceLinker=terminalLinker(player);
        OPENED_TERMINALS.put(player,sourceLinker);
        player.closeContainer();
        String targetPage = page.equals("orders") ? "orders" : "tree";
        open(player, sourceLinker, "", targetPage);
    }

    public static void openAeTerminal(ServerPlayer player) {
        OPENED_TERMINALS.remove(player);
        ItemMenuHostLocator locator = terminalLocator(player);
        if (locator == null || !ModContent.NETWORK_LINKER.get().openFromInventory(player, locator)) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable("error.recursivecraft.network_not_linked"),
                    false);
        }
    }

    public static void openAeCraftAmount(ServerPlayer player,AeNetworkLink.ResolvedNetwork network,String resource,int amount) {
        var parsed=CraftResource.parse(resource);if(parsed==null)return;
        var key=dev.recursivecraft.integration.ae2.AeStorageAccess.key(parsed,player.registryAccess());
        var locator=terminalLocator(player);
        if(key==null || locator==null || amount<1)return;
        appeng.menu.me.crafting.CraftAmountMenu.open(player,locator,key,amount);
    }

    public static void refresh(ServerPlayer player) {
        open(player, terminalLinker(player), "", "");
    }

    public static void preview(ServerPlayer player, String rawTarget, long count) {
        CraftResource target = CraftResource.parse(rawTarget);
        GlobalPos anchor = ReplenishmentCrafting.planningAnchor(player,target).orElseGet(()->linkedAnchor(player).orElse(null));
        if (anchor == null || target == null) {
            send(player, emptyPreview(rawTarget, count,
                    anchor == null ? "error.recursivecraft.network_not_linked" : "error.recursivecraft.unknown_resource"));
            return;
        }
        send(player, pendingPreview(player, target.wire(), count));
        ClientPlanningService.request(player,
                PlanningSessionService.beginAsync(player, anchor, target, count, null));
    }

    public static void sendPlanChecklist(
            ServerPlayer player, String key, String rawTarget, long count,
            List<CraftlinePayloads.MaterialView> suppliedGoals) {
        GlobalPos anchor = linkedAnchor(player).orElse(null);
        CraftResource target = CraftResource.parse(rawTarget);
        if (anchor == null || target == null || count < 1 || count > 1_000_000L) {
            String error = anchor == null
                    ? "error.recursivecraft.network_not_linked"
                    : target == null ? "error.recursivecraft.unknown_resource"
                    : "error.recursivecraft.invalid_amount";
            send(player, new CraftlinePayloads.PlanChecklist(
                    key, rawTarget, count, false, error, List.of()));
            return;
        }
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            send(player, new CraftlinePayloads.PlanChecklist(
                    key, rawTarget, count, false,
                    network == null ? "error.recursivecraft.network_offline"
                            : "error.recursivecraft.network_access_denied",
                    List.of()));
            return;
        }

        ChecklistDefinitionKey definitionKey = new ChecklistDefinitionKey(
                player.getUUID(), anchor, key, target, count);
        ChecklistDefinition definition;
        if (suppliedGoals != null && !suppliedGoals.isEmpty()) {
            definition = definition(suppliedGoals, player);
            cacheDefinition(definitionKey, definition);
        } else {
            definition = CHECKLIST_DEFINITIONS.get(definitionKey);
            if (definition == null) {
                // Compatibility path for bookmarks created before fixed goals were persisted.
                // This expensive conversion runs at most once per legacy bookmark/session.
                definition = legacyDefinition(player, anchor, target, count, network);
                cacheDefinition(definitionKey, definition);
            }
        }

        List<CraftlinePayloads.MaterialView> missing = new java.util.ArrayList<>();
        for (CraftlinePayloads.MaterialView goal : definition.goals()) {
            CraftResource resource = CraftResource.parse(goal.item());
            if (resource == null) continue;
            long stored = AeStorageAccess.storedAmount(
                    network.grid(), resource, player.registryAccess());
            if (stored < goal.amount()) {
                missing.add(new CraftlinePayloads.MaterialView(
                        goal.item(), goal.amount() - stored));
            }
        }
        missing.sort(Comparator.comparing(CraftlinePayloads.MaterialView::item));
        boolean ready = definition.error().isBlank() && missing.isEmpty();
        send(player, new CraftlinePayloads.PlanChecklist(
                key, rawTarget, count, ready, definition.error(), List.copyOf(missing)));
    }

    private static ChecklistDefinition definition(
            List<CraftlinePayloads.MaterialView> supplied, ServerPlayer player) {
        Map<String, Long> goals = new LinkedHashMap<>();
        for (CraftlinePayloads.MaterialView view : supplied) {
            CraftResource resource = CraftResource.parse(view.item());
            if (resource == null || view.amount() <= 0
                    || AeStorageAccess.key(resource, player.registryAccess()) == null) continue;
            goals.merge(resource.wire(), view.amount(), Math::max);
        }
        if (goals.isEmpty()) {
            return new ChecklistDefinition(List.of(), "error.recursivecraft.unknown_resource");
        }
        return new ChecklistDefinition(goals.entrySet().stream()
                .map(entry -> new CraftlinePayloads.MaterialView(entry.getKey(), entry.getValue()))
                .toList(), "");
    }

    private static ChecklistDefinition legacyDefinition(
            ServerPlayer player, GlobalPos anchor, CraftResource target, long count,
            AeNetworkLink.ResolvedNetwork network) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        RecipeTreePlanning.Result result = RecipeTreePlanning.plan(
                player, anchor, target, count,
                data.recipeDefaults(player.getUUID()), Map.of(),
                data.recipeAmountOverrides(player.getUUID()),
                data.prunedResources(player.getUUID()));
        List<CraftlinePayloads.MaterialView> goals = result.missing().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    long stored = AeStorageAccess.storedAmount(
                            network.grid(), entry.getKey(), player.registryAccess());
                    return new CraftlinePayloads.MaterialView(
                            entry.getKey().wire(), saturatedAdd(stored, entry.getValue()));
                })
                .toList();
        String error = goals.isEmpty() && !result.craftable() ? result.error() : "";
        return new ChecklistDefinition(goals, error);
    }

    private static void cacheDefinition(
            ChecklistDefinitionKey key, ChecklistDefinition definition) {
        if (CHECKLIST_DEFINITIONS.size() >= MAX_CHECKLIST_DEFINITIONS
                && !CHECKLIST_DEFINITIONS.containsKey(key)) {
            CHECKLIST_DEFINITIONS.keySet().stream().findFirst()
                    .ifPresent(CHECKLIST_DEFINITIONS::remove);
        }
        CHECKLIST_DEFINITIONS.put(key, definition);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private record ChecklistDefinitionKey(
            UUID player, GlobalPos anchor, String key, CraftResource target, long count) { }

    private record ChecklistDefinition(
            List<CraftlinePayloads.MaterialView> goals, String error) {
        private ChecklistDefinition {
            goals = List.copyOf(goals);
            error = error == null ? "" : error;
        }
    }

    private static final Map<ServerPlayer, Long> PLAN_CLICK_IDS = new java.util.WeakHashMap<>();

    static long clientRequestId(ServerPlayer player) { return PLAN_CLICK_IDS.getOrDefault(player, 0L); }

    public static void previewFromJei(
            ServerPlayer player, String rawTarget, String rawRecipe, String rawFallbackRecipe, long count, long clientRequestId) {
        ClientPlanningService.supersede(player);
        PlanningSessionService.clearForNewClick(player);
        PLAN_CLICK_IDS.put(player, clientRequestId);
        ItemStack linker = terminalLinker(player);
        GlobalPos anchor = AeNetworkLink.read(linker).orElse(null);
        CraftResource displayedTarget = CraftResource.parse(rawTarget);
        ResourceLocation recipe = rawRecipe.isBlank()?null:ResourceLocation.tryParse(rawRecipe);
        ResourceLocation fallbackRecipe = rawFallbackRecipe.isBlank()?null:ResourceLocation.tryParse(rawFallbackRecipe);
        CraftResource target = displayedTarget == null || recipe == null ? displayedTarget
                : player.server.getRecipeManager().byKey(dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(recipe))
                .map(holder -> ComponentRecipeSelection.recipeButtonGoal(displayedTarget,
                        dev.recursivecraft.minecraft.UnifiedRecipeIndex.specsFor(holder, player.registryAccess())))
                .orElse(displayedTarget);
        // The client already closed the JEI origin before drawing the local tree.
        // A vanilla close packet here would close that new Screen and erase its first tree.
        if (player.containerMenu != player.inventoryMenu) player.doCloseContainer();
        open(player, linker, "", "tree", false);
        if (anchor == null || target == null || (recipe == null && fallbackRecipe == null && target.kind()!=CraftResource.Kind.LIGHTNING)) {
            send(player, emptyPreview(rawTarget, count,
                    anchor == null ? "error.recursivecraft.network_not_linked" : "error.recursivecraft.recipe_unavailable"));
            return;
        }
        send(player, pendingPreview(player, target.wire(), count));
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        var nativeSpec = recipe == null ? null : player.server.getRecipeManager().byKey(dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(recipe))
                .map(holder -> dev.recursivecraft.minecraft.UnifiedRecipeIndex.specFor(
                        holder, player.registryAccess(), target, recipe)).orElse(null);
        boolean nativeAvailable = nativeSpec != null;
        boolean externalAvailable = recipe != null && BindingService.externalRecipeFor(
                player.server, data, anchor, recipe, target) != null;
        boolean fallbackAvailable = fallbackRecipe != null && (player.server.getRecipeManager()
                .byKey(dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(fallbackRecipe))
                .map(holder -> dev.recursivecraft.minecraft.UnifiedRecipeIndex.specFor(holder,player.registryAccess(),target,fallbackRecipe)!=null).orElse(false)
                || BindingService.externalRecipeFor(player.server,data,anchor,fallbackRecipe,target)!=null);
        ResourceLocation selected = nativeAvailable ? ResourceLocation.parse(nativeSpec.id())
                : externalAvailable ? recipe : fallbackAvailable ? fallbackRecipe : null;
        selected = jeiRecipePreference(selected, target, data.recipeDefaults(player.getUUID()),
                BindingService.externalRecipesFor(player.server, data, anchor));
        ClientPlanningService.request(player,
                PlanningSessionService.beginAsync(player, anchor, target, count, selected));
    }

    static ResourceLocation jeiRecipePreference(ResourceLocation selected, CraftResource target,
            Map<CraftResource, ResourceLocation> saved, List<ExternalRecipeSnapshot> available) {
        // Opening a JEI recipe is an entry point, not an explicit choice in the planning tree.
        // Let an installed moss pattern take its normal priority; retain explicit saved choices.
        if (available.stream().anyMatch(recipe -> recipe.id().toString().startsWith(
                dev.recursivecraft.content.ManualPatternItem.PREFIX) && recipe.output().equals(target)))
            return saved.get(target);
        return selected;
    }

    public static void previewJeiSelection(
            ServerPlayer player, List<CraftlinePayloads.ResourceAmount> selected) {
        previewJeiSelection(player,selected,0);
    }

    public static void previewJeiSelection(
            ServerPlayer player, List<CraftlinePayloads.ResourceAmount> selected,long clientRequestId) {
        ClientPlanningService.supersede(player);
        PlanningSessionService.clearForNewClick(player);
        PLAN_CLICK_IDS.put(player,clientRequestId);
        ItemStack linker = terminalLinker(player);
        GlobalPos anchor = AeNetworkLink.read(linker).orElse(null);
        String target=JeiSelectionPlanning.target().wire();
        // The client has already opened its new tree; do not send a close packet back to it.
        if(player.containerMenu!=player.inventoryMenu)player.doCloseContainer();
        open(player, linker, "", "tree", false);
        if (anchor == null) {
            send(player,emptyPreview(target,1,"error.recursivecraft.network_not_linked"));
            return;
        }
        List<JeiSelectionPlanning.Goal> goals = selected.stream().map(value ->
                new JeiSelectionPlanning.Goal(CraftResource.parse(value.resource()), value.amount())).toList();
        if (!JeiSelectionPlanning.set(player, goals)) {
            send(player,emptyPreview(target,1,"error.recursivecraft.invalid_amount"));
            return;
        }
        send(player, pendingPreview(player, JeiSelectionPlanning.target().wire(), 1));
        ClientPlanningService.request(player, PlanningSessionService.beginAsync(
                player, anchor, JeiSelectionPlanning.target(), 1, null));
    }

    /** Machine-originated unified planning uses its own authorized network and fresh goals. */
    public static boolean previewSelectionAtAnchor(ServerPlayer player, GlobalPos anchor,
            List<JeiSelectionPlanning.Goal> goals) {
        if (anchor == null || AeNetworkLink.resolve(player.server, anchor)
                .filter(network -> AeNetworkLink.canAccess(player, network.grid())).isEmpty()
                || !JeiSelectionPlanning.set(player, goals)) return false;
        ClientPlanningService.supersede(player);
        PlanningSessionService.clearForNewClick(player);
        PLAN_CLICK_IDS.put(player, 0L);
        player.closeContainer();
        openAtAnchor(player, anchor, "", "tree", false);
        send(player, pendingPreview(player, JeiSelectionPlanning.target().wire(), 1));
        ClientPlanningService.request(player, PlanningSessionService.beginAsync(
                player, anchor, JeiSelectionPlanning.target(), 1, null));
        return true;
    }

    public static void updateTreeSelection(ServerPlayer player, String kind, String key, String rawValue) {
        if (kind.equals("node_stock_replan")) {
            ClientPlanningService.replanNode(player,key,rawValue);
            return;
        }
        if (!kind.equals("recipe") && !kind.equals("ingredient")
                && !kind.equals("prune") && !kind.equals("expand") && !kind.equals("mode")
                && !kind.equals("ignore_components") && !kind.equals("reserve_seeds")
                && !kind.equals("save_defaults")) return;
        PlanningSessionService.Session session = PlanningSessionService.updateAsync(
                player, kind, key, rawValue);
        if (session != null && !kind.equals("expand")) ClientPlanningService.request(player, session);
    }

    public static void requestAlternativeStock(ServerPlayer player,int node,String token) {
        ClientPlanningService.alternativeStock(player,node,token);
    }

    public static void updateRecipeAmount(
            ServerPlayer player, String recipe, String resource, boolean output, long amount) {
        PlanningSessionService.Session session = PlanningSessionService.updateAmountAsync(
                player, recipe, CraftResource.parse(resource), output, amount);
        if (session != null) ClientPlanningService.request(player, session);
    }

    public static void acknowledgePlanningGraphs(ServerPlayer player,UUID graphId,UUID stockId) {
        ClientPlanningService.acknowledgeGraphs(player,graphId,stockId);
    }

    public static void resendPlanningGraphs(ServerPlayer player,UUID requestId) {
        ClientPlanningService.resendGraphs(player,requestId);
    }

    public static void acceptPlanningProposal(
            ServerPlayer player, CraftlinePayloads.PlanningProposal proposal) {
        ClientPlanningService.accept(player, proposal);
    }

    public static void submit(ServerPlayer player, String rawTarget, long count) {
        CraftResource target = CraftResource.parse(rawTarget);
        // 会话里保存的是「批次规整后」的数量（酿造 3 瓶一组），这里也按同一规则比对，
        // 否则会出现「界面显示 3 瓶、按 1 瓶提交」被判成无规划树。
        long expected = target == null ? count : BrewingBatchPolicy.optimizeRequestedCount(target, count);
        PlanningSessionService.Session session = PlanningSessionService.currentSession(player);
        // 界面已经画出配方树、点提交却说「无规划树」——根因是会话在「规划」与「提交」之间被丢弃或重建：
        // 取消订单会 discard 会话、改配方/用量会把 latest 置空、数量被批次规整后与原始输入不等。
        // 旧逻辑只做「严格相等」判定就直接报错，等于把已经看到树的玩家挡在门外。
        // 既然树已在眼前，就按当前目标/数量把会话补回来（必要时同步规划一次）再提交。
        if (target != null && (session == null
                || !session.target().equals(target) || session.count() != expected)) {
            GlobalPos anchor = session == null ? linkedAnchor(player).orElse(null) : session.anchor();
            if (anchor != null) {
                PlanningSessionService.begin(player, anchor, target, count, null);
                session = PlanningSessionService.currentSession(player);
            }
        } else if (target != null && session != null && session.latest() == null) {
            PlanningSessionService.refresh(player);
        }
        String notice;
        CraftOrder submitted = null;
        if (session == null || target == null || (!session.target().equals(target)
                && !(session.ignoreItemComponents() && session.latest() != null && session.latest().target().equals(target)))
                || session.count() != expected) {
            notice = "error.recursivecraft.no_plan";
        } else {
            RecipeTreePlanning.Result plan = PlanningSessionService.current(player);
            RecipeTreePlanning.Prepared fresh = RecipeTreePlanning.prepare(
                    player, session.anchor(), session.target(), session.count(), session.amountOverrides(),
                    ClientPlanningService.slicePriorities(session), session.recipeOverrides(), session.manualMode(),
                    session.ignoreItemComponents());
            if (!fresh.error().isEmpty()) {
                notice = fresh.error();
            } else if (fresh.catalogEpoch() != session.catalogEpoch()) {
                notice = "error.recursivecraft.plan_stale";
                ClientPlanningService.request(player, session);
            } else {
                // A complete selected route can become payable after the
                // preview. Order creation checks and extracts its actual input
                // requirements from current ME stock; no stale stock revision
                // or expensive server-thread tree search is required here.
                boolean retryWithCurrentStock = plan.complete() && !plan.steps().isEmpty()
                        && plan.error().equals("error.recursivecraft.missing_materials");
                if (!plan.craftable() && !retryWithCurrentStock) {
                    notice = plan.error().isEmpty() ? "error.recursivecraft.order_failed" : plan.error();
                } else {
                    try {
                        // AE networks are live inventories. Unrelated imports, exports and
                        // machine returns must not invalidate an already server-validated
                        // fixed recipe chain between preview and click. Every executor
                        // still performs transactional extraction against current stock;
                        // a real shortage therefore waits for inputs instead of rejecting
                        // the order as a stale UI snapshot.
                        submitted = OrderService.submitPlanned(
                                player, session.anchor(), plan.target(), plan.count(), plan.steps(),
                                session.ignoreItemComponents(),plan.seedReserves());
                        notice = "message.recursivecraft.order_submitted";
                    } catch (IllegalStateException exception) {
                        notice = exception.getMessage() == null
                                ? "error.recursivecraft.order_failed" : exception.getMessage();
                    }
                }
            }
        }
        open(player, terminalLinker(player), notice, "");
    }

    public static void submitBranch(ServerPlayer player, String rawResource, int occurrence) {
        CraftResource resource = CraftResource.parse(rawResource);
        PlanningSessionService.Session session = PlanningSessionService.currentSession(player);
        String notice = "error.recursivecraft.no_plan";
        if (resource != null && occurrence >= 0 && session != null && session.latest() != null) {
            RecipeTreePlanning.Result plan = session.latest();
            int seen = 0;
            RecipeTreePlanning.Node branch = null;
            for (var node : plan.nodes()) if (node.depth() == 1 && node.item().equals(resource)) {
                if (seen++ == occurrence) { branch = node; break; }
            }
            if (branch != null) {
                var descendants = new java.util.HashSet<Integer>();
                descendants.add(branch.id());
                boolean ready = true;
                for (var node : plan.nodes()) if (descendants.contains(node.parent())) descendants.add(node.id());
                for (var node : plan.nodes()) if (descendants.contains(node.id())
                        && (node.deferred() || node.missing() > 0)) ready = false;
                var steps = ready ? BranchOrderSelection.select(plan, resource, occurrence) : List.<OrderStep>of();
                if (ready && !steps.isEmpty()) {
                    RecipeTreePlanning.Prepared fresh = RecipeTreePlanning.prepare(player, session.anchor(),
                            session.target(), session.count(), session.amountOverrides(),
                            ClientPlanningService.slicePriorities(session), session.recipeOverrides(),
                            session.manualMode(), session.ignoreItemComponents());
                    if (!fresh.error().isEmpty()) notice = fresh.error();
                    else if (fresh.catalogEpoch() != session.catalogEpoch()) {
                        notice = "error.recursivecraft.plan_stale";
                        ClientPlanningService.request(player, session);
                    } else try {
                        OrderService.submitPlanned(player, session.anchor(), resource,
                                Math.max(1, branch.required() - branch.stockUsed()), steps,
                                session.ignoreItemComponents(),OrderMaterialRequirements.branchSeeds(plan.seedReserves(),steps));
                        notice = "message.recursivecraft.order_submitted";
                    } catch (IllegalStateException exception) {
                        notice = exception.getMessage() == null
                                ? "error.recursivecraft.order_failed" : exception.getMessage();
                    }
                } else notice = "error.recursivecraft.plan_incomplete";
            }
        }
        open(player, terminalLinker(player), notice, "tree");
    }

    public static void deleteSavedPlan(ServerPlayer player, java.util.UUID planId) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        String notice = data.removeSavedPlan(player.getUUID(), planId)
                ? "message.recursivecraft.plan_deleted" : "error.recursivecraft.no_plan";
        open(player, terminalLinker(player), notice, "tree");
    }

    public static void sendOrderDetail(ServerPlayer player, java.util.UUID orderId) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null || (!order.owner().equals(player.getUUID()) && !player.hasPermissions(2))) return;
        List<CraftlinePayloads.OrderStepDetail> steps = new java.util.ArrayList<>();
        for (int index = 0; index < order.steps().size() && index < 4096; index++) {
            OrderStep step = order.steps().get(index);
            MachineBinding binding = stepMachine(player, data, order, index, step);
            String dimension = binding == null ? "" : binding.dimension().location().toString();
            long position = binding == null ? 0L : binding.position().asLong();
            String block = binding == null ? "" : binding.blockId().toString();
            boolean monitorable = binding != null && player.level().dimension().equals(binding.dimension())
                    && menuProvider(player.server.getLevel(binding.dimension()), binding) != null;
            long completed = order.completedOperations(index);
            long inFlight = order.inFlightOperations(index);
            int machineCount = order.machineWaits(index).size();
            String status;
            if (order.status() == CraftOrder.Status.CANCELLED) {
                status = order.stepComplete(index) ? "COMPLETE" : "CANCELLED";
            } else if (order.status() == CraftOrder.Status.ERROR) {
                status = order.stepComplete(index) ? "COMPLETE" : "ERROR";
            } else {
                status = order.stepComplete(index) ? "COMPLETE"
                        : order.status() == CraftOrder.Status.PAUSED ? "PAUSED"
                        : inFlight > 0 ? "WAITING_MACHINE"
                        : !order.stepReady(index) ? "PENDING" : order.status().name();
            }
            steps.add(new CraftlinePayloads.OrderStepDetail(
                    index, step.recipeId().toString(), step.family(), step.output().wire(),
                    step.outputPerCraft() > 0 && step.operations() > Long.MAX_VALUE / step.outputPerCraft()
                            ? Long.MAX_VALUE : step.operations() * step.outputPerCraft(),
                    step.operations(), completed, inFlight, machineCount,
                    status, dimension, position, block, monitorable, order.returnedAmount(index),
                    supplySummary(order, index, player)));
        }
        send(player, new CraftlinePayloads.OrderDetail(
                order.id(), order.target().wire(), order.requested(), order.status().name(),
                order.message(), order.currentStep(), steps,
                Math.max(0, (order.finishedAt() > 0 ? order.finishedAt()
                        : player.server.overworld().getGameTime()) - order.createdAt()),
                order.inputWaitTicks(), order.machineWaitTicks(), order.networkWaitTicks(),
                order.runningTicks(), order.powerSamples(), order.averagePower(), order.peakPower()));
    }

    private static String supplySummary(CraftOrder order, int step, ServerPlayer player) {
        var text = new StringBuilder();
        int shown = 0;
        for (var wait : order.machineWaits(step)) {
            if (wait.supply() == null) continue;
            if (shown++ >= 4) { text.append("\n更多机器批次仍在处理…"); break; }
            if (!text.isEmpty()) text.append("\n");
            text.append(wait.position().toShortString()).append(" · ").append(wait.supply().describe(player.registryAccess()));
        }
        return text.length() > 8192 ? text.substring(0, 8192) : text.toString();
    }

    public static void openOrderMachine(ServerPlayer player, java.util.UUID orderId, int stepIndex) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        CraftOrder order = data.order(orderId);
        if (order == null || stepIndex < 0 || stepIndex >= order.steps().size()
                || (!order.owner().equals(player.getUUID()) && !player.hasPermissions(2))) {
            player.displayClientMessage(Component.translatable("error.recursivecraft.remote_machine_denied"), false);
            return;
        }
        GlobalPos heldAnchor = linkedAnchor(player).orElse(null);
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, order.networkAnchor()).orElse(null);
        if (heldAnchor == null || !AeNetworkLink.same(heldAnchor, order.networkAnchor())
                || network == null || !AeNetworkLink.canAccess(player, network.grid())) {
            player.displayClientMessage(Component.translatable("error.recursivecraft.network_permission"), false);
            return;
        }
        OrderStep step = order.steps().get(stepIndex);
        MachineBinding binding = stepMachine(player, data, order, stepIndex, step);
        if (binding == null || !player.level().dimension().equals(binding.dimension())) {
            player.displayClientMessage(Component.translatable("error.recursivecraft.remote_machine_dimension"), false);
            return;
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        MenuProvider provider = menuProvider(level, binding);
        if (provider == null) {
            player.displayClientMessage(Component.translatable("error.recursivecraft.remote_machine_offline"), false);
            return;
        }
        player.openMenu(provider, binding.position());
    }

    /**
     * 解析某个订单步骤实际落在哪台机器上。
     *
     * <p>给「加速正在工作的机器」这类按步骤定位机器的功能复用；工作站类步骤（合成/锻造/法阵/交易）
     * 不占机器，返回 {@code null}。
     */
    public static MachineBinding bindingForStep(
            ServerPlayer player, CraftlineSavedData data, CraftOrder order, int index) {
        if (index < 0 || index >= order.steps().size()) return null;
        return stepMachine(player, data, order, index, order.steps().get(index));
    }

    private static MachineBinding stepMachine(
            ServerPlayer player, CraftlineSavedData data, CraftOrder order, int index, OrderStep step) {
        if (step.family().equals("crafting") || step.family().equals("smithing") || step.family().equals("stonecutting")
                || step.family().equals("recursivecraft:pentacle_package")) return null;
        if (step.family().equals("recursivecraft:trade")) {
            return dev.recursivecraft.content.VillagerTradeStationBlockEntity.planningBinding(
                    player, order.networkAnchor());
        }
        CraftOrder.MachineWait wait = order.machineWaits(index).stream().findFirst().orElse(null);
        if (wait != null) {
            MachineBinding binding = BindingService.bindingForWait(player.server, data, order.networkAnchor(), wait);
            if (binding != null && AeNetworkLink.sameNetwork(player.server, binding.networkAnchor(), order.networkAnchor())
                    && binding.recipeFamilies().contains(step.family())) return binding;
        }
        return BindingService.machineFor(
                player.server, data, order.networkAnchor(), step.family()).orElse(null);
    }

    private static MenuProvider menuProvider(ServerLevel level, MachineBinding binding) {
        if (level == null || !level.isLoaded(binding.position())) return null;
        ResourceLocation current = BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock());
        if (!binding.blockId().equals(current)) return null;
        return level.getBlockEntity(binding.position()) instanceof MenuProvider provider ? provider : null;
    }

    public static void moveItem(
            ServerPlayer player, boolean toNetwork, int playerSlot, ItemStack stack, int amount) {
        if (toNetwork) TerminalInventoryService.deposit(player, playerSlot, amount);
        else TerminalInventoryService.extract(player, stack, amount);
        refresh(player);
    }

    public static Optional<GlobalPos> linkedAnchor(ServerPlayer player) {
        return AeNetworkLink.read(terminalLinker(player));
    }

    public static ItemStack terminalLinker(ServerPlayer player) {
        if (player.containerMenu instanceof MEStorageMenu menu) {
            if (menu.getHost() instanceof appeng.api.implementations.menuobjects.ItemMenuHost<?> host
                    && host.getItemStack().is(ModContent.NETWORK_LINKER.get())) return host.getItemStack();
            if (menu.getHost() instanceof dev.recursivecraft.content.ContainerPlannerBlockEntity planner
                    && planner.canUse(player)) return planner.shadowLinker();
        }
        ItemStack opened=OPENED_TERMINALS.get(player);
        if(opened!=null){
            boolean carried=NetworkLinkerAccess.all(player).stream().anyMatch(handle->handle.stack()==opened);
            var planner=dev.recursivecraft.content.ContainerPlannerBlockEntity.bound(player,opened);
            if(carried||planner!=null&&planner.canUse(player))return opened;
            OPENED_TERMINALS.remove(player);
        }
        ItemStack held = BindingService.heldLinker(player);
        if (!held.isEmpty() && AeNetworkLink.read(held).isPresent()) return held;
        ItemStack nested = linkedLinkerIn(player.getMainHandItem());
        if (!nested.isEmpty()) return nested;
        nested = linkedLinkerIn(player.getOffhandItem());
        if (!nested.isEmpty()) return nested;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(ModContent.NETWORK_LINKER.get()) && AeNetworkLink.read(stack).isPresent()) return stack;
            nested = linkedLinkerIn(stack);
            if (!nested.isEmpty()) return nested;
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(ModContent.NETWORK_LINKER.get()) && AeNetworkLink.read(stack).isPresent()) return stack;
        }
        IItemHandler curios = player.getCapability(CuriosIntegration.ITEM_HANDLER);
        if (curios != null) {
            for (int slot = 0; slot < curios.getSlots(); slot++) {
                ItemStack stack = curios.getStackInSlot(slot);
                if (isLinkedLinker(stack)) return stack;
                nested = linkedLinkerIn(stack);
                if (!nested.isEmpty()) return nested;
            }
        }
        return held;
    }

    private static ItemMenuHostLocator terminalLocator(ServerPlayer player) {
        if (isLinkedTerminalHost(player.getMainHandItem())) return MenuLocators.forHand(player, InteractionHand.MAIN_HAND);
        if (isLinkedTerminalHost(player.getOffhandItem())) return MenuLocators.forHand(player, InteractionHand.OFF_HAND);
        for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
            if (isLinkedTerminalHost(player.getInventory().items.get(slot))) return MenuLocators.forInventorySlot(slot);
        }
        IItemHandler curios = player.getCapability(CuriosIntegration.ITEM_HANDLER);
        if (curios != null) {
            for (int slot = 0; slot < curios.getSlots(); slot++) {
                if (isLinkedTerminalHost(curios.getStackInSlot(slot))) return MenuLocators.forCurioSlot(slot);
            }
        }
        return null;
    }

    private static boolean isLinkedLinker(ItemStack stack) {
        return stack.is(ModContent.NETWORK_LINKER.get()) && AeNetworkLink.read(stack).isPresent();
    }

    private static boolean isLinkedTerminalHost(ItemStack stack) {
        return isLinkedLinker(stack) || !linkedLinkerIn(stack).isEmpty();
    }

    private static ItemStack linkedLinkerIn(ItemStack stack) {
        return ItemStack.EMPTY;
    }

    static void sendPreview(ServerPlayer player, RecipeTreePlanning.Result plan) {
        List<CraftlinePayloads.MaterialView> missing = plan.missing().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> new CraftlinePayloads.MaterialView(
                        entry.getKey().wire(), entry.getValue())).toList();
        List<CraftlinePayloads.StepView> steps = plan.steps().stream()
                .map(step -> new CraftlinePayloads.StepView(
                        step.recipeId().toString(), step.family(), step.output().wire(),
                        step.operations(), step.outputPerCraft())).toList();
        List<CraftlinePayloads.TreeNodeView> nodes = PlanningPreviewNodes.encode(plan.nodes());
        PlanningSessionService.Session session = PlanningSessionService.currentSession(player);
        List<String> expanded = session != null && session.target().equals(plan.target())
                ? session.expandedResources().stream().sorted().map(CraftResource::wire).toList()
                : List.of();
        boolean storageBlocked = false;
        Map<CraftResource,Long> requiredMaterials=Map.of();
        String storageError = CraftingStorageNotice.KEY;
        if (plan.complete() && !plan.steps().isEmpty() && session != null) {
            var network = AeNetworkLink.resolve(player.server, session.anchor()).orElse(null);
            if (network != null) {
                try {
                    requiredMaterials = OrderService.materialRequirements(player, session.anchor(), plan.steps(),
                            session.ignoreItemComponents(),OrderMaterialRequirements.completionStock(plan.target(),plan.count(),
                                    plan.seedReserves(),java.util.Optional.ofNullable(JeiSelectionPlanning.snapshot(player,plan.target())).map(ExternalRecipeSnapshot::toSpec).orElse(null)));
                    long bytes=AeCraftingCapacity.requiredBytes(plan.steps(),requiredMaterials);
                    var cpuProfile = dev.recursivecraft.data.TerminalProgressionData.get(player.server)
                            .profile(player.getUUID(), session.anchor());
                    storageBlocked = !AeCpuAssignments.canRunNow(network.grid(), bytes,
                            cpuProfile.quantumCpuUpgrade);
                    if (storageBlocked) storageError = CraftingStorageNotice.encode(bytes,
                            AeCpuAssignments.availableStorage(network.grid()));
                } catch (IllegalArgumentException | IllegalStateException | ArithmeticException ignored) {
                    // An unavailable recipe is reported by the planner itself.
                }
            }
        }
        var preview = new CraftlinePayloads.PlanPreview(
                plan.target().wire(), plan.count(), plan.craftable() && !storageBlocked, plan.complete(),
                plan.pendingNodes(), storageBlocked ? storageError : plan.error(), missing, steps, nodes, expanded,
                CraftlineSavedData.get(player.server).gooAutoRefillGlobal(),
                session != null ? session.manualMode() : CraftlineSavedData.get(player.server).manualPlanning(player.getUUID()),
                session != null && session.target().equals(plan.target()) && session.searching(),
                session != null && session.target().equals(plan.target()) ? session.searchStopReason() : "",
                session != null ? session.ignoreItemComponents()
                        : CraftlineSavedData.get(player.server).ignoreItemComponents(player.getUUID()))
                .withSeedPolicy(session == null || session.reserveSeeds(), session != null && session.hasCycles(plan.nodes()))
                .withRequiredMaterials(requiredMaterials.entrySet().stream().map(e->new CraftlinePayloads.MaterialView(e.getKey().wire(),e.getValue())).toList());
        final int segmentSize = 64;
        int largest = Math.max(preview.requiredMaterials().size(),Math.max(missing.size(), Math.max(steps.size(), nodes.size())));
        if (largest <= (preview.manualMode() ? segmentSize : 8_192)) {
            send(player, preview);
            return;
        }
        int total = (largest + segmentSize - 1) / segmentSize;
        long batchId = PREVIEW_BATCH_IDS.incrementAndGet();
        for (int index = 0; index < total; index++) {
            int start = index * segmentSize;
            var part = new CraftlinePayloads.PlanPreview(preview.target(), preview.count(),
                    preview.craftable(), preview.complete(), preview.pendingNodes(), preview.error(),
                    preview.missing().subList(Math.min(start, missing.size()), Math.min(start + segmentSize, missing.size())),
                    preview.steps().subList(Math.min(start, steps.size()), Math.min(start + segmentSize, steps.size())),
                    preview.nodes().subList(Math.min(start, nodes.size()), Math.min(start + segmentSize, nodes.size())),
                    index == 0 ? preview.expanded() : List.of(), preview.gooAutoRefill(),
                    preview.manualMode(), preview.searching(), preview.searchStopReason(),
                    preview.ignoreItemComponents(), PLAN_CLICK_IDS.getOrDefault(player, 0L), preview.reserveSeeds(), preview.hasCycles(),
                    preview.requiredMaterials().subList(Math.min(start,preview.requiredMaterials().size()),Math.min(start+segmentSize,preview.requiredMaterials().size())));
            send(player, new CraftlinePayloads.PlanPreviewSegment(batchId, index, total, part));
        }
    }

    private static CraftlinePayloads.PlanPreview emptyPreview(String target, long count, String error) {
        return new CraftlinePayloads.PlanPreview(
                target, count, false, false, 0, error, List.of(), List.of(), List.of(), List.of(), false);
    }

    private static CraftlinePayloads.PlanPreview pendingPreview(ServerPlayer player, String target, long count) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        return new CraftlinePayloads.PlanPreview(target, count, false, false, 1, "",
                List.of(), List.of(), List.of(), List.of(), data.gooAutoRefillGlobal(),
                data.manualPlanning(player.getUUID()), true, "", data.ignoreItemComponents(player.getUUID()));
    }

    private static List<CraftlinePayloads.SavedPlanView> savedPlanViews(
            ServerPlayer player, CraftlineSavedData data, GlobalPos anchor) {
        List<CraftlinePayloads.SavedPlanView> views = new java.util.ArrayList<>();
        long gameTime = player.server.overworld().getGameTime();
        List<dev.recursivecraft.data.SavedPlan> savedPlans =
                data.savedPlansFor(player.getUUID(), anchor);
        UUID refreshId = savedPlans.stream()
                .filter(saved -> {
                    SavedPlanEvaluation cached = SAVED_PLAN_CACHE.get(saved.id());
                    return cached == null
                            || gameTime < cached.gameTime()
                            || gameTime - cached.gameTime() >= SAVED_PLAN_REFRESH_TICKS;
                })
                .min(Comparator.comparingLong(saved -> {
                    SavedPlanEvaluation cached = SAVED_PLAN_CACHE.get(saved.id());
                    return cached == null ? Long.MIN_VALUE : cached.gameTime();
                }))
                .map(dev.recursivecraft.data.SavedPlan::id).orElse(null);
        for (dev.recursivecraft.data.SavedPlan saved : savedPlans) {
            SavedPlanEvaluation evaluation = SAVED_PLAN_CACHE.get(saved.id());
            boolean stale = evaluation == null
                    || gameTime < evaluation.gameTime()
                    || gameTime - evaluation.gameTime() >= SAVED_PLAN_REFRESH_TICKS;
            if (stale && saved.id().equals(refreshId)) {
                RecipeTreePlanning.Result refreshed = RecipeTreePlanning.plan(
                        player, anchor, saved.target(), saved.count(),
                        data.recipeDefaults(player.getUUID()), Map.of(),
                        data.recipeAmountOverrides(player.getUUID()),
                        data.prunedResources(player.getUUID()));
                evaluation = new SavedPlanEvaluation(gameTime, refreshed);
                SAVED_PLAN_CACHE.put(saved.id(), evaluation);
            }
            RecipeTreePlanning.Result result = evaluation == null ? null : evaluation.result();
            if (result == null) {
                views.add(new CraftlinePayloads.SavedPlanView(
                        saved.id(), saved.target().wire(), saved.count(), false, List.of()));
                continue;
            }
            List<CraftlinePayloads.MaterialView> missing = result.missing().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(entry -> new CraftlinePayloads.MaterialView(
                            entry.getKey().wire(), entry.getValue()))
                    .toList();
            boolean ready = result.craftable();
            views.add(new CraftlinePayloads.SavedPlanView(
                    saved.id(), saved.target().wire(), saved.count(), ready, missing));
            if (ready && !saved.readyNotified()) {
                send(player, new CraftlinePayloads.SavedPlanReady(
                        saved.id(), saved.target().wire(), saved.count()));
                data.markSavedPlanNotified(saved.id());
            }
        }
        return List.copyOf(views);
    }

    private record SavedPlanEvaluation(long gameTime, RecipeTreePlanning.Result result) {
    }

    private static void send(
            ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
        if (payload instanceof CraftlinePayloads.PlanPreview preview)
            payload = preview.withClientRequestId(PLAN_CLICK_IDS.getOrDefault(player, 0L));
        if (payload instanceof CraftlinePayloads.TerminalState state)
            payload = state.withClientRequestId(PLAN_CLICK_IDS.getOrDefault(player, 0L));
        PacketDistributor.sendToPlayer(player, payload,
                new net.minecraft.network.protocol.common.custom.CustomPacketPayload[0]);
    }
}
