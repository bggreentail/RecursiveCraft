package dev.recursivecraft.runtime;

import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.planner.RecipeSpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.crafting.RecipeManager;

/** Resident family views; persistent holder data is restored before parsing by RecipePreloadCache. */
final class PersistentRecipeCatalog {
    private static final int MAX_LIST=16384;
    private static RecipeManager manager;
    private static Object source;
    private static final dev.recursivecraft.planner.OpportunisticWarmCache<Set<String>,Result> VIEWS=
            new dev.recursivecraft.planner.OpportunisticWarmCache<>(128);
    private static final java.util.concurrent.ThreadPoolExecutor WARMER=new java.util.concurrent.ThreadPoolExecutor(
            1,1,0L,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(8),task->{
                var thread=new Thread(task,"RecursiveCraft catalog warmup");thread.setDaemon(true);return thread;
            });
    private PersistentRecipeCatalog() {}

    static synchronized Result loadOrBuild(MinecraftServer server,RecipeManager current,
            HolderLookup.Provider registries,Set<String> families) {
        Object ordered=current.getOrderedRecipes();
        if(manager!=current||source!=ordered){manager=current;source=ordered;VIEWS.clear();}
        Set<String> key=Set.copyOf(families);
        return VIEWS.get(key,()->{
            var recipes=UnifiedRecipeIndex.readRecipes(current,registries,key);
            return assemble(recipes);
        });
    }

    /** Saved bindings are prefetch hints only. Actual availability is still resolved for every request. */
    static synchronized void prewarmSavedNetworks(MinecraftServer server) {
        prewarmSavedNetworks(server,Set.of());
    }
    static synchronized void prewarmSavedNetworks(MinecraftServer server,Set<String> ritualIds) {
        var current=server.getRecipeManager();var ordered=current.getOrderedRecipes();
        if(manager!=current||source!=ordered){manager=current;source=ordered;VIEWS.clear();WARMER.purge();}
        var common=RecipeCatalogCache.baseFamilies(server);
        var networks=new LinkedHashMap<net.minecraft.core.GlobalPos,Set<String>>();
        for(var binding:dev.recursivecraft.data.CraftlineSavedData.get(server).allBindings()) {
            if(!networks.containsKey(binding.networkAnchor()) && networks.size()>=8)continue;
            networks.computeIfAbsent(binding.networkAnchor(),ignored->new LinkedHashSet<>(common)).addAll(binding.recipeFamilies());
        }
        var combinations=new LinkedHashSet<Set<String>>();
        networks.values().forEach(f->combinations.add(Set.copyOf(f)));
        if(combinations.isEmpty())combinations.add(Set.copyOf(common));
        for(var key:combinations) {
            // Registry/holder access stays here on the server thread; the worker sees immutable specs only.
            var recipes=List.copyOf(UnifiedRecipeIndex.readRecipes(current,server.registryAccess(),key));
            VIEWS.warm(key,()->{
                long started=System.nanoTime();var result=assemble(recipes);
                // Server supplied the set of ritual holder IDs. Only pure rows
                // enter this worker; the foreground validates the filter again.
                try {RecipeCatalogCache.warmNative(result,ritualIds);}
                catch(RuntimeException skipped){dev.recursivecraft.RecursiveCraftMod.LOGGER.debug("Native warmup skipped",skipped);}
                dev.recursivecraft.RecursiveCraftMod.LOGGER.info("Planning catalog warmup families={} recipes={} elapsedMs={}",
                        key.size(),recipes.size(),(System.nanoTime()-started)/1_000_000.0);
                return result;
            },WARMER);
        }
    }

    static Result assemble(List<RecipeSpec<CraftResource>> recipes) {
        var prepared=dev.recursivecraft.planner.RecipeCatalogStructure.build(recipes);
        return new Result(prepared.recipes(),prepared.cycles(),prepared.epoch());
    }

