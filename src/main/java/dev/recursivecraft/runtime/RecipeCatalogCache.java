package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.content.VillagerTradeStationBlockEntity;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.planner.TargetRecipeSlicer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeManager;

/**
 * Resident, reload-safe recipe catalog. RecipeManager identity is the reload
 * boundary, so old catalogs are reclaimed automatically after a datapack reload.
 */
final class RecipeCatalogCache {
    private static final int MAX_SLICE_RECIPES = dev.recursivecraft.planner.PlanningGraphLimits.MAX_RECIPES;
    private static final Map<RecipeManager, Map<FamilyKey, Catalog>> CATALOGS = new WeakHashMap<>();

    private RecipeCatalogCache() {
    }

    static void invalidate(RecipeManager manager) {
        synchronized(CATALOGS){CATALOGS.remove(manager);}
    }

    static Prepared prepare(
            ServerPlayer player, GlobalPos anchor, CraftResource target,
            Map<String, Long> amountOverrides, Set<CraftResource> stockedResources,
            Set<CraftResource> preferredResources) {
        return prepare(player,anchor,target,amountOverrides,stockedResources,preferredResources,Map.of(),false);
    }
    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,
            Map<String,Long> amountOverrides,Set<CraftResource> stockedResources,Set<CraftResource> preferredResources,
            Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual) {
        return prepare(player,anchor,target,amountOverrides,stockedResources,preferredResources,choices,manual,false);
    }
    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,
            Map<String,Long> amountOverrides,Set<CraftResource> stockedResources,Set<CraftResource> preferredResources,
            Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual,boolean ignoreComponents) {
        return prepare(player,anchor,target,amountOverrides,stockedResources,preferredResources,choices,
                manual,ignoreComponents,new RequestMemo());
    }

    // The opaque catalog token changes on reload, family, ritual or component-mode changes.
    // Never cache permissions, stock quantities, discounts or live ritual state.
    record Closure(Object token, CraftResource target, List<ExternalRecipeSnapshot> external,
                   Map<CraftResource,String> selected, boolean manual, boolean conversions) {
        Closure {
            external = List.copyOf(external);
            selected = Map.copyOf(selected);
        }
    }
    static final class RequestMemo {
        final dev.recursivecraft.content.TradePlanningIndex trades = new dev.recursivecraft.content.TradePlanningIndex();
        private Closure previous;
        private Set<CraftResource> kinds;
        private Map<String,Long> amounts;
        private Prepared prepared;
        private Closure conversionKey;
        private List<ExternalRecipeSnapshot> conversions;

        Prepared structure(Closure key, Set<CraftResource> items, Map<String,Long> overrides,
                           java.util.function.Supplier<Prepared> compute) {
            if (key.equals(previous) && kinds.equals(items) && amounts.equals(overrides)) return prepared;
            var next = compute.get();
            kinds = Set.copyOf(items);
            amounts = Map.copyOf(overrides);
            previous = key;
            prepared = next;
            return next;
        }

        List<ExternalRecipeSnapshot> conversions(Closure key,
                java.util.function.Supplier<List<ExternalRecipeSnapshot>> compute) {
            // Chisel discovery uses the unexpanded slice: independent of AE counts and overrides.
            if (!key.equals(conversionKey)) {
                conversions = List.copyOf(compute.get());
                conversionKey = key;
            }
            return conversions;
        }
    }

    static Prepared prepare(ServerPlayer player,GlobalPos anchor,CraftResource target,
            Map<String,Long> amountOverrides,Set<CraftResource> stockedResources,Set<CraftResource> preferredResources,
            Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual,boolean ignoreComponents,
            RequestMemo memo) {
        var phases=new dev.recursivecraft.planner.PlanningPhaseTimings();
        try { return prepareComplete(player,anchor,target,amountOverrides,stockedResources,preferredResources,choices,manual,ignoreComponents,phases,memo); }
        catch(TargetRecipeSlicer.SliceLimitException limit) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning closure rejected target={} mode={} reason={}",
                    target.wire(), manual ? "manual" : "auto", limit.getMessage());
            return Prepared.failure("error.recursivecraft.plan_too_complex");
        }
        finally {
            phases.mark("remaining");
            dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Planning catalog target={} phaseMs={}",target.wire(),phases.milliseconds());
        }
    }

    static Set<String> baseFamilies(net.minecraft.server.MinecraftServer server) {
        Set<String> families=new LinkedHashSet<>();families.add("crafting");
        if(net.neoforged.fml.ModList.get().isLoaded("productivebees"))families.add("productivebees:bee_conversion");
        families.addAll(dev.recursivecraft.minecraft.WorldInteractionRecipes.families(server));
        families.add("smithing");families.add("stonecutting");
        if(net.neoforged.fml.ModList.get().isLoaded("occultism"))families.add(dev.recursivecraft.content.PentaclePackageRecipe.FAMILY);
        return families;
    }

    private static Prepared prepareComplete(ServerPlayer player,GlobalPos anchor,CraftResource target,
            Map<String,Long> amountOverrides,Set<CraftResource> stockedResources,Set<CraftResource> preferredResources,
            Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual,
            boolean ignoreComponents,
            dev.recursivecraft.planner.PlanningPhaseTimings phases, RequestMemo memo) {
        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        Set<String> families = baseFamilies(player.server);
        // Resolve live bindings once. machineFor() rescans every bound chunk for
        // each family, making a large network quadratic at every preview/submit.
        List<dev.recursivecraft.data.MachineBinding> activeBindings =
                BindingService.activeBindings(player.server, data, anchor);
        activeBindings.forEach(binding -> families.addAll(binding.recipeFamilies()));
        phases.mark("bindings");
        // A real selected datapack recipe may be absent solely because no bound
        // machine exposes its family. Do not misreport it as a deleted recipe.
        var selectedRoot=choices.get(target);
        if(selectedRoot!=null) {
            var original=dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(selectedRoot);
            var holder=original==null?null:player.server.getRecipeManager().byKey(original).orElse(null);
            if(holder!=null && !families.contains(dev.recursivecraft.minecraft.RecipeFamilies.of(holder.value()))
                    && BindingService.externalRecipeFor(player.server,data,anchor,selectedRoot,target)==null)
                return Prepared.failure("error.recursivecraft.plan_machine_unavailable");
        }
        RecipeIndexWarmupService.requestFamilies(player,families);
        if(!RecipeIndexWarmupService.ready(player.server,families))return Prepared.failure(RecipeIndexWarmupService.INDEXING_ERROR);
        Set<String> rituals = BindingService.availableRituals(player, activeBindings);
        phases.mark("readinessAndRituals");
        FamilyKey familyKey = new FamilyKey(families.stream().sorted().toList(), rituals, ignoreComponents);
        Catalog catalog;
        synchronized (CATALOGS) {
            catalog = CATALOGS.computeIfAbsent(player.server.getRecipeManager(), ignored -> new HashMap<>())
                    .computeIfAbsent(familyKey, ignored -> build(player, families, rituals, ignoreComponents));
        }
        phases.mark("nativeCatalog");

        Map<String, ExternalRecipeSnapshot> externalById = new LinkedHashMap<>();
        var virtualUpgrade = UpgradePlanning.snapshot(UpgradePlanning.upgrade(target));
        if (virtualUpgrade != null) externalById.put(virtualUpgrade.id().toString(), virtualUpgrade);
        var mimeticTarget = MimeticUpgradePlanning.upgrade(target);
        var mimeticUpgrade = mimeticTarget == null ? null : MimeticUpgradePlanning.planningSnapshot(player,mimeticTarget);
        if (mimeticUpgrade != null) externalById.put(mimeticUpgrade.id().toString(), mimeticUpgrade);
        var jeiSelection = JeiSelectionPlanning.snapshot(player, target);
        if (jeiSelection != null) externalById.put(jeiSelection.id().toString(), jeiSelection);
        if (jeiSelection != null || mimeticTarget != null) {
            for (var upgrade : dev.recursivecraft.content.MimeticToolData.Upgrade.values()) {
                if (!MimeticUpgradePlanning.plannable(player,anchor,upgrade)) continue;
                var recipe=MimeticUpgradePlanning.planningSnapshot(player,upgrade);
                if(recipe!=null) externalById.put(recipe.id().toString(),recipe);
            }
            if (jeiSelection != null) for(var upgrade : dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.values()) {
                if(!UpgradePlanning.eligible(player,anchor,upgrade)) continue;
                var recipe=UpgradePlanning.snapshot(upgrade);
                if(recipe!=null) externalById.put(recipe.id().toString(),recipe);
            }
        }
        for (ExternalRecipeSnapshot external : BindingService.externalRecipesFor(player.server, activeBindings)) {
            externalById.putIfAbsent(external.id().toString(), external);
        }
        phases.mark("externalRecipes");
        for (ExternalRecipeSnapshot trade : VillagerTradeStationBlockEntity.planningRecipes(player, anchor, memo.trades)) {
            externalById.put(trade.id().toString(), trade);
        }
        phases.mark("liveTrades");
        boolean conversions = ChiselAutomation.unlocked(player, anchor);
        phases.mark("liveConversions");
        // Only relaxed component matching needs membership checks. Do not copy the entire pack.
        Set<CraftResource> exactOutputs = ignoreComponents
                ? com.google.common.collect.Sets.union(catalog.byOutput.keySet(),
                    externalById.values().stream().map(ExternalRecipeSnapshot::output).collect(java.util.stream.Collectors.toSet()))
                : Set.of();
        CraftResource effectiveTarget = ComponentRecipeSelection.goal(target, exactOutputs, ignoreComponents);
        if (ignoreComponents)
            externalById.replaceAll((id, recipe) -> ComponentRecipeSelection.goals(recipe, exactOutputs, true));
        if (!effectiveTarget.equals(target) && choices.containsKey(target)) {
            var remapped = new HashMap<>(choices);
            remapped.putIfAbsent(effectiveTarget, choices.get(target));
            choices = Map.copyOf(remapped);
        }
        final var effectiveChoices = choices;
        var selected = new HashMap<CraftResource, String>();
        choices.forEach((resource, id) -> selected.put(resource, id.toString()));
        Set<CraftResource> componentKinds = stockedResources.stream()
                .filter(resource -> resource.kind() == CraftResource.Kind.ITEM)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        var closure = new Closure(catalog.token, effectiveTarget, List.copyOf(externalById.values()),
                selected, manual, conversions);
        // Instrument the inner miss, not the surrounding live state refresh.
        long structureStart=System.nanoTime();
        Prepared structure = memo.structure(closure, componentKinds, amountOverrides, () ->
                catalog.preparedStructures.get(effectiveTarget, externalById, selected, amountOverrides,
                    manual, conversions, componentKinds, () -> prepareStructure(player, catalog, effectiveTarget,
                        amountOverrides, stockedResources, effectiveChoices, manual, conversions,
                        new LinkedHashMap<>(externalById), memo, closure)));
        phases.mark("targetStructure");
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC structure target={} lookupMs={} rows={}",
                target.wire(),(System.nanoTime()-structureStart)/1e6,structure.recipes().size());
        // Ritual rings and altar centers are live world state; they must bypass the structural memo.
        var liveRecipes = LightningRitualExecutor.planning(player, anchor, structure.recipes());
        phases.mark("liveLightning");
        if (liveRecipes.equals(structure.recipes())) return structure.withTarget(effectiveTarget);
        return new Prepared(liveRecipes, structure.externalById(), RecipeGraphScc.cyclicResources(liveRecipes), structure.epoch()).withTarget(effectiveTarget);
    }

    private static Prepared prepareStructure(ServerPlayer player, Catalog catalog, CraftResource target,
            Map<String, Long> amountOverrides, Set<CraftResource> stockedResources,
            Map<CraftResource, net.minecraft.resources.ResourceLocation> choices, boolean manual,
            boolean conversions, Map<String, ExternalRecipeSnapshot> externalById, RequestMemo memo, Closure closure) {
        if (conversions) {
            var discovered = memo.conversions(closure, () -> {
                // A pack can have thousands of decorative variants. Discover only
                // the conversions reachable from this target's current recipe slice.
                Map<CraftResource, List<RecipeSpec<CraftResource>>> withoutChisel = new HashMap<>();
                externalById.values().stream().map(ExternalRecipeSnapshot::toSpec).forEach(recipe ->
                        withoutChisel.computeIfAbsent(recipe.output(), ignored -> new ArrayList<>()).add(recipe));
                List<RecipeSpec<CraftResource>> baseline = catalog.sliceRecipes(withoutChisel,target,choices,manual);
                Set<CraftResource> reachable = new HashSet<>();
                reachable.add(target);
                baseline.forEach(recipe -> {
                    reachable.add(recipe.output());
                    recipe.ingredients().forEach(ingredient -> reachable.addAll(ingredient.alternatives()));
                });
                return ChiselAutomation.recipesForOutputs(player.server, reachable);
            });
            for (var conversion : discovered)
                externalById.putIfAbsent(conversion.id().toString(), conversion);
        }
        if (externalById.isEmpty()) {
            var nativeRecipes=catalog.sliceExpanded(player,Map.of(),target,choices,manual,stockedResources);
            Slice nativeSlice = new Slice(nativeRecipes,RecipeGraphScc.cyclicResources(nativeRecipes));
            List<RecipeSpec<CraftResource>> recipes = physicalDependencies(player,
                    applyAmounts(nativeSlice.recipes(), amountOverrides), target);
            if (!recipes.equals(nativeSlice.recipes()))
                recipes = dev.recursivecraft.minecraft.ComponentIngredientSupport.expand(recipes,player.server.getRecipeManager(),player.registryAccess(),stockedResources);
            return new Prepared(recipes, externalById,
                    recipes.equals(nativeSlice.recipes()) ? nativeSlice.cyclicResources()
                            : RecipeGraphScc.cyclicResources(recipes), combineEpoch(catalog.epoch, amountOverrides.hashCode()));
        }

        Map<CraftResource, List<RecipeSpec<CraftResource>>> externalByOutput = new HashMap<>();
        externalById.values().stream().map(ExternalRecipeSnapshot::toSpec).forEach(recipe ->
                externalByOutput.computeIfAbsent(recipe.output(), ignored -> new ArrayList<>()).add(recipe));
        long sliceStart=System.nanoTime();
        List<RecipeSpec<CraftResource>> combined = catalog.sliceExpanded(player,externalByOutput,target,choices,manual,stockedResources);
        long sliceEnd=System.nanoTime();
        List<RecipeSpec<CraftResource>> recipes = physicalDependencies(player, applyAmounts(combined, amountOverrides), target);
        if (!recipes.equals(combined))
            recipes = dev.recursivecraft.minecraft.ComponentIngredientSupport.expand(recipes,player.server.getRecipeManager(),player.registryAccess(),stockedResources);
        long externalHash = externalById.values().stream()
                .sorted(Comparator.comparing(value -> value.id().toString()))
                .mapToLong(Object::hashCode).reduce(1L, (left, right) -> 31L * left + right);
        long sccStart=System.nanoTime();
        var cyclic=RecipeGraphScc.cyclicResources(recipes);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC structure miss target={} sliceMs={} dependenciesMs={} sccMs={}",
                target.wire(),(sliceEnd-sliceStart)/1e6,(sccStart-sliceEnd)/1e6,(System.nanoTime()-sccStart)/1e6);
        return new Prepared(recipes, Map.copyOf(externalById), cyclic,
                combineEpoch(catalog.epoch, externalHash, amountOverrides.hashCode()));
    }

    // L7. The family view alone does not include output lookups and the
    // post-ritual SCC. Keep both warmed for up to three resident networks.
    // Identity plus exact ordered rows is mandatory; never hit across reloads.
    private record NativeWarm(PersistentRecipeCatalog.Result source,List<RecipeSpec<CraftResource>> filtered,
            Catalog catalog) {}
    private static final java.util.ArrayDeque<NativeWarm> WARM=new java.util.ArrayDeque<>();
    static void clearWarm(){synchronized(WARM){WARM.clear();}}
    static void warmNative(PersistentRecipeCatalog.Result persisted,Set<String> ritualIds) {
        var filtered=ritualIds.isEmpty()?persisted.recipes():persisted.recipes().stream()
                .filter(row->!ritualIds.contains(row.id())).toList();
        var cycles=filtered.size()==persisted.recipes().size()?persisted.cycles():RecipeGraphScc.cyclicResources(filtered);
        var catalog=new Catalog(filtered,cycles,combineEpoch(persisted.epoch(),Set.of().hashCode(),0),false);
        if(Thread.currentThread().isInterrupted())return;
        synchronized(WARM) {
            WARM.addFirst(new NativeWarm(persisted,filtered,catalog));
            while(WARM.size()>3)WARM.removeLast();
        }
    }
    private static Catalog takeWarm(PersistentRecipeCatalog.Result persisted,List<RecipeSpec<CraftResource>> filtered) {
        synchronized(WARM) {
            var it=WARM.iterator();
            while(it.hasNext()) {
                var candidate=it.next();
                if(candidate.source()==persisted && candidate.filtered().equals(filtered)){
                    it.remove();return candidate.catalog();
                }
            }
            return null;
        }
    }
    private static Catalog build(ServerPlayer player, Set<String> families, Set<String> rituals, boolean ignoreComponents) {
        PersistentRecipeCatalog.Result persisted = PersistentRecipeCatalog.loadOrBuild(
                player.server, player.server.getRecipeManager(), player.registryAccess(), families);
        var filtered = persisted.recipes().stream()
                .filter(recipe -> BindingService.recipeAllowed(player.server, recipe.id(), rituals)).toList();
        var warm=takeWarm(persisted,filtered);
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("RC native catalog warmed={} families={} rituals={} rows={}",
                warm!=null,families.size(),rituals.size(),filtered.size());
        if(warm!=null)return new Catalog(warm,combineEpoch(persisted.epoch(),rituals.hashCode(),ignoreComponents?1:0),ignoreComponents);
        return new Catalog(filtered, filtered.size() == persisted.recipes().size()
                ? persisted.cycles() : RecipeGraphScc.cyclicResources(filtered),
                combineEpoch(persisted.epoch(), rituals.hashCode(), ignoreComponents ? 1 : 0), ignoreComponents);
    }

    private static List<RecipeSpec<CraftResource>> physicalDependencies(ServerPlayer player,
            List<RecipeSpec<CraftResource>> recipes, CraftResource target) {
        if (!net.neoforged.fml.ModList.get().isLoaded("occultism")) return recipes;
        boolean packs = recipes.stream().anyMatch(recipe -> recipe.output().kind() == CraftResource.Kind.ITEM
                && net.minecraft.core.registries.BuiltInRegistries.ITEM.get(recipe.output().id()) instanceof dev.recursivecraft.content.PentaclePackageItem);
        return recipes.stream().filter(recipe -> {
            if (packs && PentacleBlueprint.isChalk(recipe.output())) return false;
            if (recipe.output().equals(target) || recipe.output().kind() != CraftResource.Kind.ITEM
                    || !(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(recipe.output().id())
                            instanceof net.minecraft.world.item.SpawnEggItem)) return true;
            var id = net.minecraft.resources.ResourceLocation.tryParse(recipe.id());
            var holder = id == null ? null : player.server.getRecipeManager().byKey(
                    dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(id)).orElse(null);
            // A summon may be requested as the root task, but cannot supply a physical egg ingredient.
            return !OccultismRitualOutcomes.entityRecipe(holder, player.registryAccess());
        }).toList();
    }

    private static List<RecipeSpec<CraftResource>> applyAmounts(
            List<RecipeSpec<CraftResource>> recipes, Map<String, Long> amounts) {
        return amounts.isEmpty() ? recipes
                : recipes.stream().map(recipe -> RecipeAmountOverrides.apply(recipe, amounts)).toList();
    }

    private static List<RecipeSpec<CraftResource>> sliceCombined(
            Map<CraftResource, List<RecipeSpec<CraftResource>>> nativeByOutput,
            Map<CraftResource, List<RecipeSpec<CraftResource>>> externalByOutput,
            CraftResource target, Set<CraftResource> stockedResources,
            Set<CraftResource> preferredResources) {
        return TargetRecipeSlicer.completeSlice(
                nativeByOutput, externalByOutput, target, stockedResources, preferredResources, MAX_SLICE_RECIPES);
    }

    private static long combineEpoch(long... values) {
        long result = 0xcbf29ce484222325L;
        for (long value : values) result = (result ^ value) * 0x100000001b3L;
        return result;
    }

    record Prepared(
            List<RecipeSpec<CraftResource>> recipes,
            Map<String, ExternalRecipeSnapshot> externalById,
            Set<CraftResource> cyclicResources,
            long epoch,
            String error, CraftResource effectiveTarget) {
        Prepared(List<RecipeSpec<CraftResource>> recipes, Map<String, ExternalRecipeSnapshot> externalById,
                Set<CraftResource> cyclicResources, long epoch, String error) {
            this(recipes,externalById,cyclicResources,epoch,error,null);
        }
        Prepared withTarget(CraftResource target) {
            return new Prepared(recipes,externalById,cyclicResources,epoch,error,target);
        }
        Prepared {
            recipes = List.copyOf(recipes);
            externalById = Map.copyOf(externalById);
            cyclicResources = Set.copyOf(cyclicResources);
            error = error == null ? "" : error;
        }

        private Prepared(
                List<RecipeSpec<CraftResource>> recipes,
                Map<String, ExternalRecipeSnapshot> externalById,
                Set<CraftResource> cyclicResources,
                long epoch) {
            this(recipes, externalById, cyclicResources, epoch, "");
        }

        static Prepared failure(String error) {
            return new Prepared(List.of(), Map.of(), Set.of(), 0L, error);
        }
    }

    private record FamilyKey(List<String> values, Set<String> rituals, boolean ignoreComponents) {
        private FamilyKey {
            values = List.copyOf(values);
        }
    }

    private static final class Catalog {
        private final Object token = new Object();
        private final boolean ignoreComponents;
        private final Map<CraftResource, List<RecipeSpec<CraftResource>>> byOutput;
        private final Map<net.minecraft.resources.ResourceLocation,List<CraftResource>> outputsByItem;
        private final Set<CraftResource> cyclicResources;
        private final long epoch;
        private final dev.recursivecraft.planner.PreparedRecipeStructureCache<CraftResource, ExternalRecipeSnapshot, Prepared>
                preparedStructures = new dev.recursivecraft.planner.PreparedRecipeStructureCache<>(12);
        private final dev.recursivecraft.planner.ExpandedRecipeSliceCache<CraftResource> expandedSlices =
                new dev.recursivecraft.planner.ExpandedRecipeSliceCache<>();
        private record SliceKey(CraftResource target, Map<CraftResource,List<RecipeSpec<CraftResource>>> external,
                Map<CraftResource,String> choices,boolean manual) {}
        private final dev.recursivecraft.planner.StructuralMemo<SliceKey,List<RecipeSpec<CraftResource>>> slices=
                new dev.recursivecraft.planner.StructuralMemo<>(4);

        private List<RecipeSpec<CraftResource>> sliceRecipes(Map<CraftResource,List<RecipeSpec<CraftResource>>> external,CraftResource target) {
            return sliceRecipes(external,target,Map.of(),false);
        }
        private List<RecipeSpec<CraftResource>> sliceRecipes(Map<CraftResource,List<RecipeSpec<CraftResource>>> external,CraftResource target,
                Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual) {
            Map<CraftResource,List<RecipeSpec<CraftResource>>> merged=new HashMap<>(byOutput);
            external.forEach((k,v)-> {var combined=new ArrayList<>(merged.getOrDefault(k,List.of()));combined.addAll(v);merged.put(k,combined);});
            var rebound=RecipeTreePlanner.resolveReboundPreferences(choices,merged);
            Map<CraftResource,String> selected=new HashMap<>();
            rebound.forEach((k,v)->selected.put(k,v.toString()));
            Map<CraftResource,List<RecipeSpec<CraftResource>>> immutable=new HashMap<>();
            external.forEach((key,value)->immutable.put(key,List.copyOf(value)));
            var key=new SliceKey(target,Map.copyOf(immutable),Map.copyOf(selected),manual);
            // Complete closure is independent of inventory quantities and preference ordering.
            return slices.get(key,()->TargetRecipeSlicer.selectedSlice(ComponentRecipeSelection.index(merged,ignoreComponents),Map.of(),target,key.choices(),key.manual(),MAX_SLICE_RECIPES));
        }

        private List<RecipeSpec<CraftResource>> sliceExpanded(ServerPlayer player,
                Map<CraftResource,List<RecipeSpec<CraftResource>>> external,CraftResource target,
                Map<CraftResource,net.minecraft.resources.ResourceLocation> choices,boolean manual,
                Set<CraftResource> stock) {
            // Rebinding only reads saved outputs. Avoid materializing a complete merged pack.
            var merged=new HashMap<CraftResource,List<RecipeSpec<CraftResource>>>();
            for (var key : choices.keySet()) {
                var recipes=new ArrayList<>(byOutput.getOrDefault(key,List.of()));
                recipes.addAll(external.getOrDefault(key,List.of()));
                merged.put(key,recipes);
            }
            var selected=new HashMap<CraftResource,String>();
            RecipeTreePlanner.resolveReboundPreferences(choices,merged).forEach((key,id)->selected.put(key,id.toString()));
            Set<CraftResource> itemStock = stock.stream().filter(resource -> resource.kind() == CraftResource.Kind.ITEM)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            return expandedSlices.get(target, external, selected, manual, itemStock, () -> {
                var candidates=new HashMap<net.minecraft.resources.ResourceLocation,Set<CraftResource>>();
                // Build only the overlay. Native variants are already indexed in outputsByItem.
                for(var resource:external.keySet())if(resource.kind()==CraftResource.Kind.ITEM)
                    candidates.computeIfAbsent(resource.id(),ignored->new LinkedHashSet<>()).add(resource);
                for(var resource:stock)if(resource.kind()==CraftResource.Kind.ITEM)
                    candidates.computeIfAbsent(resource.id(),ignored->new LinkedHashSet<>()).add(resource);
                // Re-evaluate only newly exposed or changed rows on the next
                // closure pass. Scope strictly to this expansion invocation.
                var stable=java.util.Collections.newSetFromMap(
                        new java.util.IdentityHashMap<RecipeSpec<CraftResource>,Boolean>());
                return TargetRecipeSlicer.selectedSliceExpanded(byOutput,external,target,selected,manual,MAX_SLICE_RECIPES,
                        recipes->{
                            var ids=new HashSet<net.minecraft.resources.ResourceLocation>();
                            recipes.forEach(recipe->recipe.ingredients().forEach(input->input.alternatives().forEach(resource->{
                                if(resource.kind()==CraftResource.Kind.ITEM)ids.add(resource.id());
                            })));
                            var relevant=new ArrayList<CraftResource>();
                            for (var id : ids) {
                                var nativeItems = outputsByItem.getOrDefault(id, List.of());
                                var extra = candidates.get(id);
                                if (extra == null) relevant.addAll(nativeItems);
                                else {
                                    var variants = new LinkedHashSet<>(nativeItems);
                                    variants.addAll(extra);
                                    relevant.addAll(variants);
                                }
                            }
                            var work=stable.isEmpty()?recipes:recipes.stream().filter(r->!stable.contains(r)).toList();
                            if(work.isEmpty())return recipes;
                            var expanded=dev.recursivecraft.minecraft.ComponentIngredientSupport.expand(work,
                                    player.server.getRecipeManager(),player.registryAccess(),relevant);
                            List<RecipeSpec<CraftResource>> result=expanded;
                            if(work!=recipes) {
                                var updated=new ArrayList<>(recipes);
                                int pos=0;
                                for(int i=0;i<recipes.size();i++)if(!stable.contains(recipes.get(i)))
                                    updated.set(i,expanded.get(pos++));
                                result=updated;
                            }
                            for(int i=0;i<work.size();i++)if(work.get(i)==expanded.get(i)
                                    && work.get(i).ingredients().stream().allMatch(slot->slot.alternatives().stream()
                                        .allMatch(x->x.kind()==CraftResource.Kind.ITEM)))stable.add(work.get(i));
                            return result;
                        }, exact -> ComponentRecipeSelection.index(exact,ignoreComponents),!ignoreComponents);
            });
        }

        // Share immutable lookup maps only. Live modes never share memo tables.
        private Catalog(Catalog base,long epoch,boolean relaxed) {
            this.byOutput=base.byOutput;this.outputsByItem=base.outputsByItem;
            this.cyclicResources=base.cyclicResources;this.epoch=epoch;this.ignoreComponents=relaxed;
        }
        private Catalog(List<RecipeSpec<CraftResource>> recipes, Set<CraftResource> cyclicResources, long epoch, boolean ignoreComponents) {
            this.ignoreComponents = ignoreComponents;
            Map<CraftResource, List<RecipeSpec<CraftResource>>> mutable = new HashMap<>();
            for (RecipeSpec<CraftResource> recipe : recipes) {
                mutable.computeIfAbsent(recipe.output(), ignored -> new ArrayList<>()).add(recipe);
            }
            mutable.replaceAll((ignored, values) -> List.copyOf(values));
            this.byOutput = Map.copyOf(mutable);
            var outputItems=new HashMap<net.minecraft.resources.ResourceLocation,List<CraftResource>>();
            for(var resource:mutable.keySet())if(resource.kind()==CraftResource.Kind.ITEM)
                outputItems.computeIfAbsent(resource.id(),ignored->new ArrayList<>()).add(resource);
            outputItems.replaceAll((ignored,values)->List.copyOf(values));
            this.outputsByItem=Map.copyOf(outputItems);
            this.cyclicResources = cyclicResources;
            this.epoch = epoch;
        }

        private Slice slice(
                CraftResource target, Set<CraftResource> stockedResources,
                Set<CraftResource> preferredResources) {
            List<RecipeSpec<CraftResource>> recipes = sliceRecipes(Map.of(),target);
            Set<CraftResource> relevant = new HashSet<>();
            recipes.forEach(recipe -> {
                relevant.add(recipe.output());
                recipe.ingredients().forEach(ingredient -> relevant.addAll(ingredient.alternatives()));
            });
            Set<CraftResource> cycles = cyclicResources.stream().filter(relevant::contains)
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());
            return new Slice(recipes, cycles);
        }
    }

    private record Slice(List<RecipeSpec<CraftResource>> recipes, Set<CraftResource> cyclicResources) {
    }
}
