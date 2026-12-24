package dev.recursivecraft.runtime;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.blockentity.networking.ControllerBlockEntity;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.minecraft.RecipeFamilies;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.minecraft.WorldInteractionRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.fml.ModList;

public final class BindingService {
    private static final ThreadLocal<Boolean> QUIET_CHAIN=ThreadLocal.withInitial(()->false);
    private static final ThreadLocal<BlockPos> FEEDBACK_TARGET=new ThreadLocal<>();
    private static final Map<MinecraftServer, NativeIndexCache> NATIVE_RECIPE_INDICES =
            java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    private BindingService() {
    }

    /** Connected identical blocks only; the server computes the targets and
     * applies the ordinary binding validation to every member. */
    public static void handleChain(ServerPlayer player, BlockPos origin,
            Set<ResourceLocation> jeiTypes, List<ExternalRecipeSnapshot> externalRecipes,
            boolean remove) {
        var level=player.serverLevel();
        if(!level.isLoaded(origin)||player.blockPosition().distSqr(origin)>64.0){
            fail(player,"error.recursivecraft.too_far");return;
        }
        var block=level.getBlockState(origin).getBlock();
        if(level.getBlockEntity(origin)==null){handle(player,origin,jeiTypes,externalRecipes,remove);return;}
        var pending=new java.util.ArrayDeque<BlockPos>();
        var visited=new java.util.HashSet<BlockPos>();
        pending.add(origin.immutable());visited.add(origin.immutable());
        int count=0;
        try{while(!pending.isEmpty()&&count<64){
            var pos=pending.removeFirst();
            if(!level.isLoaded(pos)||!level.getBlockState(pos).is(block)
                    ||player.blockPosition().distSqr(pos)>64.0)continue;
            handle(player,pos,jeiTypes,externalRecipes,remove);count++;
            QUIET_CHAIN.set(true);
            for(var direction:net.minecraft.core.Direction.values()){
                var next=pos.relative(direction);
                if(visited.size()<384&&visited.add(next.immutable()))pending.addLast(next.immutable());
            }
        }}finally{QUIET_CHAIN.remove();}
    }

    public static void handle(
            ServerPlayer player, BlockPos clickedPosition, Set<ResourceLocation> jeiTypes,
            List<ExternalRecipeSnapshot> externalRecipes, boolean remove) {
        var previous=FEEDBACK_TARGET.get();
        FEEDBACK_TARGET.set(clickedPosition);
        try{handleInternal(player,clickedPosition,jeiTypes,externalRecipes,remove);}
        finally{if(previous==null)FEEDBACK_TARGET.remove();else FEEDBACK_TARGET.set(previous);}
    }

    private static void handleInternal(ServerPlayer player,BlockPos clickedPosition,Set<ResourceLocation> jeiTypes,
            List<ExternalRecipeSnapshot> externalRecipes,boolean remove){
        final BlockPos position = MachineIdentity.primary(player.serverLevel(), clickedPosition);
        MachineIdentity.migrate(player.server, CraftlineSavedData.get(player.server));
        if (player.blockPosition().distSqr(position) > 64.0 || !player.level().isLoaded(position)
                || !player.mayInteract(player.level(),position) || !player.serverLevel().mayInteract(player,position)) {
            fail(player, "error.recursivecraft.too_far");
            return;
        }
        ItemStack linker = heldLinker(player);
        if (linker.isEmpty()) {
            fail(player, "error.recursivecraft.linker_not_held");
            return;
        }
        BlockPos controller=dev.recursivecraft.content.LargeMachineStructure.controller(player.level(),position);
        if(player.level().getBlockEntity(controller) instanceof dev.recursivecraft.content.ConnectorBindable machine){
            if(remove)machine.unbindConnector(player);else machine.bindConnector(player,linker);
            return;
        }
        GlobalPos anchor = AeNetworkLink.read(linker).orElse(null);
        if (anchor == null) {
            fail(player, "error.recursivecraft.network_not_linked");
            return;
        }
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, linker).orElse(null);
        if (network == null) {
            fail(player, "error.recursivecraft.network_offline");
            return;
        }
        if (!AeNetworkLink.canAccess(player, network.grid())) {
            fail(player, "error.recursivecraft.network_permission");
            return;
        }

