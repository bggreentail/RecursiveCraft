package dev.recursivecraft.runtime;

import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeInventorySnapshotCache;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.RecipeFamilies;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;

final class RecipeTreePlanning {
    private static final int AUTO_TREE_NODE_LIMIT = 32_768;
    private RecipeTreePlanning() {
    }

    static Result plan(
            ServerPlayer player,
            GlobalPos anchor,
            CraftResource target,
            long count,
            Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Map<String, Long> amountOverrides,
            Set<CraftResource> prunedResources) {
        return plan(player,anchor,target,count,recipeOverrides,ingredientOverrides,amountOverrides,prunedResources,false);
    }
    static Result plan(ServerPlayer player, GlobalPos anchor, CraftResource target, long count,
            Map<CraftResource,ResourceLocation> recipeOverrides, Map<String,CraftResource> ingredientOverrides,
            Map<String,Long> amountOverrides, Set<CraftResource> prunedResources, boolean manual) {
        Prepared prepared = prepare(player, anchor, target, count, amountOverrides,
                Set.copyOf(ingredientOverrides.values()),recipeOverrides,manual);
        if (!prepared.error().isEmpty()) return Result.failure(target, count, prepared.error());
        return finishPrepared(player, prepared, solvePrepared(prepared, recipeOverrides, ingredientOverrides,
                Map.of(), Map.of(), prunedResources, false, false, Integer.MAX_VALUE, Set.of(), manual));
    }

    static Prepared prepare(
            ServerPlayer player, GlobalPos anchor, CraftResource target, long count,
            Map<String, Long> amountOverrides) {
        return prepare(player, anchor, target, count, amountOverrides, Set.of());
    }

