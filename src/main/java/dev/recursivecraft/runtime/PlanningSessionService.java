package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public final class PlanningSessionService {
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    private PlanningSessionService() {
    }

    static RecipeTreePlanning.Result begin(
            ServerPlayer player,
            GlobalPos anchor,
            CraftResource target,
            long count,
        ResourceLocation preferredRecipe) {
        return rebuild(player, beginAsync(player, anchor, target, count, preferredRecipe));
    }

    static Session beginAsync(
            ServerPlayer player, GlobalPos anchor, CraftResource target, long count,
            ResourceLocation preferredRecipe) {
        long optimizedCount = BrewingBatchPolicy.optimizeRequestedCount(target, count);
        Session session = new Session(anchor, target, optimizedCount);
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        session.manualMode = data.manualPlanning(player.getUUID());
        session.ignoreItemComponents = data.ignoreItemComponents(player.getUUID());
        session.recipeOverrides.putAll(data.recipeDefaults(player.getUUID()));
        session.ingredientOverrides.putAll(data.ingredientDefaults(player.getUUID()));
        session.amountOverrides.putAll(data.recipeAmountOverrides(player.getUUID()));
        session.prunedResources.addAll(data.prunedResources(player.getUUID()));
        session.expandedResources.addAll(data.expandedResources(player.getUUID(), target));
        if (preferredRecipe != null) session.recipeOverrides.put(target, preferredRecipe);
        Session previous=SESSIONS.put(player.getUUID(), session);
        if(previous!=null && previous.target.equals(target) && AeNetworkLink.same(previous.anchor,anchor))
            session.reserveSeeds=previous.reserveSeeds;
        ReplenishmentCrafting.sessionReplaced(player,previous,session);
        // The selected JEI items are scoped to the current live planning session.
        if (!JeiSelectionPlanning.isTarget(target))
            data.putLastPlan(player.getUUID(), target, optimizedCount);
        return session;
    }

    static Session restoreAsync(ServerPlayer player, GlobalPos anchor) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && AeNetworkLink.same(session.anchor, anchor)) return session;
        CraftlineSavedData.LastPlan last = CraftlineSavedData.get(player.server).lastPlan(player.getUUID());
        return last == null ? null : beginAsync(player, anchor, last.target(), last.count(), null);
    }

    static RecipeTreePlanning.Result restore(ServerPlayer player, GlobalPos anchor) {
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && AeNetworkLink.same(session.anchor, anchor)) {
            // Opening the linker or arriving from JEI must not synchronously plan
            // the same remembered tree again. Selection changes, manual planning
            // and order submission already rebuild it when fresh stock is needed.
            return session.latest == null ? rebuild(player, session) : session.latest;
        }
        CraftlineSavedData.LastPlan last = CraftlineSavedData.get(player.server).lastPlan(player.getUUID());
        if (last == null) return null;
        return begin(player, anchor, last.target(), last.count(), null);
    }

    static RecipeTreePlanning.Result current(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null
                ? RecipeTreePlanning.Result.failure(CraftResource.parse("minecraft:air"), 0,
                        "error.recursivecraft.no_plan")
                : session.latest == null
                        ? RecipeTreePlanning.Result.failure(session.target, session.count,
                                "error.recursivecraft.no_plan")
                        : session.latest;
    }

    static Session updateAsync(ServerPlayer player, String kind, String key, String rawValue) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return null;
        if (kind.equals("mode")) {
            session.manualMode = Boolean.parseBoolean(rawValue);
            CraftlineSavedData.get(player.server).setManualPlanning(player.getUUID(), session.manualMode);
        } else if (kind.equals("reserve_seeds")) {
            session.reserveSeeds = Boolean.parseBoolean(rawValue);
        } else if (kind.equals("ignore_components")) {
            session.ignoreItemComponents = Boolean.parseBoolean(rawValue);
            CraftlineSavedData.get(player.server).setIgnoreItemComponents(player.getUUID(), session.ignoreItemComponents);
        } else if (kind.equals("save_defaults")) {
            if (session.latest != null) {
                CraftResource branch = key.isEmpty() ? null : CraftResource.parse(key);
                int occurrence = -1;
                if (branch != null) {
                    try { occurrence = Integer.parseInt(rawValue); }
                    catch (NumberFormatException ignored) { occurrence = -1; }
                }
                Map<CraftResource, ResourceLocation> selected = key.isEmpty()
                        ? (session.manualMode || session.latest.complete())
                                ? defaultRecipesFromNodes(session.latest.nodes(), null, 0) : Map.of()
                        : branch != null && occurrence >= 0
                                ? defaultRecipesFromNodes(session.latest.nodes(), branch, occurrence) : Map.of();
                CraftlineSavedData data = CraftlineSavedData.get(player.server);
                selected.forEach((resource, recipe) -> {
                    data.setRecipeDefault(player.getUUID(), resource, recipe);
                    session.recipeOverrides.put(resource, recipe);
                });
                if(ReplenishmentCrafting.saved(player, session, selected))return null;
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        selected.isEmpty() ? "gui.recursivecraft.save_defaults_empty"
                                : "gui.recursivecraft.save_defaults_saved", selected.size()), false);
            } else {
                player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                        "gui.recursivecraft.save_defaults_unavailable"), false);
            }
        } else if (kind.equals("recipe")) {
            CraftResource item = CraftResource.parse(key);
            ResourceLocation value = ResourceLocation.tryParse(rawValue);
            Set<ResourceLocation> allowed = session.availableRecipes(item);
            if (item != null && value != null && allowed.contains(value)) {
                session.recipeOverrides.put(item, value);
                session.expandThrough(item);
                CraftlineSavedData.get(player.server).setRecipeDefault(player.getUUID(), item, value);
            }
        } else if (kind.equals("ingredient")) {
            CraftResource value = CraftResource.parse(rawValue);
            Set<CraftResource> allowed = session.allowedAlternatives.getOrDefault(key, Set.of());
            if (value != null && allowed.contains(value)) {
                session.ingredientOverrides.put(key, value);
                CraftlineSavedData.get(player.server).setIngredientDefault(player.getUUID(), key, value);
            }
        } else if (kind.equals("expand")) {
            CraftResource resource = CraftResource.parse(key);
            if (resource != null) {
                boolean expanded = Boolean.parseBoolean(rawValue);
                if (expanded) { session.expandedResources.add(resource); session.expandThrough(resource); }
                else session.expandedResources.remove(resource);
                CraftlineSavedData.get(player.server).setExpanded(
                        player.getUUID(), session.target, resource, expanded);
            }
        } else if (kind.equals("prune")) {
            CraftResource resource = CraftResource.parse(key);
            boolean visible = resource != null
                    && session.interactionNodes.stream().anyMatch(node -> node.item().equals(resource));
            if (visible) {
                boolean pruned = Boolean.parseBoolean(rawValue);
                if (pruned) session.prunedResources.add(resource);
                else session.prunedResources.remove(resource);
                CraftlineSavedData.get(player.server).setPruned(player.getUUID(), resource, pruned);
            }
        }
        if (!kind.equals("expand")) session.latest = null;
        return session;
    }

    /** Save explicit server-side recipe choices; pending nodes have no program to save. */
    static Map<CraftResource, ResourceLocation> defaultRecipesFromNodes(
            List<RecipeTreePlanning.Node> nodes, CraftResource branch, int occurrence) {
        Set<Integer> included = null;
        if (branch != null) {
            int seen = 0;
            RecipeTreePlanning.Node root = null;
            for (RecipeTreePlanning.Node node : nodes) {
                if (node.depth() == 1 && node.item().equals(branch) && seen++ == occurrence) {
                    root = node;
                    break;
                }
            }
            if (root == null) return Map.of();
            included = new HashSet<>();
            included.add(root.id());
            for (RecipeTreePlanning.Node node : nodes)
                if (included.contains(node.parent())) included.add(node.id());
        }
        Map<CraftResource, ResourceLocation> selected = new LinkedHashMap<>();
        for (RecipeTreePlanning.Node node : nodes) {
            if (included != null && !included.contains(node.id())) continue;
            if (node.deferred()) continue;
            if (node.recipe().isBlank()) continue;
            ResourceLocation recipe = ResourceLocation.tryParse(node.recipe());
            if (recipe == null || recipe.equals(RecipeTreePlanner.CYCLE_SEED_RECIPE)) continue;
            selected.putIfAbsent(node.item(), recipe);
        }
        return Map.copyOf(selected);
    }

    static RecipeTreePlanning.Result update(
            ServerPlayer player, String kind, String key, String rawValue) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return current(player);
        if (kind.equals("recipe")) {
            CraftResource item = CraftResource.parse(key);
            ResourceLocation value = ResourceLocation.tryParse(rawValue);
            Set<ResourceLocation> allowed = session.availableRecipes(item);
            if (item != null && value != null && allowed.contains(value)) {
                CraftlineSavedData data = CraftlineSavedData.get(player.server);
                data.setRecipeDefault(player.getUUID(), item, value);

                // A recipe change is a new planning decision, not a patch to the old
                // visible nodes. Recreate the session from its root so no candidate,
                // stock allocation or selected branch from the first expansion can
                // survive into the refreshed tree.
                return rebuildFresh(player, session, data);
            }
        } else if (kind.equals("ingredient")) {
            CraftResource value = CraftResource.parse(rawValue);
            Set<CraftResource> allowed = session.allowedAlternatives.getOrDefault(key, Set.of());
            if (value != null && allowed.contains(value)) {
                session.ingredientOverrides.put(key, value);
                CraftlineSavedData.get(player.server).setIngredientDefault(player.getUUID(), key, value);
            }
        } else if (kind.equals("prune")) {
            CraftResource resource = CraftResource.parse(key);
            boolean visible = resource != null && session.latest != null
                    && session.latest.nodes().stream().anyMatch(node -> node.item().equals(resource));
            if (visible) {
                CraftlineSavedData data = CraftlineSavedData.get(player.server);
                data.setPruned(player.getUUID(), resource, Boolean.parseBoolean(rawValue));
                return rebuildFresh(player, session, data);
            }
        }
        return rebuild(player, session);
    }

    /** Legacy wire compatibility; manual chemical quantity corrections have been retired. */
    static RecipeTreePlanning.Result updateAmount(ServerPlayer player,String recipeId,CraftResource resource,boolean output,long amount) {
        return current(player);
    }
    static Session updateAmountAsync(ServerPlayer player,String recipeId,CraftResource resource,boolean output,long amount) {
        return SESSIONS.get(player.getUUID());
    }

    private static RecipeTreePlanning.Result rebuildFresh(
            ServerPlayer player, Session previous, CraftlineSavedData data) {
        Session refreshed = new Session(previous.anchor, previous.target, previous.count);
        refreshed.recipeOverrides.putAll(data.recipeDefaults(player.getUUID()));
        refreshed.ingredientOverrides.putAll(data.ingredientDefaults(player.getUUID()));
        refreshed.amountOverrides.putAll(data.recipeAmountOverrides(player.getUUID()));
        refreshed.reserveSeeds = previous.reserveSeeds;
        refreshed.manualMode = data.manualPlanning(player.getUUID());
        refreshed.ignoreItemComponents = data.ignoreItemComponents(player.getUUID());
        refreshed.prunedResources.addAll(data.prunedResources(player.getUUID()));
        refreshed.expandedResources.addAll(data.expandedResources(player.getUUID(), previous.target));
        SESSIONS.put(player.getUUID(), refreshed);
        return rebuild(player, refreshed);
    }

    static void clearForNewClick(ServerPlayer player) {
        SESSIONS.remove(player.getUUID());
    }

    static Session currentSession(ServerPlayer player) {
        return SESSIONS.get(player.getUUID());
    }

    /**
     * 界面已经画出配方树、但会话的 {@code latest} 还没回填时（例如刚改过配方/材料选择、
     * 异步规划还在路上），同步补算一次，避免「树在眼前、提交却说无规划树」。
     * 会话不存在时返回 {@code null}（由调用方按新目标重建）。
     */
    static RecipeTreePlanning.Result refresh(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return session == null ? null : rebuild(player, session);
    }

    static void applyValidated(
            Session session, RecipeTreePlanning.Result result,
            long catalogEpoch, long stockRevision) {
        session.catalogEpoch = catalogEpoch;
        session.stockRevision = stockRevision;
        populate(session, result);
    }

    public static void invalidateAnchor(GlobalPos anchor) {
        SESSIONS.values().stream()
                .filter(session -> AeNetworkLink.same(session.anchor, anchor))
                .forEach(session -> session.latest = null);
    }

    static void discard(UUID owner, GlobalPos anchor) {
        Session session = SESSIONS.get(owner);
        if (session != null && AeNetworkLink.same(session.anchor, anchor)) {
            SESSIONS.remove(owner);
        }
    }

    /** Dynamic providers such as villager trades can change outside a datapack reload. */
    public static void invalidateAll() {
        SESSIONS.values().forEach(session -> session.latest = null);
    }

    private static RecipeTreePlanning.Result rebuild(ServerPlayer player, Session session) {
        RecipeTreePlanning.Prepared prepared = RecipeTreePlanning.prepare(
                player, session.anchor, session.target, session.count, session.amountOverrides,
                ClientPlanningService.slicePriorities(session), session.recipeOverrides, session.manualMode,
                session.ignoreItemComponents);
        session.cyclicResources(prepared.cyclicResources());
        if (prepared.error().isEmpty()) dropUnavailableMossChoices(player, session, prepared.recipes());
        RecipeTreePlanning.Result result = prepared.error().isEmpty()
                ? RecipeTreePlanning.finishPrepared(player, prepared, RecipeTreePlanning.solvePrepared(
                        prepared, session.recipeOverrides, session.ingredientOverrides,
                        Map.of(), Map.of(), session.prunedResources, false, false,
                        Integer.MAX_VALUE, Set.of(), session.manualMode, session.reserveSeeds))
                : RecipeTreePlanning.Result.failure(session.target, session.count, prepared.error());
        session.catalogEpoch = prepared.catalogEpoch();
        session.stockRevision = prepared.stockRevision();
        populate(session, result);
        return result;
    }

    static void dropUnavailableMossChoices(ServerPlayer player, Session session,
            List<dev.recursivecraft.planner.RecipeSpec<CraftResource>> recipes) {
        Set<String> live = recipes.stream().map(dev.recursivecraft.planner.RecipeSpec::id)
                .collect(java.util.stream.Collectors.toSet());
        var choices = session.recipeOverrides.entrySet().iterator();
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        while (choices.hasNext()) {
            var choice = choices.next();
            if (!choice.getValue().toString().startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX)
                    || live.contains(choice.getValue().toString())) continue;
            data.clearRecipeDefault(player.getUUID(), choice.getKey(), choice.getValue());
            choices.remove();
        }
    }

    static void populate(Session session, RecipeTreePlanning.Result result) {
        session.latest = result;
        session.interactionNodes = result.nodes();
        // A popup can still show choices from an earlier partial preview. Keep
        // the session's discovered choices until a new planning session starts.
        for (RecipeTreePlanning.Node node : result.nodes()) {
            Set<ResourceLocation> discovered = node.recipes().stream()
                    .map(RecipeTreePlanning.RecipeChoice::recipe)
                    .map(ResourceLocation::tryParse).filter(id -> id != null)
                    .collect(java.util.stream.Collectors.toSet());
            session.allowedRecipes.merge(node.item(), discovered, (existing, additional) -> {
                java.util.HashSet<ResourceLocation> combined = new java.util.HashSet<>(existing);
                combined.addAll(additional);
                return Set.copyOf(combined);
            });
            if (!node.ingredientKey().isEmpty()) {
                session.allowedAlternatives.merge(node.ingredientKey(), Set.copyOf(node.alternatives()),
                        (existing, additional) -> {
                            var combined = new java.util.HashSet<>(existing);
                            combined.addAll(additional);
                            return Set.copyOf(combined);
                        });
            }
        }
    }

    static final class Session {
        private final GlobalPos anchor;
        private final CraftResource target;
        private final long count;
        private final Map<CraftResource, ResourceLocation> recipeOverrides = new LinkedHashMap<>();
        private final Map<String, CraftResource> ingredientOverrides = new LinkedHashMap<>();
        private final Map<String, Long> amountOverrides = new LinkedHashMap<>();
        private final Set<CraftResource> prunedResources = new java.util.LinkedHashSet<>();
        private final Set<CraftResource> expandedResources = new java.util.LinkedHashSet<>();
        private final Map<CraftResource, Set<ResourceLocation>> allowedRecipes = new HashMap<>();
        private final Map<String, Set<CraftResource>> allowedAlternatives = new HashMap<>();
        private RecipeTreePlanning.Result latest;
        private java.util.List<RecipeTreePlanning.Node> interactionNodes = java.util.List.of();
        private int visibleDepth = 3;
        private boolean manualMode;
        private boolean ignoreItemComponents;
        private boolean reserveSeeds = true;
        private Set<CraftResource> cyclicResources = Set.of();
        boolean reserveSeeds() { return reserveSeeds; }
        void cyclicResources(Set<CraftResource> resources) { cyclicResources = Set.copyOf(resources); }
        boolean hasCycles(java.util.List<RecipeTreePlanning.Node> nodes) {
            return nodes.stream().anyMatch(node -> cyclicResources.contains(node.item()) || node.cycle());
        }
        private boolean searching;
        private String searchStopReason="";
        boolean searching(){return searching;}
        String searchStopReason(){return searchStopReason;}
        void searchState(boolean running,String reason){searching=running;searchStopReason=reason;}
        boolean manualMode() { return manualMode; }
        boolean ignoreItemComponents() { return ignoreItemComponents; }

        void expandThrough(CraftResource resource) {
            int depth = interactionNodes.stream().filter(node -> node.item().equals(resource))
                    .mapToInt(RecipeTreePlanning.Node::depth).max().orElse(visibleDepth);
            visibleDepth = Math.min(96, Math.max(visibleDepth, depth + 2));
        }
        int visibleDepth() { return visibleDepth; }
        java.util.List<RecipeTreePlanning.Node> interactionNodes() { return interactionNodes; }
        private long catalogEpoch;
        private long stockRevision;

        Session(GlobalPos anchor, CraftResource target, long count) {
            this.anchor = anchor;
            this.target = target;
            this.count = count;
        }

        GlobalPos anchor() { return anchor; }
        CraftResource target() { return target; }
        long count() { return count; }
        RecipeTreePlanning.Result latest() { return latest; }
        Map<CraftResource, ResourceLocation> recipeOverrides() { return Map.copyOf(recipeOverrides); }
        Map<String, CraftResource> ingredientOverrides() { return Map.copyOf(ingredientOverrides); }
        Map<String, Long> amountOverrides() { return Map.copyOf(amountOverrides); }
        Set<CraftResource> prunedResources() { return Set.copyOf(prunedResources); }
        Set<CraftResource> expandedResources() { return Set.copyOf(expandedResources); }
        long catalogEpoch() { return catalogEpoch; }
        long stockRevision() { return stockRevision; }
        Set<ResourceLocation> availableRecipes(CraftResource resource) {
            return Set.copyOf(allowedRecipes.getOrDefault(resource, Set.of()));
        }
    }
}
