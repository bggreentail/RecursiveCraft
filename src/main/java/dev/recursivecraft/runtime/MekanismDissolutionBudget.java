package dev.recursivecraft.runtime;

import java.lang.reflect.Proxy;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.recipes.ChemicalDissolutionRecipe;
import mekanism.api.recipes.cache.CachedRecipe.OperationTracker;
import mekanism.api.recipes.ingredients.InputIngredient;
import mekanism.api.recipes.inputs.IInputHandler;
import mekanism.api.recipes.inputs.ILongInputHandler;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Optional Extras adapter: spend an owned receipt over the real duration, with durable native credits. */
public final class MekanismDissolutionBudget {
    // ChemicalDissolutionRecipe's per-tick amount is normalized against the vanilla 100-tick recipe.
    static final long RECIPE_USAGE_UNITS = 100;
    private MekanismDissolutionBudget() { }

    // @Pseudo mixins cannot resolve inherited method shadows on Extras' optional hierarchy.
    // Resolve the installed native API once per class, without requiring Extras at mod load time.
    private record FactoryAccess(java.lang.reflect.Method ticks, java.lang.reflect.Field items) { }
    private static final ClassValue<FactoryAccess> FACTORIES = new ClassValue<>() {
        @Override protected FactoryAccess computeValue(Class<?> type) {
            try {
                var ticks = type.getMethod("getTicksRequired");
                for (Class<?> parent = type; parent != null; parent = parent.getSuperclass()) {
                    try {
                        var items = parent.getDeclaredField("itemInputHandlers");
                        items.setAccessible(true);
                        return new FactoryAccess(ticks, items);
                    } catch (NoSuchFieldException ignored) { }
                }
                throw new NoSuchFieldException("itemInputHandlers");
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Cannot access Extras dissolution factory", exception);
            }
        }
    };

    public static int ticksRequired(Object factory) {
        try { return (int) FACTORIES.get(factory.getClass()).ticks().invoke(factory); }
        catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
    }

    @SuppressWarnings("unchecked")
    public static IInputHandler<ItemStack> itemInput(Object factory, int lane) {
        try { return ((IInputHandler<ItemStack>[]) FACTORIES.get(factory.getClass()).items().get(factory))[lane]; }
        catch (ReflectiveOperationException exception) { throw new IllegalStateException(exception); }
    }