    static Prepared prepare(
            ServerPlayer player, GlobalPos anchor, CraftResource target, long count,
            Map<String, Long> amountOverrides, Set<CraftResource> preferredResources) {
        return prepare(player,anchor,target,count,amountOverrides,preferredResources,Map.of(),false);
    }
    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,long count,
            Map<String,Long> amountOverrides,Set<CraftResource> preferredResources,
            Map<CraftResource,ResourceLocation> recipeChoices,boolean manual) {
        return prepare(player,anchor,target,count,amountOverrides,preferredResources,recipeChoices,manual,false);
    }
    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,long count,
            Map<String,Long> amountOverrides,Set<CraftResource> preferredResources,
            Map<CraftResource,ResourceLocation> recipeChoices,boolean manual,boolean ignoreComponents) {
        return prepare(player,anchor,target,count,amountOverrides,preferredResources,recipeChoices,manual,
                ignoreComponents,new RecipeCatalogCache.RequestMemo());
    }
    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,long count,
            Map<String,Long> amountOverrides,Set<CraftResource> preferredResources,
            Map<CraftResource,ResourceLocation> recipeChoices,boolean manual,boolean ignoreComponents,
            RecipeCatalogCache.RequestMemo memo) {
        if (count < 1 || count > 1_000_000L) return Prepared.failure(
                anchor, target, count, amountOverrides, "error.recursivecraft.invalid_amount");
        var virtualUpgrade = UpgradePlanning.upgrade(target);
        if (virtualUpgrade != null && (count != 1 || !UpgradePlanning.eligible(player, anchor, virtualUpgrade)))
            return Prepared.failure(anchor, target, count, amountOverrides,
                    "order.recursivecraft.upgrade_linker_required");
        var mimeticUpgrade = MimeticUpgradePlanning.upgrade(target);
        if (mimeticUpgrade != null && (count != 1 || !MimeticUpgradePlanning.plannable(player, anchor, mimeticUpgrade)))
            return Prepared.failure(anchor, target, count, amountOverrides,
                    "order.recursivecraft.mimetic_tool_required");
        if (target == null || AeStorageAccess.key(target, player.registryAccess()) == null) {
            return Prepared.failure(anchor, target, count, amountOverrides,
                    "error.recursivecraft.unknown_resource");
        }
        var selection=JeiSelectionPlanning.snapshot(player,target);
        if(selection!=null) for(var ingredient:selection.ingredients()) {
            CraftResource goal=ingredient.alternatives().getFirst();
            var linkerGoal=UpgradePlanning.upgrade(goal);
            var toolGoal=MimeticUpgradePlanning.upgrade(goal);
            if((linkerGoal!=null || toolGoal!=null) && (count!=1 || ingredient.amount()!=1))
                return Prepared.failure(anchor,target,count,amountOverrides,"error.recursivecraft.invalid_amount");
            if(linkerGoal!=null && !UpgradePlanning.eligible(player,anchor,linkerGoal))
                return Prepared.failure(anchor,target,count,amountOverrides,"order.recursivecraft.upgrade_linker_required");
            if(toolGoal!=null && !MimeticUpgradePlanning.plannable(player,anchor,toolGoal))
                return Prepared.failure(anchor,target,count,amountOverrides,"order.recursivecraft.mimetic_tool_required");
        }
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, anchor).orElse(null);
        if (network == null) return Prepared.failure(anchor, target, count, amountOverrides,
                "error.recursivecraft.network_offline");
        if (!AeNetworkLink.canAccess(player, network.grid())) {
            return Prepared.failure(anchor, target, count, amountOverrides,
                    "error.recursivecraft.network_permission");
        }
        long stockStarted=System.nanoTime();
        var containerPlanner = dev.recursivecraft.content.ContainerPlannerBlockEntity.find(player.server, anchor);
        if (containerPlanner != null && !containerPlanner.inventoryReady())
            return Prepared.failure(anchor, target, count, amountOverrides, "error.recursivecraft.container_planner_scanning");
        AeInventorySnapshotCache.Snapshot stock = AeStorageAccess.snapshotResourceState(network.grid());
        Map<CraftResource, Long> effectiveStock =
                ExperienceBudget.stock(player,network.grid(),AeStorageAccess.withFluidContainerSubstitutes(stock.resources()));
        if (net.neoforged.fml.ModList.get().isLoaded("occultism")
                && target.itemStack(player.registryAccess()).getItem() instanceof dev.recursivecraft.content.PentaclePackageItem) {
            effectiveStock = new java.util.HashMap<>(effectiveStock);
            for (int slot=0; slot<player.getInventory().getContainerSize(); slot++) {
                var stack=player.getInventory().getItem(slot);
                if (!stack.isEmpty() && PentacleBlueprint.isChalk(CraftResource.item(stack)))
                    effectiveStock.merge(CraftResource.item(stack),(long)stack.getCount(),Long::sum);
            }
        }
        long catalogStarted=System.nanoTime();
        RecipeCatalogCache.Prepared catalog = RecipeCatalogCache.prepare(
                player, anchor, target, amountOverrides, effectiveStock.keySet(), preferredResources,recipeChoices,manual,ignoreComponents,memo);
        if (!catalog.error().isEmpty()) {
            return Prepared.failure(anchor, target, count, amountOverrides, catalog.error());
        }
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Planning prepare target={} stockMs={} catalogMs={} stockRevision={}",target.wire(),(catalogStarted-stockStarted)/1_000_000.0,(System.nanoTime()-catalogStarted)/1_000_000.0,stock.revision());
        return new Prepared(anchor, catalog.effectiveTarget() == null ? target : catalog.effectiveTarget(), count, catalog.recipes(), catalog.externalById(),
                catalog.cyclicResources(), catalog.epoch(), effectiveStock, stock.revision(),
                Map.copyOf(amountOverrides), LightningGeneration.capacity(network.grid(), player), "", manual,
                ignoreComponents);
    }

    static Result planPrepared(
            ServerPlayer player, Prepared prepared,
            Map<CraftResource, ResourceLocation> recipeOverrides,
            Map<String, CraftResource> ingredientOverrides,
            Map<String, ResourceLocation> occurrenceRecipeOverrides,
            Map<String, CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources,
            boolean fixed,
            boolean partial,
            int visibleDepth,
            Set<CraftResource> expandedResources) {
        try {
            return finishPrepared(player,prepared,solvePrepared(prepared,recipeOverrides,ingredientOverrides,
                    occurrenceRecipeOverrides,occurrenceIngredientOverrides,prunedResources,fixed,partial,visibleDepth,expandedResources));
        } catch (RuntimeException exception) {
            return Result.failure(prepared.target(),prepared.count(),"error.recursivecraft.plan_too_complex");
        }
    }

    /** Pure immutable snapshot search: no player, registry or world access on the worker. */
    static RecipeTreePlanner.Result solvePrepared(Prepared prepared,
            Map<CraftResource,ResourceLocation> recipeOverrides,Map<String,CraftResource> ingredientOverrides,
            Map<String,ResourceLocation> occurrenceRecipeOverrides,Map<String,CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources,boolean fixed,boolean partial,int visibleDepth,Set<CraftResource> expandedResources) {
        return solvePrepared(prepared,recipeOverrides,ingredientOverrides,occurrenceRecipeOverrides,occurrenceIngredientOverrides,
                prunedResources,fixed,partial,visibleDepth,expandedResources,false);
    }
    static RecipeTreePlanner.Result solvePrepared(Prepared prepared,
            Map<CraftResource,ResourceLocation> recipeOverrides,Map<String,CraftResource> ingredientOverrides,
            Map<String,ResourceLocation> occurrenceRecipeOverrides,Map<String,CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources,boolean fixed,boolean partial,int visibleDepth,Set<CraftResource> expandedResources,boolean manual) {
        return solvePrepared(prepared,recipeOverrides,ingredientOverrides,occurrenceRecipeOverrides,occurrenceIngredientOverrides,
                prunedResources,fixed,partial,visibleDepth,expandedResources,manual,true);
    }
    static RecipeTreePlanner.Result solvePrepared(Prepared prepared,
            Map<CraftResource,ResourceLocation> recipeOverrides,Map<String,CraftResource> ingredientOverrides,
            Map<String,ResourceLocation> occurrenceRecipeOverrides,Map<String,CraftResource> occurrenceIngredientOverrides,
            Set<CraftResource> prunedResources,boolean fixed,boolean partial,int visibleDepth,Set<CraftResource> expandedResources,
            boolean manual,boolean reserveSeeds) {
        // Only plain automatic solves are cacheable: preview, validation and manual requests carry
        // interactive context that a cached plan cannot answer.
        boolean cacheable=!partial&&!fixed&&!manual;
        String signature=cacheable?PlanCache.signature(recipeOverrides,ingredientOverrides,
                occurrenceRecipeOverrides,occurrenceIngredientOverrides,prunedResources,
                prepared.ignoreComponents(),reserveSeeds):null;
        if(cacheable) {
            var cached=PlanCache.lookup(prepared.catalogEpoch(),prepared.target(),prepared.count(),signature,prepared.stock());
            if(cached!=null)return cached;
        }
        // Previews expand as deep as the search can resolve. The old shallow default (depth 2, then 4)
        // marked most nodes "not solved yet", so the player had to expand them one at a time; the depth
        // cap now only guards against pathological depth, while the search budget and the segmented
        // payload keep the response bounded.
        int previewDepth=partial?Math.max(visibleDepth,FULL_PREVIEW_DEPTH):visibleDepth;
        var options=partial?RecipeTreePlanner.Options.partial(prepared.cyclicResources(),previewDepth,expandedResources,fixed)
                :fixed?RecipeTreePlanner.Options.fixedValidation(prepared.cyclicResources()):RecipeTreePlanner.Options.automatic(prepared.cyclicResources());
        var planned=new RecipeTreePlanner(prepared.recipes(),prepared.stock(),
                ComponentRecipeSelection.choices(recipeOverrides,prepared.target(),prepared.recipes(),prepared.ignoreComponents()),ingredientOverrides,
                occurrenceRecipeOverrides,occurrenceIngredientOverrides,prunedResources,
                options.withManual(manual).withIgnoreComponents(prepared.ignoreComponents()).withSeedReservation(reserveSeeds))
                .withCombinedOptimizations(true).plan(prepared.target(),prepared.count());
        if(cacheable)PlanCache.store(prepared.catalogEpoch(),prepared.target(),prepared.count(),signature,planned,prepared.stock());
        return planned;
    }

    /** Preview depth guard: deep enough that resolved subtrees render expanded. */
    static final int FULL_PREVIEW_DEPTH=64;

    /** Registry lookup and UI/executable-step materialization remain on the server thread. */
    static Result finishPrepared(ServerPlayer player,Prepared prepared,RecipeTreePlanner.Result raw) {
        return finishPrepared(player,prepared,raw,new PreviewMemo());
    }

    // One validation slot owns this dictionary. It never contains inventory,
    // missing results, or an order. A changed catalog or registry invalidates it.
    private record Metadata(ResourceLocation executable,String family,boolean available) {}
    private record OptionKey(CraftResource item,List<String> ids) {}
    static final class PreviewMemo {
        private Object manager;
        private long epoch;
        private Map<String,ExternalRecipeSnapshot> external;
        private Map<String,Long> overrides;
        private final Map<String,Metadata> metadata=new java.util.HashMap<>();
        private final Map<ChoiceKey,RecipeChoice> choices=new java.util.HashMap<>();
        private final Map<OptionKey,List<RecipeChoice>> menus=new java.util.HashMap<>();

        void begin(ServerPlayer player,Prepared p) {
            Object current=player==null?null:player.server.getRecipeManager();
            if(manager!=current || epoch!=p.catalogEpoch() || !p.externalById().equals(external)
                    || !p.amountOverrides().equals(overrides) || choices.size()>16384 || menus.size()>8192) {
                metadata.clear();choices.clear();menus.clear();
                manager=current;epoch=p.catalogEpoch();external=p.externalById();overrides=p.amountOverrides();
            }
        }
        Metadata resolve(ServerPlayer player,String value) {
            return metadata.computeIfAbsent(value,key->{
                var id=ResourceLocation.tryParse(key);
                var physical=id==null?null:UnifiedRecipeIndex.originalRecipeId(id);
                var holder=physical==null?null:player.server.getRecipeManager().byKey(physical).orElse(null);
                var ext=external.get(key);
                var actual=holder!=null && !UnifiedRecipeIndex.isFluidContainerRecipe(id)
                        && !id.getPath().contains("/recursivecraft_output_")?holder.id():id;
                return new Metadata(actual,holder!=null?RecipeFamilies.of(holder.value()):ext!=null?ext.family():"",
                        holder!=null || ext!=null);
            });
        }
    }

    static Result finishPrepared(ServerPlayer player,Prepared prepared,RecipeTreePlanner.Result raw,PreviewMemo memo) {
        memo.begin(player,prepared);
        List<OrderStep> steps=new ArrayList<>(raw.steps().size());
        for(var step:raw.steps()) {
            var meta=memo.resolve(player,step.recipeId());
            if(!meta.available() || step.operations()<=0)
                return Result.failure(prepared.target(),prepared.count(),"error.recursivecraft.recipe_unavailable");
            steps.add(new OrderStep(meta.executable(),meta.family(),step.output(),step.operations(),
                    step.produced()/step.operations(),step.selectedIngredients()));
        }
        List<Node> nodes=new ArrayList<>();
        int previous=memo.choices.size();
        var displayStock = prepared.ignoreComponents() ? ItemComponentMode.stock(prepared.stock()) : prepared.stock();
        flatten(player, raw.root(), -1, 0, nodes,
                prepared.externalById(), prepared.amountOverrides(),memo,new java.util.HashMap<>(), prepared.manual(),
                resource -> prepared.ignoreComponents() && resource.variant().isEmpty()
                        ? displayStock.getOrDefault(ItemComponentMode.key(resource),0L)
                        : prepared.stock().getOrDefault(resource,0L));
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC preview target={} nodes={} steps={} newOptions={} distinctMenus={}",
                prepared.target(),nodes.size(),steps.size(),memo.choices.size()-previous,memo.menus.size());
        boolean craftable = raw.successful() && raw.complete() && raw.missing().isEmpty();
        String error = !raw.complete() ? (raw.stopReason().equals("manual_recipe_required") ? "error.recursivecraft.plan_manual_recipe_required"
                : raw.stopReason().equals("stalled") ? "error.recursivecraft.plan_stalled"
                : "error.recursivecraft.plan_incomplete")
                : !raw.successful() ? "error.recursivecraft.cyclic_recipe"
                : raw.missing().isEmpty() ? "" : "error.recursivecraft.missing_materials";
        int pendingNodes = (int) nodes.stream().filter(Node::deferred).count();
        if (steps.stream().anyMatch(step -> step.family().equals(LightningGeneration.FAMILY))
                && !prepared.lightningError().isEmpty()) {
            craftable = false;
            error = prepared.lightningError();
        }
        return new Result(prepared.target(), prepared.count(), craftable, raw.complete(), pendingNodes,
                error, raw.missing(), steps, nodes,raw.seedReserves());
    }

    record Prepared(
            GlobalPos anchor,
            CraftResource target,
            long count,
            List<RecipeSpec<CraftResource>> recipes,
            Map<String, ExternalRecipeSnapshot> externalById,
            Set<CraftResource> cyclicResources,
            long catalogEpoch,
            Map<CraftResource, Long> stock,
            long stockRevision,
            Map<String, Long> amountOverrides,
            String lightningError,
            String error,
            boolean manual, boolean ignoreComponents) {
        Prepared {
            recipes = List.copyOf(recipes);
            externalById = Map.copyOf(externalById);
            cyclicResources = Set.copyOf(cyclicResources);
            stock = Map.copyOf(stock);
            amountOverrides = Map.copyOf(amountOverrides);
        }

        static Prepared failure(
                GlobalPos anchor, CraftResource target, long count,
                Map<String, Long> amountOverrides, String error) {
            return new Prepared(anchor, target, count, List.of(), Map.of(), Set.of(),
                    0, Map.of(), 0, amountOverrides, "", error, false, false);
        }
    }

    private record ChoiceKey(CraftResource resource,String recipe){}
    private static void flatten(
            ServerPlayer player, RecipeTreePlanner.Node raw, int parent, int depth, List<Node> result,
            Map<String, ExternalRecipeSnapshot> externalById, Map<String, Long> amountOverrides,
            PreviewMemo memo, Map<List<CraftResource>,List<CraftResource>> ordered, boolean manual, java.util.function.ToLongFunction<CraftResource> stockAmount) {
        int id = result.size();
        List<RecipeChoice> recipes=raw.recipeOptions().isEmpty()?List.of():memo.menus.computeIfAbsent(
                new OptionKey(raw.item(),raw.recipeOptions()),menu->menu.ids().stream().limit(64).map(value -> memo.choices.computeIfAbsent(new ChoiceKey(raw.item(),value),ignored -> {
            ResourceLocation recipeId = ResourceLocation.tryParse(value);
            ResourceLocation physicalId = UnifiedRecipeIndex.originalRecipeId(recipeId);
            RecipeHolder<?> holder = physicalId == null
                    ? null : player.server.getRecipeManager().byKey(physicalId).orElse(null);
            ExternalRecipeSnapshot external = externalById.get(value);
            RecipeSpec<CraftResource> spec = holder != null
                    ? UnifiedRecipeIndex.specFor(holder, player.registryAccess(), raw.item(), recipeId)
                    : external == null ? null : external.toSpec();
            spec = RecipeAmountOverrides.apply(spec, amountOverrides);
            String family = holder != null ? RecipeFamilies.of(holder.value())
                    : external == null ? "" : external.family();
            if (spec == null) return new RecipeChoice(
                    value, family, List.of(), List.of(), 1, List.of());
            List<CraftResource> inputs = spec.ingredients().stream()
                    .map(RecipeSpec.IngredientSpec::alternatives)
                    .filter(values -> !values.isEmpty())
                    .map(List::getFirst)
                    .limit(18).toList();
            List<Long> inputAmounts = spec.ingredients().stream()
                    .map(RecipeSpec.IngredientSpec::amount).limit(18).toList();
            int outputCount = (int) Math.min(Integer.MAX_VALUE, Math.max(1, spec.outputCount()));
            return new RecipeChoice(value, family, inputs, inputAmounts, outputCount,
                    spec.byproducts());
        })).toList());
        String selectedFamily=raw.recipeId().isBlank()?"":memo.resolve(player,raw.recipeId()).family();
        // Ranking is strictly per publication: even an unchanged network
        // revision must not leak an earlier amount or component mode.
        var alternatives=raw.alternatives().size()<2?raw.alternatives():
                ordered.computeIfAbsent(raw.alternatives(),xs->xs.stream()
                        .sorted(java.util.Comparator.comparingLong(stockAmount).reversed()).limit(128).toList());
        result.add(new Node(
                id, parent, depth, raw.item(), raw.required(), raw.available(), raw.stockUsed(), raw.missing(),
                raw.operations(), raw.outputPerCraft(), raw.recipeId(), selectedFamily, raw.ingredientKey(),
                alternatives, recipes,
                raw.cycle(), raw.pruned(), raw.deferred()));
        if (!manual && result.size() >= AUTO_TREE_NODE_LIMIT) return;
        for (RecipeTreePlanner.Node child : raw.children()) {
            if (!manual && result.size() >= AUTO_TREE_NODE_LIMIT) break;
            flatten(player, child, id, depth + 1, result, externalById, amountOverrides,memo,ordered,manual,stockAmount);
        }
    }

    record Result(
            CraftResource target,
            long count,
            boolean craftable,
            boolean complete,
            int pendingNodes,
            String error,
            Map<CraftResource, Long> missing,
            List<OrderStep> steps,
            List<Node> nodes,Map<CraftResource,Long> seedReserves) {
        Result(CraftResource target,long count,boolean craftable,boolean complete,int pendingNodes,String error,
                Map<CraftResource,Long> missing,List<OrderStep> steps,List<Node> nodes) {
            this(target,count,craftable,complete,pendingNodes,error,missing,steps,nodes,Map.of());
        }
        Result {
            seedReserves=Map.copyOf(seedReserves);
            missing = Map.copyOf(missing);
            steps = List.copyOf(steps);
            nodes = List.copyOf(nodes);
        }

        static Result failure(CraftResource target, long count, String error) {
            if (target == null) target = CraftResource.parse("minecraft:air");
            return new Result(target, count, false, true, 0, error, Map.of(), List.of(), List.of());
        }
    }

    record Node(
            int id,
            int parent,
            int depth,
            CraftResource item,
            long required,
            long available,
            long stockUsed,
            long missing,
            long operations,
            long outputPerCraft,
            String recipe,
            String family,
            String ingredientKey,
            List<CraftResource> alternatives,
            List<RecipeChoice> recipes,
            boolean cycle,
            boolean pruned,
            boolean deferred) {
    }

    record RecipeChoice(
            String recipe, String family, List<CraftResource> inputs, List<Long> inputAmounts,
            int outputCount, List<RecipeSpec.OutputSpec<CraftResource>> byproducts) {
        RecipeChoice {
            inputs = List.copyOf(inputs);
            inputAmounts = List.copyOf(inputAmounts);
            byproducts = List.copyOf(byproducts);
        }
    }
}