    static void writeSpec(DataOutputStream output, RecipeSpec<CraftResource> spec) throws IOException {
        writeString(output, spec.id());
        writeResource(output, spec.output());
        output.writeLong(spec.outputCount());
        output.writeInt(spec.ingredients().size());
        for (RecipeSpec.IngredientSpec<CraftResource> ingredient : spec.ingredients()) {
            output.writeLong(ingredient.amount());
            output.writeLong(ingredient.usesPerUnit());
            output.writeInt(ingredient.alternatives().size());
            for (CraftResource alternative : ingredient.alternatives()) {
                writeResource(output, alternative);
            }
            output.writeInt(ingredient.alternativeUses().size());
            for(var entry:ingredient.alternativeUses().entrySet()) {
                writeResource(output,entry.getKey());output.writeLong(entry.getValue());
            }
        }
        output.writeInt(spec.byproducts().size());
        for (RecipeSpec.OutputSpec<CraftResource> byproduct : spec.byproducts()) {
            writeResource(output, byproduct.resource());
            output.writeLong(byproduct.amount());
            output.writeInt(byproduct.probabilityPpm());
        }
    }

    static RecipeSpec<CraftResource> readSpec(DataInputStream input) throws IOException {
        return readSpec(input, CraftResource::parse);
    }

    // A preload generation may share immutable resource identities. Wire bytes and all amounts
    // are still read and validated for every entry; no inventory or recipe results are reused.
    static RecipeSpec<CraftResource> readSpec(DataInputStream input,
            java.util.function.Function<String, CraftResource> resources) throws IOException {
        String id = readString(input);
        CraftResource output = readResource(input, resources);
        long outputCount = input.readLong();
        int ingredientCount = bounded(input.readInt(), MAX_LIST);
        List<RecipeSpec.IngredientSpec<CraftResource>> ingredients = new ArrayList<>(ingredientCount);
        for (int index = 0; index < ingredientCount; index++) {
            long amount = input.readLong();
            long uses = input.readLong();
            // Local preload rows can legitimately exceed the packet cap:
            // ATM10 facade accepts 44,705 alternatives. Keep a separate
            // finite disk limit; packet and search budgets are unchanged.
            int alternativeCount = bounded(input.readInt(), 65_536);
            List<CraftResource> alternatives = new ArrayList<>(alternativeCount);
            Map<CraftResource, Long> capacities = new java.util.HashMap<>();
            for (int alternative = 0; alternative < alternativeCount; alternative++) {
                CraftResource resource = readResource(input, resources);
                alternatives.add(resource);
            }
            int overrides=bounded(input.readInt(), MAX_LIST);
            for(int override=0;override<overrides;override++)capacities.put(readResource(input, resources),input.readLong());
            ingredients.add(new RecipeSpec.IngredientSpec<>(alternatives, amount, uses, capacities));
        }
        int byproductCount = bounded(input.readInt(), MAX_LIST);
        List<RecipeSpec.OutputSpec<CraftResource>> byproducts = new ArrayList<>(byproductCount);
        for (int index = 0; index < byproductCount; index++) {
            byproducts.add(new RecipeSpec.OutputSpec<>(
                    readResource(input, resources), input.readLong(), input.readInt()));
        }
        return new RecipeSpec<>(id, output, outputCount, ingredients, byproducts);
    }

    private static void writeResource(DataOutputStream output, CraftResource resource) throws IOException {
        writeString(output, resource.wire());
    }

    private static CraftResource readResource(DataInputStream input,
            java.util.function.Function<String, CraftResource> resources) throws IOException {
        CraftResource resource = resources.apply(readString(input));
        if (resource == null) throw new IOException("Invalid resource in persistent recipe catalog");
        return resource;
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        output.writeInt(bytes.length);
        output.write(bytes);
    }

    private static String readString(DataInputStream input) throws IOException {
        int length = bounded(input.readInt(), 1_048_576);
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static int bounded(int value, int maximum) throws IOException {
        if (value < 0 || value > maximum) throw new IOException("Invalid persistent catalog length " + value);
        return value;
    }

    record Result(List<RecipeSpec<CraftResource>> recipes,Set<CraftResource> cycles,long epoch) {}
}
