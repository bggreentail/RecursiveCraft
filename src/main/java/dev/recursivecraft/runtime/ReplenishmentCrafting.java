package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.replenishment.ReplenishmentSavedData;
import dev.recursivecraft.replenishment.ReplenishmentService;
import dev.recursivecraft.planner.PlanningWorkSession;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;

/** Snapshot-only search on a bounded worker, real payment and order creation on the server. */
public final class ReplenishmentCrafting {
    private static final ThreadPoolExecutor WORKER = new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1),task -> {
        var thread = new Thread(task, "RecursiveCraft restock planner"); thread.setDaemon(true); return thread;
    });
    private static Ticket busy;
    private static final Map<ServerPlayer, Selection> SELECTIONS = new WeakHashMap<>();
    private record Selection(UUID rule, long revision, PlanningSessionService.Session session,
                             appeng.menu.locator.MenuHostLocator origin) {}
    public record Ticket(UUID rule, long revision, int count, GlobalPos anchor, RecipeTreePlanning.Prepared prepared,
                         Future<RecipeTreePlanner.Result> result) {}
    private ReplenishmentCrafting() {}

    static Optional<GlobalPos> planningAnchor(ServerPlayer player,CraftResource target) {
        var selected=SELECTIONS.get(player);
        return selected!=null && selected.session==PlanningSessionService.currentSession(player)
                && selected.session.target().equals(target)?Optional.of(selected.session.anchor()):Optional.empty();
    }
    static void sessionReplaced(ServerPlayer player,PlanningSessionService.Session previous,PlanningSessionService.Session next) {
        var selected=SELECTIONS.get(player);if(selected==null)return;
        if(previous!=null && selected.session==previous && previous.target().equals(next.target()) && previous.anchor().equals(next.anchor()))
            SELECTIONS.put(player,new Selection(selected.rule,selected.revision,next,selected.origin));
        else SELECTIONS.remove(player);
    }

    public static void open(ServerPlayer player, GlobalPos anchor, ReplenishmentSavedData.Rule rule) {
        var origin=player.containerMenu instanceof appeng.menu.AEBaseMenu menu?menu.getLocator():null;
        TerminalService.previewAtAnchor(player, anchor, CraftResource.item(rule.sample).wire(),
                Math.max(1, rule.demand.target));
        SELECTIONS.put(player, new Selection(rule.id, rule.demand.revision, PlanningSessionService.currentSession(player),origin));
    }
    static boolean saved(ServerPlayer player, PlanningSessionService.Session session,
                      Map<CraftResource, net.minecraft.resources.ResourceLocation> selected) {
        var selection = SELECTIONS.get(player);
        if (selection == null || selection.session != session || !selected.containsKey(session.target())) return false;
        var data = ReplenishmentSavedData.get(player.server);
        var rule = data.rules.stream().filter(r -> r.id.equals(selection.rule)).findFirst().orElse(null);
        var network = rule==null?null:ReplenishmentService.availableNetwork(player,rule.network);
        if (rule == null || rule.retiring || rule.demand.revision != selection.revision
                || network == null || !rule.owner.equals(player.getUUID())
                || dev.recursivecraft.integration.ae2.AeNetworkLink.resolve(player.server,session.anchor()).filter(n->n.grid()==network.grid()).isEmpty()
                || !CraftResource.item(rule.sample).equals(session.target())) return false;
        rule.recipe = selected.get(session.target()); rule.demand.revision++; rule.retryAt = 0;
        rule.demand.state = rule.demand.enabled ? "monitoring" : "paused";
        data.setDirty(); SELECTIONS.remove(player);
        // Reopen the originating real AE Menu, never reuse a screen whose container was closed.
        if(selection.origin!=null && appeng.menu.MenuOpener.open(appeng.menu.me.items.WirelessCraftingTermMenu.TYPE,player,selection.origin)) {
            var reply=new net.minecraft.nbt.CompoundTag();reply.putInt("return_slot",rule.slot);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new dev.recursivecraft.network.ReplenishmentPayloads.State(reply));
            ClientPlanningService.supersede(player);
            return true;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("补货默认配方已保存，来源终端不可用，暂无法返回"), false);
        return false;
    }

    /** At most one snapshot/search in flight across all restock rules. */
    public static boolean idle() { return busy == null; }
    public static boolean supports(net.minecraft.world.item.ItemStack sample) {
        var resource=CraftResource.item(sample);
        return UpgradePlanning.upgrade(resource)==null && MimeticUpgradePlanning.upgrade(resource)==null;
    }
    public static Ticket start(ServerPlayer player, GlobalPos anchor, ReplenishmentSavedData.Rule rule, int deficit) {
        if (!idle() || rule.recipe == null || deficit < 1) return null;
        var data = CraftlineSavedData.get(player.server);
        var choices = new HashMap<>(data.recipeDefaults(player.getUUID()));
        choices.put(CraftResource.item(rule.sample), rule.recipe);
        var ingredients = data.ingredientDefaults(player.getUUID());
        var pruned = data.prunedResources(player.getUUID());
        var prepared = RecipeTreePlanning.prepare(player, anchor, CraftResource.item(rule.sample), deficit,
                data.recipeAmountOverrides(player.getUUID()), Set.copyOf(ingredients.values()), choices, false, false);
        if (!prepared.error().isEmpty()) { rule.demand.state = prepared.error(); return null; }
        var recipes = Map.copyOf(choices);
        var future = WORKER.submit(() -> PlanningWorkSession.run(5_000_000_000L,
                () -> RecipeTreePlanning.solvePrepared(prepared, recipes, ingredients, Map.of(), Map.of(),
                        pruned, false, false, Integer.MAX_VALUE, Set.of(), false)));
        return busy = new Ticket(rule.id, rule.demand.revision, deficit, anchor, prepared, future);
    }
    public static void cancel(Ticket ticket) {
        ticket.result.cancel(true); WORKER.purge(); if (busy == ticket) busy = null;
    }
    public static CraftOrder finish(ServerPlayer player, Ticket ticket, ReplenishmentSavedData.Rule rule) {
        if (!ticket.result.isDone()) return null;
        try {
            var raw=ticket.result.get();
            var plan = RecipeTreePlanning.finishPrepared(player, ticket.prepared, raw);
            if (!plan.craftable()) { rule.demand.state = raw.stopReason().equals("selected_recipe_unavailable")
                    ? "error.recursivecraft.plan_selected_recipe_unavailable" : plan.error(); return null; }
            // Catalog and amounts may have changed while the immutable worker snapshot was searched.
            var data = CraftlineSavedData.get(player.server);
            var choices = new HashMap<>(data.recipeDefaults(player.getUUID())); choices.put(plan.target(), rule.recipe);
            var fresh = RecipeTreePlanning.prepare(player, ticket.prepared.anchor(), plan.target(), plan.count(),
                    data.recipeAmountOverrides(player.getUUID()), Set.of(), choices, false, false);
            if (!fresh.error().isEmpty()) { rule.demand.state = fresh.error(); return null; }
            if (fresh.catalogEpoch() != ticket.prepared.catalogEpoch()
                    || !fresh.amountOverrides().equals(ticket.prepared.amountOverrides())) {
                rule.demand.state = "error.recursivecraft.plan_stale"; return null;
            }
            var order = OrderService.submitPlanned(player, fresh.anchor(), plan.target(), plan.count(), plan.steps(), false,plan.seedReserves());
            // Stored in the same persistent order record as its real materials, never just on a UI stack.
            order.replenishmentRule(rule.id); data.changed(); rule.demand.state = "crafting"; return order;
        } catch (ExecutionException | InterruptedException failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            rule.demand.state = "error.recursivecraft.plan_time_limit"; return null;
        } catch (RuntimeException failure) {
            rule.demand.state = failure.getMessage() == null ? "error.recursivecraft.order_failed" : failure.getMessage(); return null;
        } finally { if (busy == ticket) busy = null; }
    }
}