        CraftlineSavedData data = CraftlineSavedData.get(player.server);
        MachineBinding existing = bindingAt(player.server, data, anchor, player.level().dimension(), position);
        if (remove) {
            if (existing == null) {
                fail(player, "error.recursivecraft.machine_not_bound");
                return;
            }
            for (var binding : data.bindingsAt(player.level().dimension(), position))
                if (AeNetworkLink.sameNetwork(player.server, binding.networkAnchor(), anchor)) data.removeBinding(binding.id());
            if (data.bindingsAt(player.level().dimension(), position).isEmpty())
                dev.recursivecraft.mycelium.MycelialService.unbound(player.serverLevel(),position);
            PlanningSessionService.invalidateAll();
            notice(player,Component.translatable("message.recursivecraft.machine_unbound"));
            return;
        }

        ServerLevel level = player.serverLevel();
        if(VanillaStationSupport.isDefaultRecipeStation(level.getBlockState(position))){
            fail(player,"error.recursivecraft.invalid_machine");return;
        }
        if (LightningRitualExecutor.bind(player,position,anchor,existing,data)) return;

        var blockEntity = level.getBlockEntity(position);
        if ((blockEntity == null && !VanillaStationSupport.isStation(level.getBlockState(position)))
                || blockEntity instanceof IWirelessAccessPoint
                || blockEntity instanceof ControllerBlockEntity) {
            fail(player, "error.recursivecraft.invalid_machine");
            return;
        }
        if (!VanillaStationSupport.supports(level, position)) {
            fail(player, "error.recursivecraft.machine_capability");
            return;
        }
        Set<String> loadedFamilies = new LinkedHashSet<>();
        level.getRecipeManager().getOrderedRecipes()
                .forEach(holder -> loadedFamilies.add(RecipeFamilies.of(holder.value())));
        loadedFamilies.addAll(VanillaStationSupport.families(level.getBlockState(position)));
        loadedFamilies.addAll(dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.families());
        List<ExternalRecipeSnapshot> validatedExternal = validateExternalRecipes(jeiTypes, externalRecipes).stream()
                .filter(recipe -> !recipe.family().equals("touhou_little_maid:altar_recipe") && !recipe.family().equals("touhou_little_maid:altar") && !recipe.family().equals("occultism:ritual")
                        && !recipe.family().equals("occultism:spirit_fire")
                        && !java.util.Set.of("enderio:enchanting","mysticalagriculture:enchanter","mysticalagriculture:soul_extractor","mysticalagriculture:soul_extraction","actuallyadditions:laser","actuallyadditions:empowering","actuallyadditions:empower","ae2lt:lightning_strike").contains(recipe.family())).toList();
        Set<String> stationFamilies = VanillaStationSupport.families(level.getBlockState(position));
        if (!VanillaStationSupport.explicitFamilies(level.getBlockState(position)).isEmpty()||stationFamilies.stream().anyMatch(family -> family.startsWith("occultism:"))) {
            var requested = new LinkedHashSet<ResourceLocation>();
            stationFamilies.forEach(family -> requested.add(ResourceLocation.parse(
                    family.contains(":") ? family : "minecraft:" + family)));
            jeiTypes = requested;
        }
        validatedExternal.forEach(recipe -> loadedFamilies.add(recipe.family()));
        RecipeFamilies.Resolution resolved = RecipeFamilies.resolveJeiTypes(jeiTypes, loadedFamilies);
        if (resolved.isEmpty()) {
            fail(player, "error.recursivecraft.machine_recipe_type");
            return;
        }
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(level.getBlockState(position).getBlock());
        if (blockId == null) {
            fail(player, "error.recursivecraft.invalid_machine");
            return;
        }
        data.putBinding(new MachineBinding(
                existing == null ? UUID.randomUUID() : existing.id(),
                existing == null ? player.getUUID() : existing.owner(),
                existing == null ? anchor : existing.networkAnchor(),
                level.dimension(),
                position,
                blockId,
                resolved.jeiTypes(),
                resolved.families(),
                validatedExternal.stream()
                        .filter(recipe -> resolved.families().contains(recipe.family())).toList(),
                level.getGameTime()));
        dev.recursivecraft.mycelium.MycelialService.bound(level,anchor,position);
        PlanningSessionService.invalidateAll();
        if (resolved.families().contains("occultism:ritual") && ModList.get().isLoaded("occultism")) {
            int count = OccultismRitualSupport.available(player.server,
                    List.of(bindingAt(player.server, data, anchor, level.dimension(), position))).size();
            notice(player,Component.translatable(
                    "message.recursivecraft.ritual_bound", count));
            return;
        }
        long nativeCount=level.getRecipeManager().getOrderedRecipes().stream()
                .filter(holder->resolved.families().contains(RecipeFamilies.of(holder.value())))
                .mapToLong(holder->UnifiedRecipeIndex.specsFor(holder,level.registryAccess()).size()).sum();
        long extraCount=validatedExternal.stream()
                .filter(recipe->resolved.families().contains(recipe.family())).count();
        notice(player,Component.translatable(
                "message.recursivecraft.machine_bound_compact",
                nativeCount,extraCount));
    }

    static Set<String> availableRituals(ServerPlayer player, GlobalPos anchor) {
        return availableRituals(player, activeBindings(player.server, CraftlineSavedData.get(player.server), anchor));
    }

    static Set<String> availableRituals(ServerPlayer player, List<MachineBinding> bindings) {
        return ModList.get().isLoaded("occultism")
                ? OccultismRitualSupport.available(player.server, bindings) : Set.of();
    }

    static boolean recipeAllowed(MinecraftServer server, String id, Set<String> rituals) {
        return !ModList.get().isLoaded("occultism") || OccultismRitualSupport.allowed(
                server.getRecipeManager().byKey(ResourceLocation.parse(id)).orElse(null), rituals);
    }

    public static ItemStack heldLinker(ServerPlayer player) {
        if (player.getMainHandItem().is(ModContent.NETWORK_LINKER.get())) return player.getMainHandItem();
        if (player.getOffhandItem().is(ModContent.NETWORK_LINKER.get())) return player.getOffhandItem();
        return ItemStack.EMPTY;
    }

    public static Optional<MachineBinding> machineFor(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor, String family) {
        return machinesFor(server, data, anchor, family).stream().findFirst();
    }

    public static List<MachineBinding> machinesFor(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor, String family) {
        var worldFamilies = dev.recursivecraft.minecraft.WorldInteractionRecipes.families(server);
        if(family.equals("productivebees:bee_conversion")&&net.neoforged.fml.ModList.get().isLoaded("productivebees"))
            return List.of(WorldInteractionExecutor.virtual(anchor,Set.of(family)));
        var bound = activeBindings(server, data, anchor).stream()
                .filter(binding -> binding.recipeFamilies().contains(family))
                .toList();
        if (!bound.isEmpty()) return bound;
        if (worldFamilies.contains(family)) return List.of(WorldInteractionExecutor.virtual(anchor, worldFamilies));
        return activeBindings(server, data, anchor).stream()
                .filter(binding -> binding.recipeFamilies().contains(family))
                .toList();
    }

    public static List<MachineBinding> activeBindings(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor) {
        MachineIdentity.migrate(server, data);
        pruneStaleBindings(server, data, anchor);
        var network = AeNetworkLink.resolve(server, anchor).orElse(null);
        var unique = new LinkedHashMap<GlobalPos, MachineBinding>();
        data.allBindings().stream()
                .sorted(java.util.Comparator.comparing(b -> !AeNetworkLink.same(b.networkAnchor(), anchor)))
                .filter(binding -> {
                    if (!binding.blockId().equals(ModContent.MANUAL_PROVIDER.getId()))
                        return AeNetworkLink.sameNetwork(server, binding.networkAnchor(), anchor);
                    ServerLevel level = server.getLevel(binding.dimension());
                    return network != null && level != null && level.isLoaded(binding.position())
                            && level.getBlockEntity(binding.position()) instanceof dev.recursivecraft.content.ManualPatternProviderBlockEntity provider
                            && provider.online() && matchesNetwork(server, binding, anchor, network.grid());
                })
                .filter(binding -> isAvailable(server, binding))
                .forEach(binding -> unique.putIfAbsent(GlobalPos.of(binding.dimension(), binding.position()), binding));
        return unique.values().stream().sorted(java.util.Comparator.comparing(binding ->
                binding.dimension().location().toString() + ":" + binding.position().asLong())).toList();
    }

    public static MachineBinding bindingAt(MinecraftServer server, CraftlineSavedData data, GlobalPos anchor,
            net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, BlockPos position) {
        if (anchor == null) return null;
        var exact = data.bindingAt(anchor, dimension, position);
        if (exact != null) return exact;
        return data.bindingsAt(dimension, position).stream()
                .filter(b -> AeNetworkLink.sameNetwork(server, b.networkAnchor(), anchor)).findFirst().orElse(null);
    }

    /** Active receipts identify the precise registration, including after another network binds this machine. */
    static MachineBinding bindingForWait(MinecraftServer server, CraftlineSavedData data, GlobalPos anchor,
            CraftOrder.MachineWait wait) {
        return wait.supply() != null ? data.binding(wait.supply().bindingId)
                : bindingAt(server, data, anchor, wait.dimension(), wait.position());
    }

    public static List<ExternalRecipeSnapshot> externalRecipesFor(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor) {
        return externalRecipesFor(server, activeBindings(server, data, anchor));
    }

    /** The same network identity rule must be used when discovering and polling a machine. */
    static boolean matchesNetwork(MinecraftServer server, MachineBinding binding, GlobalPos anchor,
            appeng.api.networking.IGrid grid) {
        if (binding == null) return false;
        if (!binding.blockId().equals(ModContent.MANUAL_PROVIDER.getId())) {
            if (AeNetworkLink.same(binding.networkAnchor(), anchor)) return true;
            var node = AeNetworkLink.loadedNode(server, binding.networkAnchor());
            // A running receipt retains ownership while its original anchor is unloaded.
            return node == null || grid != null && node.getGrid() == grid;
        }
        if (grid == null) return false;
        ServerLevel level = server.getLevel(binding.dimension());
        if (level == null) return false;
        // Unloaded chunks and not-yet-created nodes cannot prove a network change.
        // Discovery still requires a loaded online node; existing batches wait for recovery.
        if (!level.isLoaded(binding.position())) return true;
        if (!(level.getBlockEntity(binding.position()) instanceof dev.recursivecraft.content.ManualPatternProviderBlockEntity provider))
            return false;
        return provider.getMainNode().getNode() == null || provider.getMainNode().getGrid() == grid;
    }

    static List<ExternalRecipeSnapshot> externalRecipesFor(
            MinecraftServer server, List<MachineBinding> activeBindings) {
        var phases=new dev.recursivecraft.planner.PlanningPhaseTimings();
        Map<ResourceLocation, ExternalRecipeSnapshot> raw = new LinkedHashMap<>();
        var proxyFamilies=new LinkedHashSet<String>();
        activeBindings.forEach(binding->proxyFamilies.addAll(binding.recipeFamilies()));
        for(var snapshot:dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.snapshots(server,proxyFamilies))
            raw.putIfAbsent(snapshot.id(),snapshot);
        for (MachineBinding binding : activeBindings) {
            for (ExternalRecipeSnapshot recipe : binding.externalRecipes()) {
                // Older bindings may contain JEI entity placeholders. Native altar recipes are authoritative.
                if(recipe.family().equals("touhou_little_maid:altar_recipe")||recipe.family().equals("touhou_little_maid:altar"))continue;
                // Old JEI snapshots mixed cycling levels and listed other levels as byproducts.
                // The native catalog already contains the precise, canonical level variants.
                if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(recipe.family())) continue;
                if (recipe.family().equals(LightningGeneration.FAMILY)) {
                    var level=server.getLevel(binding.dimension());if(level==null||!LightningGeneration.ready(level,binding.position()))continue;
                    raw.putIfAbsent(recipe.id(), new ExternalRecipeSnapshot(recipe.id(), recipe.family(),
                            recipe.output(), LightningGeneration.minimum(), List.of()));
                    continue;
                }
                if (!recipe.family().equals("occultism:ritual")
                        && !recipe.family().equals("occultism:spirit_fire")) raw.putIfAbsent(recipe.id(), recipe);
            }
        }
        if (raw.isEmpty()) return List.of();
        phases.mark("collect");
        NativeIndexCache cache = nativeIndexCache(server);
        List<ExternalRecipeSnapshot> missing = raw.values().stream()
                .filter(recipe -> !cache.normalized.containsKey(recipe))
                .toList();
        Map<ExternalRecipeSnapshot, ExternalRecipeSnapshot> computed = new java.util.IdentityHashMap<>();
        phases.mark("lookup");
        if (!missing.isEmpty()) {
            Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> nativeIndex =
                    buildNativeRecipeIndex(server, missing);
            phases.mark("nativeIndex");
            for (ExternalRecipeSnapshot recipe : missing) {
                ExternalRecipeSnapshot normalized = BrewingBatchPolicy.normalize(
                        normalizeExternalRecipe(recipe, nativeIndex));
                computed.put(recipe, normalized);
                // The lightning recipe is based on live world state. A fixed
                // bound also prevents old bindings from growing the cache forever.
                if (!recipe.family().equals(LightningGeneration.FAMILY)
                        && cache.normalized.size() < 32_768) {
                    cache.normalized.put(recipe, normalized);
                }
            }
            phases.mark("normalize");
        }
        dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Planning external recipes={} uncached={} phaseMs={}",raw.size(),missing.size(),phases.milliseconds());
        return raw.values().stream()
                .map(recipe -> computed.getOrDefault(recipe, cache.normalized.getOrDefault(recipe, recipe)))
                .toList();
    }

    private static NativeIndexCache nativeIndexCache(MinecraftServer server) {
        var recipeList = server.getRecipeManager().getOrderedRecipes();
        synchronized (NATIVE_RECIPE_INDICES) {
            NativeIndexCache cache = NATIVE_RECIPE_INDICES.get(server);
            if (cache == null || cache.recipeList != recipeList) {
                cache = new NativeIndexCache(recipeList);
                NATIVE_RECIPE_INDICES.put(server, cache);
            }
            return cache;
        }
    }

    /**
     * JEI layouts are a display API and a few categories expose a normalized
     * chemical amount of one even though the server recipe consumes more. Match
     * an external snapshot back to the authoritative RecipeManager entry when
     * possible. This also repairs snapshots stored by older mod versions.
     */
    private static ExternalRecipeSnapshot normalizeExternalRecipe(
            ExternalRecipeSnapshot external,
            Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> nativeIndex) {
        if (external.family().startsWith(dev.recursivecraft.content.ManualPatternItem.PREFIX)) return external;
        NativeRecipeKey key = new NativeRecipeKey(
                external.family(), external.output(), external.ingredients().size());
        RecipeSpec<CraftResource> best = dev.recursivecraft.planner.RecipeSnapshotMatcher.match(
                external.toSpec(), nativeIndex.getOrDefault(key, List.of()));
        if (best == null && dev.recursivecraft.minecraft.Ae2LtRecipeSupport.family(external.family())) {
            var candidates = nativeIndex.entrySet().stream()
                    .filter(e -> e.getKey().family().equals(external.family()) && e.getKey().output().equals(external.output()))
                    .flatMap(e -> e.getValue().stream()).toList();
            var projected = candidates.stream().map(s -> new RecipeSpec<>(s.id(),s.output(),s.outputCount(),
                    s.ingredients().stream().filter(i -> i.alternatives().stream().noneMatch(r -> r.kind()==CraftResource.Kind.LIGHTNING)).toList(),s.byproducts())).toList();
            var matched = dev.recursivecraft.planner.RecipeSnapshotMatcher.match(external.toSpec(), projected);
            if (matched != null) best = candidates.stream().filter(s -> s.id().equals(matched.id())).findFirst().orElse(null);
        }
        if (best == null) return external;
        // JEI buttons, stored choices and orders retain their original snapshot id.
        ResourceLocation normalizedId = external.id();
        return new ExternalRecipeSnapshot(
                normalizedId, external.family(), best.output(), best.outputCount(),
                best.ingredients().stream().map(input -> new ExternalRecipeSnapshot.Ingredient(
                        input.alternatives(), input.amount(), input.usesPerUnit(), input.alternativeUses())).toList(),
                best.byproducts().isEmpty() ? external.byproducts()
                        : best.byproducts().stream().map(value -> new ExternalRecipeSnapshot.Output(
                                value.resource(), value.amount(), value.probabilityPpm())).toList());
    }

    private static Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> buildNativeRecipeIndex(
            MinecraftServer server, java.util.Collection<ExternalRecipeSnapshot> externalRecipes) {
        Set<String> relevantFamilies = externalRecipes.stream()
                .map(ExternalRecipeSnapshot::family).collect(java.util.stream.Collectors.toSet());
        var recipeList = server.getRecipeManager().getOrderedRecipes();
        synchronized (NATIVE_RECIPE_INDICES) {
            NativeIndexCache cache = NATIVE_RECIPE_INDICES.get(server);
            if (cache == null || cache.recipeList != recipeList) {
                cache = new NativeIndexCache(recipeList);
                NATIVE_RECIPE_INDICES.put(server, cache);
            }
            NativeIndexCache activeCache = cache;
            Set<String> missingFamilies = relevantFamilies.stream()
                    .filter(family -> !activeCache.byFamily.containsKey(family))
                    .collect(java.util.stream.Collectors.toSet());
            if (!missingFamilies.isEmpty()) {
                Map<String, Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>>> building =
                        new LinkedHashMap<>();
                missingFamilies.forEach(family -> building.put(family, new LinkedHashMap<>()));
                var nativeEntries = new ArrayList<dev.recursivecraft.minecraft.ModernIndustrializationProxyRecipes.Entry>();
                for(var holder:recipeList)nativeEntries.add(new dev.recursivecraft.minecraft.ModernIndustrializationProxyRecipes.Entry(RecipeFamilies.of(holder.value()),holder));
                nativeEntries.addAll(dev.recursivecraft.minecraft.OptionalNativeRecipeCatalog.entries(server,missingFamilies));
                for (var entry : nativeEntries) {
                    var holder=entry.holder();
                    String family = entry.family();
                    Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> familyIndex = building.get(family);
                    if (familyIndex == null) continue;
                    for (RecipeSpec<CraftResource> spec : UnifiedRecipeIndex.specsFor(
                            holder, server.registryAccess())) {
                        NativeRecipeKey key = new NativeRecipeKey(
                                family, spec.output(), spec.ingredients().size());
                        familyIndex.computeIfAbsent(key, ignored -> new ArrayList<>()).add(spec);
                    }
                }
                building.forEach((family, mutable) -> {
                    Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> frozen = new LinkedHashMap<>();
                    mutable.forEach((key, values) -> frozen.put(key, List.copyOf(values)));
                    activeCache.byFamily.put(family, Map.copyOf(frozen));
                });
            }
            Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>> result = new LinkedHashMap<>();
            relevantFamilies.forEach(family -> activeCache.byFamily.getOrDefault(family, Map.of())
                    .forEach((key, values) -> result.merge(key, values, (left, right) -> {
                        List<RecipeSpec<CraftResource>> merged = new ArrayList<>(left);
                        merged.addAll(right);
                        return List.copyOf(merged);
                    })));
            return Map.copyOf(result);
        }
    }

    private record NativeRecipeKey(String family, CraftResource output, int ingredientCount) {
    }

    private static final class NativeIndexCache {
        private final Object recipeList;
        private final Map<String, Map<NativeRecipeKey, List<RecipeSpec<CraftResource>>>> byFamily =
                new LinkedHashMap<>();
        private final Map<ExternalRecipeSnapshot, ExternalRecipeSnapshot> normalized =
                new java.util.IdentityHashMap<>();

        private NativeIndexCache(Object recipeList) {
            this.recipeList = recipeList;
        }
    }

    public static ExternalRecipeSnapshot externalRecipeFor(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor,
            ResourceLocation recipeId, CraftResource output) {
        if (recipeId != null && recipeId.getNamespace().equals("recursivecraft") && recipeId.getPath().startsWith("trade/")) {
            ExternalRecipeSnapshot trade = dev.recursivecraft.content.VillagerTradeStationBlockEntity
                    .planningRecipe(server, anchor, recipeId);
            return trade != null && trade.output().equals(output) ? trade : null;
        }
        ExternalRecipeSnapshot virtual = UpgradePlanning.snapshot(recipeId, output);
        if (virtual != null) return virtual;
        ExternalRecipeSnapshot chisel = ChiselAutomation.recipe(server, recipeId, output);
        if (chisel != null) return chisel;
        // Dispatch needs one recipe. Normalizing every recipe on every bound
        // machine here used up the tick deadline before a feed could start.
        for (MachineBinding binding : activeBindings(server, data, anchor)) {
            for (ExternalRecipeSnapshot recipe : binding.externalRecipes()) {
                if (recipe.id().equals(recipeId) && recipe.output().equals(output)) {
                    return BrewingBatchPolicy.normalize(normalizeExternalRecipe(recipe,
                            buildNativeRecipeIndex(server, List.of(recipe))));
                }
            }
        }
        return null;
    }

    public static void pruneStaleBindings(
            MinecraftServer server, CraftlineSavedData data, GlobalPos anchor) {
        for (MachineBinding binding : data.allBindings()) {
            if (!AeNetworkLink.sameNetwork(server, binding.networkAnchor(), anchor)) continue;
            ServerLevel level = server.getLevel(binding.dimension());
            if (level == null) {
                data.removeBinding(binding.id());
                PlanningSessionService.invalidateAll();
                continue;
            }
            // An unloaded chunk cannot prove that a machine was destroyed. Keep
            // that binding, but do not advertise or schedule it until loaded.
            if (!level.isLoaded(binding.position())) continue;
            if (isDestroyed(server, binding)) {
                data.removeBinding(binding.id());
                PlanningSessionService.invalidateAll();
            }
        }
    }

    /** Removes a machine binding as soon as its block is broken. */
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        CraftlineSavedData data = CraftlineSavedData.get(level.getServer());
        data.removeNetworkMembers(GlobalPos.of(level.dimension(), event.getPos()));
        var bindings = data.bindingsAt(level.dimension(), event.getPos());
        if (!data.removeBinding(level.dimension(), event.getPos())) return;
        PlanningSessionService.invalidateAll();

        Component message = Component.translatable(
                "message.recursivecraft.machine_broken_refreshed",
                level.getBlockState(event.getPos()).getBlock().getName(),
                event.getPos().getX(), event.getPos().getY(), event.getPos().getZ());
        var recipients = new LinkedHashSet<ServerPlayer>();
        for (var binding : bindings) {
            var owner = level.getServer().getPlayerList().getPlayer(binding.owner());
            if (owner != null) recipients.add(owner);
        }
        if (event.getPlayer() instanceof ServerPlayer breaker) recipients.add(breaker);
        recipients.forEach(player -> player.displayClientMessage(message, false));
    }

    public static boolean isDestroyed(MinecraftServer server, MachineBinding binding) {
        ServerLevel level = server.getLevel(binding.dimension());
        if (level == null) return true;
        if (!level.isLoaded(binding.position())) return false;
        ResourceLocation current = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(binding.position()).getBlock());
        return !binding.blockId().equals(current)
                || !(level.getBlockState(binding.position()).is(net.minecraft.world.level.block.Blocks.LIGHTNING_ROD)||LightningGeneration.mother(level,binding.position()) || VanillaStationSupport.supports(level, binding.position()));
    }

    private static boolean isAvailable(MinecraftServer server, MachineBinding binding) {
        ServerLevel level = server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())) return false;
        ResourceLocation current = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(binding.position()).getBlock());
        return binding.blockId().equals(current)
                && (binding.recipeFamilies().contains(dev.recursivecraft.minecraft.LightningRitualRecipes.FAMILY) ? level.getBlockState(binding.position()).is(net.minecraft.world.level.block.Blocks.LIGHTNING_ROD) : binding.recipeFamilies().contains(LightningGeneration.FAMILY) ? LightningGeneration.ready(level,binding.position()) : VanillaStationSupport.supports(level, binding.position()));
    }

    private static List<ExternalRecipeSnapshot> validateExternalRecipes(
            Set<ResourceLocation> requestedTypes, List<ExternalRecipeSnapshot> candidates) {
        Set<String> allowedFamilies = requestedTypes.stream()
                .map(RecipeFamilies::ofJeiType).collect(java.util.stream.Collectors.toSet());
        Map<ResourceLocation, ExternalRecipeSnapshot> valid = new LinkedHashMap<>();
        for (ExternalRecipeSnapshot candidate : candidates.stream().limit(8_192).toList()) {
            try {
                ResourceLocation type = ResourceLocation.tryParse(candidate.family());
                if (type == null || !requestedTypes.contains(type)) continue;
                String family = RecipeFamilies.ofJeiType(type);
                if (!allowedFamilies.contains(family)
                        || !candidate.id().getNamespace().equals("recursivecraft")
                        || !candidate.id().getPath().startsWith("jei/")
                        || candidate.ingredients().isEmpty() || candidate.ingredients().size() > 32
                        || !validResource(candidate.output())) continue;
                List<ExternalRecipeSnapshot.Ingredient> inputs = new ArrayList<>();
                boolean invalid = false;
                for (ExternalRecipeSnapshot.Ingredient ingredient : candidate.ingredients()) {
                    List<CraftResource> alternatives = ingredient.alternatives().stream()
                            .filter(BindingService::validResource).distinct().limit(64).toList();
                    if (alternatives.isEmpty() || ingredient.amount() <= 0
                            || ingredient.usesPerUnit() <= 0) {
                        invalid = true;
                        break;
                    }
                    inputs.add(new ExternalRecipeSnapshot.Ingredient(
                            alternatives, ingredient.amount(), ingredient.usesPerUnit(), ingredient.alternativeUses()));
                }
                if (!invalid) {
                    List<ExternalRecipeSnapshot.Output> byproducts = candidate.byproducts().stream()
                            .filter(value -> validResource(value.resource()) && value.amount() > 0
                                    && value.probabilityPpm() >= 0 && value.probabilityPpm() <= 1_000_000)
                            .distinct().limit(32).toList();
                    valid.putIfAbsent(candidate.id(), new ExternalRecipeSnapshot(
                            candidate.id(), family, candidate.output(), candidate.outputCount(), inputs,
                            byproducts));
                }
            } catch (RuntimeException ignored) {
            }
        }
        return List.copyOf(valid.values());
    }

    private static boolean validResource(CraftResource resource) {
        if (resource == null) return false;
        return switch (resource.kind()) {
            case ITEM -> BuiltInRegistries.ITEM.containsKey(resource.id())
                    && !BuiltInRegistries.ITEM.get(resource.id()).getDefaultInstance().isEmpty();
            case FLUID -> BuiltInRegistries.FLUID.containsKey(resource.id());
            case EXPERIENCE -> resource.equals(ExperienceBudget.RESOURCE);
            case LIGHTNING -> dev.recursivecraft.integration.ae2.AeLightningBridge.key(resource) != null;
            case CHEMICAL -> ModList.get().isLoaded("mekanism")
                    && MekanismResourceValidator.valid(resource);
        };
    }

    private static void fail(ServerPlayer player, String key) {
        feedback(player,Component.translatable(key),true);
    }
    static void notice(ServerPlayer player,Component message){feedback(player,message,false);}
    static void feedback(ServerPlayer player,Component message,boolean failed){
        if(QUIET_CHAIN.get())return;
        var pos=FEEDBACK_TARGET.get();
        var title=Component.translatable(failed?"gui.recursivecraft.binding_failed":"gui.recursivecraft.binding_result");
        Component location=Component.empty();
        if(pos!=null&&player.serverLevel().isLoaded(pos))location=Component.translatable("gui.recursivecraft.binding_target",
                player.serverLevel().getBlockState(pos).getBlock().getName(),pos.getX(),pos.getY(),pos.getZ());
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.recursivecraft.network.BindingFeedbackPayload(title,message,location,failed));
    }
}