    public static final class Lane {
        private final Supplier<CraftOrder.MachineWait> owner;
        private final ChemicalDissolutionRecipe recipe;
        private final IInputHandler<ItemStack> items;
        private final IntSupplier ticks;
        private final LongSupplier used;
        public Lane(Object factory, ChemicalDissolutionRecipe recipe, IInputHandler<ItemStack> items,
                IntSupplier ticks, LongSupplier used) {
            this(recipe, items, ticks, used, () -> MekanismFactoryInputGroups.ownedWait((BlockEntity) factory));
        }
        Lane(ChemicalDissolutionRecipe recipe, IInputHandler<ItemStack> items,
                IntSupplier ticks, LongSupplier used, Supplier<CraftOrder.MachineWait> owner) {
            this.owner = owner; this.recipe = recipe; this.items = items;
            this.ticks = ticks; this.used = used;
        }
        private Credit credit() {
            var wait = owner.get();
            if (wait == null || wait.supply().pending() || !recipe.perTickUsage() || wait.operations() < 1
                    || !recipe.getItemInput().test(items.getInput())) return null;
            if (!covers(wait.supply(), CraftResource.item(items.getInput()), wait.operations(),
                    recipe.getItemInput().getNeededAmount(items.getInput()))) return null;
            if (recipe.getOutputDefinition().stream().noneMatch(out -> !out.isEmpty()
                    && new CraftResource(CraftResource.Kind.CHEMICAL, out.getChemical().getRegistryName()).equals(wait.output()))) return null;
            var supply = wait.supply();
            for (var sample : recipe.getChemicalInput().getRepresentations()) {
                if (sample.isEmpty()) continue;
                var resource = new CraftResource(CraftResource.Kind.CHEMICAL, sample.getChemical().getRegistryName());
                if (sample.getAmount() <= Long.MAX_VALUE / RECIPE_USAGE_UNITS
                        && covers(supply, resource, wait.operations(), sample.getAmount() * RECIPE_USAGE_UNITS))
                    return new Credit(sample.copy(), RECIPE_USAGE_UNITS);
            }
            return null;
        }
        public ILongInputHandler<ChemicalStack> input(ILongInputHandler<ChemicalStack> original) {
            return new ILongInputHandler<>() {
                private ChemicalStack paidIdentity() {
                    var credit = credit();
                    return credit != null && used.getAsLong() >= credit.units() ? credit.sample().copy() : ChemicalStack.EMPTY;
                }
                public ChemicalStack getInput() {
                    var actual = original.getInput();
                    return actual.isEmpty() ? paidIdentity() : actual;
                }
                public ChemicalStack getRecipeInput(InputIngredient<ChemicalStack> ingredient) {
                    var actual = original.getRecipeInput(ingredient);
                    // This is a recipe identity for already consumed stock, never a tank insertion.
                    return actual.isEmpty() && original.getInput().isEmpty() ? paidIdentity() : actual;
                }
                public void use(ChemicalStack stack, long operations) {
                    if (operations > 0) original.use(stack, operations);
                }
                public void calculateOperationsCanSupport(OperationTracker tracker, ChemicalStack stack, long multiplier) {
                    var credit = credit();
                    if (credit != null) {
                        // One operation per lane makes persisted credits unambiguous even after a reload.
                        tracker.updateOperations(1);
                        if (multiplier == 0 && used.getAsLong() >= credit.units()) return;
                    }
                    original.calculateOperationsCanSupport(tracker, stack, multiplier);
                }
            };
        }
        public Object usage(Object original) {
            var type = original.getClass().getInterfaces()[0];
            return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, arguments) -> {
                if (method.getName().equals("getToUse")) {
                    var credit = credit();
                    if (credit != null) return nextUse(credit.units(), (long) arguments[0], (int) arguments[1], ticks.getAsInt());
                }
                return method.invoke(original, arguments);
            });
        }
    }
    private record Credit(ChemicalStack sample, long units) { }

    static boolean covers(MachineSupplyBatch supply, CraftResource resource, long operations, long amount) {
        if (operations <= 0 || amount <= 0 || amount > Long.MAX_VALUE / operations
                || supply.pending() || supply.uncertain || supply.returning()) return false;
        long stock = supply.adopted.getOrDefault(resource, 0L);
        if (stock < 0) return false;
        for (var transfer : supply.transfers) if (transfer.resource.equals(resource)) {
            long delivered = transfer.delivered();
            if (delivered < 0 || delivered > Long.MAX_VALUE - stock) return false;
            stock += delivered;
        }
        return stock >= operations * amount;
    }

    static long nextUse(long budget, long used, int progress, int duration) {
        long remaining = Math.max(0, budget - Math.min(budget, Math.max(0, used)));
        return remaining / Math.max(1L, (long) duration - progress);
    }

    public static void restoreUsage(Object cached, long used) {
        if (used <= 0) return;
        // Mek's monitor restores usage only for its own cache class, not Extras' separate implementation.
        try {
            cached.getClass().getMethod("loadSavedUsageSoFar", long.class).invoke(cached, used);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Cannot restore Extras dissolution material credit", exception);
        }
    }

    public static ChemicalDissolutionRecipe paidRecipe(Object factory, int lane,
            IInputHandler<ItemStack> items, IntSupplier ticks, LongSupplier used) {
        var tile = (BlockEntity) factory;
        if (!(tile.getLevel() instanceof ServerLevel level)) return null;
        var wait = MekanismFactoryInputGroups.ownedWait(tile);
        if (wait == null || wait.supply().pending() || used.getAsLong() <= 0) return null;
        var id = dev.recursivecraft.minecraft.UnifiedRecipeIndex.originalRecipeId(
                net.minecraft.resources.ResourceLocation.parse(wait.supply().recipe));
        var holder = level.getRecipeManager().byKey(id).orElse(null);
        if (holder != null && holder.value() instanceof ChemicalDissolutionRecipe recipe) {
            var credit = new Lane(factory, recipe, items, ticks, used).credit();
            return credit != null && used.getAsLong() >= credit.units() ? recipe : null;
        }
        // Legacy JEI snapshot ids have no RecipeManager entry. Require an unambiguous native match.
        ChemicalDissolutionRecipe match = null;
        for (var candidate : level.getRecipeManager().getOrderedRecipes()) {
            if (!(candidate.value() instanceof ChemicalDissolutionRecipe recipe)) continue;
            var credit = new Lane(factory, recipe, items, ticks, used).credit();
            if (credit == null || used.getAsLong() < credit.units()) continue;
            if (match != null) return null;
            match = recipe;
        }
        return match;
    }
}
