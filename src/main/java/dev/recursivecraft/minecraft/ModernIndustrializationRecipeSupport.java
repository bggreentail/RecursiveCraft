package dev.recursivecraft.minecraft;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * Reads Modern Industrialization machine recipes without calling
 * {@code MachineRecipe#getIngredients()}.
 *
 * <p>MI 2.4.3 builds that vanilla ingredient list by changing the count on the
 * {@link ItemStack}s returned by {@link Ingredient#getItems()}. AllTheLeaks locks
 * those cached stacks, so invoking that method crashes a dedicated or integrated
 * server. Reading MI's immutable input/output records also preserves their real
 * amounts and fluid inputs while leaving the shared ingredient cache untouched.</p>
 */
final class ModernIndustrializationRecipeSupport {
    private static final String MACHINE_RECIPE_CLASS =
            "aztech.modern_industrialization.machines.recipe.MachineRecipe";
    private static final Map<Class<?>, MachineAccess> MACHINE_ACCESS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, EntryAccess> ENTRY_ACCESS = new ConcurrentHashMap<>();
    private static final Set<Class<?>> REPORTED_FAILURES = ConcurrentHashMap.newKeySet();

    private ModernIndustrializationRecipeSupport() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && holder.value().getClass().getName().equals(MACHINE_RECIPE_CLASS);
    }

    static List<RecipeSpec<CraftResource>> specsFor(RecipeHolder<?> holder) {
        if (!isRecipe(holder)) return List.of();
        Object recipe = holder.value();
        try {
            MachineAccess access = MACHINE_ACCESS.computeIfAbsent(
                    recipe.getClass(), ModernIndustrializationRecipeSupport::machineAccess);
            List<RecipeSpec.IngredientSpec<CraftResource>> ingredients = new ArrayList<>();
            for (Object input : access.values(access.itemInputs(), recipe)) {
                addItemInput(ingredients, input);
            }
            for (Object input : access.values(access.fluidInputs(), recipe)) {
                addFluidInput(ingredients, input);
            }
            // Recipes without a mandatory input would become free productive loops in the planner.
            if (ingredients.isEmpty()) return List.of();

            List<OutputCandidate> outputs = new ArrayList<>();
            for (Object output : access.values(access.itemOutputs(), recipe)) {
                addItemOutput(outputs, output);
            }
            for (Object output : access.values(access.fluidOutputs(), recipe)) {
                addFluidOutput(outputs, output);
            }

            List<RecipeSpec<CraftResource>> result = new ArrayList<>();
            for (int primaryIndex = 0; primaryIndex < outputs.size(); primaryIndex++) {
                OutputCandidate primary = outputs.get(primaryIndex);
                if (primary.probabilityPpm() != 1_000_000) continue;
                List<RecipeSpec.OutputSpec<CraftResource>> byproducts = new ArrayList<>();
                for (int outputIndex = 0; outputIndex < outputs.size(); outputIndex++) {
                    if (outputIndex == primaryIndex) continue;
                    OutputCandidate other = outputs.get(outputIndex);
                    if (other.probabilityPpm() > 0) {
                        byproducts.add(new RecipeSpec.OutputSpec<>(
                                other.resource(), other.amount(), other.probabilityPpm()));
                    }
                }
                result.add(new RecipeSpec<>(holder.id().toString(), primary.resource(),
                        primary.amount(), ingredients, byproducts));
            }
            return List.copyOf(result);
        } catch (RuntimeException | LinkageError exception) {
            if (REPORTED_FAILURES.add(recipe.getClass())) {
                RecursiveCraftMod.LOGGER.warn(
                        "Unable to read Modern Industrialization recipes safely; "
                                + "recipes of type {} will be skipped",
                        recipe.getClass().getName(), exception);
            }
            return List.of();
        }
    }

    private static void addItemInput(
            List<RecipeSpec.IngredientSpec<CraftResource>> result, Object input) {
        EntryAccess access = entryAccess(input, "ingredient");
        Object value = access.value(input);
        if (!(value instanceof Ingredient ingredient) || ingredient.isEmpty()) return;
        List<CraftResource> alternatives = Arrays.stream(ingredient.getItems())
                .filter(stack -> !stack.isEmpty())
                .map(CraftResource::item)
                .filter(resource -> resource != null)
                .distinct().toList();
        long amount = access.amount(input);
        if (!alternatives.isEmpty() && amount > 0) {
            result.add(new RecipeSpec.IngredientSpec<>(alternatives, amount,
                    inputUses(access.probability(input))));
        }
    }

    private static void addFluidInput(
            List<RecipeSpec.IngredientSpec<CraftResource>> result, Object input) {
        EntryAccess access = entryAccess(input, "fluid");
        Object ingredient = access.value(input);
        Object stacks = invokeNoArgs(ingredient, "getStacks");
        List<CraftResource> alternatives = new ArrayList<>();
        if (stacks != null && stacks.getClass().isArray()) {
            for (int index = 0; index < Array.getLength(stacks); index++) {
                Object value = Array.get(stacks, index);
                if (value instanceof FluidStack stack && !stack.isEmpty()) {
                    alternatives.add(CraftResource.fluid(stack.getFluid()));
                }
            }
        }
        long amount = access.amount(input);
        List<CraftResource> unique = alternatives.stream().distinct().toList();
        if (!unique.isEmpty() && amount > 0) {
            result.add(new RecipeSpec.IngredientSpec<>(unique, amount,
                    inputUses(access.probability(input))));
        }
    }

    private static void addItemOutput(List<OutputCandidate> result, Object output) {
        EntryAccess access = entryAccess(output, "getStack");
        Object value = access.value(output);
        if (!(value instanceof ItemStack stack) || stack.isEmpty()) return;
        long amount = access.amount(output);
        CraftResource resource = CraftResource.item(stack);
        if (resource != null && amount > 0) {
            result.add(new OutputCandidate(resource, amount, probabilityPpm(access.probability(output))));
        }
    }

    private static void addFluidOutput(List<OutputCandidate> result, Object output) {
        EntryAccess access = entryAccess(output, "fluid");
        Object value = access.value(output);
        if (!(value instanceof Fluid fluid)) return;
        long amount = access.amount(output);
        if (amount > 0) {
            result.add(new OutputCandidate(CraftResource.fluid(fluid), amount,
                    probabilityPpm(access.probability(output))));
        }
    }

    private static MachineAccess machineAccess(Class<?> type) {
        try {
            return new MachineAccess(type.getField("itemInputs"), type.getField("fluidInputs"),
                    type.getField("itemOutputs"), type.getField("fluidOutputs"));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unsupported Modern Industrialization recipe layout", exception);
        }
    }

    private static EntryAccess entryAccess(Object entry, String valueMethod) {
        if (entry == null) throw new IllegalStateException("Null Modern Industrialization recipe entry");
        return ENTRY_ACCESS.computeIfAbsent(entry.getClass(), type -> {
            try {
                return new EntryAccess(type.getMethod(valueMethod), type.getMethod("amount"),
                        type.getMethod("probability"));
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unsupported Modern Industrialization recipe entry", exception);
            }
        });
    }

    private static Object invokeNoArgs(Object target, String methodName) {
        if (target == null) return null;
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unable to read Modern Industrialization ingredient", exception);
        }
    }

    static long inputUses(double probability) {
        // Probability describes consumption, never whether this input must be present.
        // A fractional consumption is budgeted conservatively as one unit per operation.
        return Double.compare(probability, 0.0D) == 0 ? Long.MAX_VALUE : 1;
    }

    static int probabilityPpm(double probability) {
        double clamped = Math.max(0.0D, Math.min(1.0D, probability));
        return (int) Math.round(clamped * 1_000_000.0D);
    }

    private record MachineAccess(
            Field itemInputs, Field fluidInputs, Field itemOutputs, Field fluidOutputs) {
        List<?> values(Field field, Object recipe) {
            try {
                Object value = field.get(recipe);
                return value instanceof Collection<?> collection ? List.copyOf(collection) : List.of();
            } catch (IllegalAccessException exception) {
                throw new IllegalStateException("Unable to read Modern Industrialization recipe", exception);
            }
        }
    }

    private record EntryAccess(Method value, Method amount, Method probability) {
        Object value(Object entry) {
            return invoke(value, entry);
        }

        long amount(Object entry) {
            Object result = invoke(amount, entry);
            return result instanceof Number number ? number.longValue() : 0;
        }

        double probability(Object entry) {
            Object result = invoke(probability, entry);
            return result instanceof Number number ? number.doubleValue() : 0.0D;
        }

        private static Object invoke(Method method, Object target) {
            try {
                return method.invoke(target);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Unable to read Modern Industrialization recipe entry", exception);
            }
        }
    }

    private record OutputCandidate(CraftResource resource, long amount, int probabilityPpm) {
    }
}
