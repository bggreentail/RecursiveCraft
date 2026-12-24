package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.api.recipe.IFocusGroup;
import net.minecraft.network.chat.Component;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

public final class JeiCatalystIndex {
    private static volatile Map<ResourceLocation, Set<ResourceLocation>> typesByCatalyst = Map.of();
    private static volatile Map<ResourceLocation, Component> titlesByType = Map.of();
    private static volatile IJeiRuntime runtime;
    private static final Map<ResourceLocation, List<CraftlinePayloads.ExternalRecipeView>> recipeCache =
            new ConcurrentHashMap<>();

    private JeiCatalystIndex() {
    }

    public static void recipesChanged() { recipeCache.clear(); }

    public static void rebuild(IJeiRuntime runtime) {
        JeiCatalystIndex.runtime = runtime;
        recipeCache.clear();
        Map<ResourceLocation, LinkedHashSet<ResourceLocation>> building = new HashMap<>();
        Map<ResourceLocation, Component> titles = new HashMap<>();
        IRecipeManager manager = runtime.getRecipeManager();
        manager.createRecipeCategoryLookup().includeHidden().get().forEach(category -> {
            RecipeType<?> recipeType = category.getRecipeType();
            titles.put(recipeType.getUid(), category.getTitle());
            manager.createRecipeCatalystLookup(recipeType)
                    .includeHidden()
                    .getItemStack()
                    .filter(stack -> !stack.isEmpty())
                    .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()))
                    .forEach(item -> building.computeIfAbsent(item, ignored -> new LinkedHashSet<>())
                            .add(recipeType.getUid()));
        });
        Map<ResourceLocation, Set<ResourceLocation>> frozen = new HashMap<>();
        building.forEach((item, types) -> frozen.put(item, Set.copyOf(types)));
        typesByCatalyst = Map.copyOf(frozen);
        titlesByType = Map.copyOf(titles);
    }

    public static Set<ResourceLocation> recipeTypesFor(ItemStack catalyst) {
        if (catalyst.isEmpty()) return Set.of();
        return typesByCatalyst.getOrDefault(BuiltInRegistries.ITEM.getKey(catalyst.getItem()), Set.of());
    }

    public static Component titleFor(ResourceLocation type) {
        return titlesByType.getOrDefault(type, Component.literal(type.toString()));
    }

    public static Component localizedTitleFor(ResourceLocation type) {
        return titlesByType.get(type);
    }

    /** Captures every visible recipe slot in the selected JEI categories. */
    public static List<CraftlinePayloads.ExternalRecipeView> recipeSnapshotsFor(
            Collection<ResourceLocation> types) {
        List<CraftlinePayloads.ExternalRecipeView> result = new ArrayList<>();
        types.stream().sorted().forEach(type -> result.addAll(
                recipeCache.computeIfAbsent(type, JeiCatalystIndex::captureType)));
        return result.stream().distinct().limit(8_192).toList();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<CraftlinePayloads.ExternalRecipeView> captureType(ResourceLocation uid) {
        IJeiRuntime current = runtime;
        if (current == null) return List.of();
        IRecipeManager manager = current.getRecipeManager();
        RecipeType<?> type = manager.getRecipeType(uid).orElse(null);
        if (type == null) return List.of();
        return captureTyped(manager, (RecipeType) type);
    }

    private static <T> List<CraftlinePayloads.ExternalRecipeView> captureTyped(
            IRecipeManager manager, RecipeType<T> type) {
        IRecipeCategory<T> category = manager.getRecipeCategory(type);
        if (category == null) return List.of();
        List<CraftlinePayloads.ExternalRecipeView> captured = new ArrayList<>();
        for (T recipe : manager.createRecipeLookup(type).includeHidden().get().toList()) {
            try {
                if (!RecipeEditorJeiBridge.currentRecipe(recipe)) continue;
                var layout = manager.createRecipeLayoutDrawable(
                        category, recipe, EmptyFocusGroup.INSTANCE).orElse(null);
                if (layout == null) continue;
                captured.addAll(recipeSnapshotsForLayout(layout));
            } catch (RuntimeException ignored) {
                // A broken third-party JEI display must not prevent the remaining
                // recipes in this category from being captured and bound.
            }
        }
        return List.copyOf(captured);
    }

    /**
     * Creates the same stable ids used by machine binding for a recipe page that is
     * currently visible in JEI. This also works for display-only recipes whose
     * category deliberately returns no vanilla recipe registry id.
     */
    public static <T> List<CraftlinePayloads.ExternalRecipeView> recipeSnapshotsForLayout(
            IRecipeLayoutDrawable<T> layout) {
        try {
            return captureLayout(layout);
        } catch (RuntimeException invalidDisplay) {
            // Reject the entire snapshot: dropping just the bad slot would undercharge materials
            // or turn a specialized output into its plain counterpart. JEI itself remains usable.
            return List.of();
        }
    }

    private static <T> List<CraftlinePayloads.ExternalRecipeView> captureLayout(
            IRecipeLayoutDrawable<T> layout) {
        // These pages contain independent recipes, not one recipe with all card materials.
        if (layout.getRecipe() instanceof MimeticUpgradeJeiCategory.Display page)
            return page.entries().stream().map(entry -> dev.recursivecraft.client.ImmediatePlanningTree.view(
                    dev.recursivecraft.runtime.MimeticUpgradePlanning.snapshot(entry.upgrade()))).toList();
        if (layout.getRecipe() instanceof LinkerUpgradeJeiCategory.Display page)
            return page.entries().stream().map(entry -> dev.recursivecraft.client.ImmediatePlanningTree.view(
                    dev.recursivecraft.runtime.UpgradePlanning.snapshot(entry.upgrade()))).toList();
        var enchanter = GuiEnchanterJeiRecipes.capture(layout);
        if (enchanter != null) return enchanter;
        var bees=ProductiveBeeJeiRecipes.capture(layout);
        if(bees!=null)return bees;
        IRecipeCategory<T> category = layout.getRecipeCategory();
        RecipeType<T> type = category.getRecipeType();
        List<CraftlinePayloads.ExternalIngredientView> inputs = layout.getRecipeSlotsView()
                .getSlotViews(RecipeIngredientRole.INPUT).stream()
                .map(JeiCatalystIndex::captureInput)
                .filter(value -> value != null)
                .limit(32).toList();
        if (inputs.isEmpty()) return List.of();

        List<List<ResourceAmount>> outputSlots = new ArrayList<>();
        List<IRecipeSlotView> jeiOutputSlots = layout.getRecipeSlotsView()
                .getSlotViews(RecipeIngredientRole.OUTPUT);
        for (int slotIndex = 0; slotIndex < jeiOutputSlots.size() && slotIndex < 32; slotIndex++) {
            int probability = probabilityPpm(layout.getRecipe(), slotIndex, jeiOutputSlots.size());
            List<ResourceAmount> values = jeiOutputSlots.get(slotIndex).getAllIngredients()
                    .map(JeiCatalystIndex::resource)
                    .filter(value -> value != null && value.amount() > 0)
                    .map(value -> new ResourceAmount(value.resource(), value.amount(), probability))
                    .distinct().limit(32).toList();
            if (!values.isEmpty()) outputSlots.add(values);
        }
        if (outputSlots.isEmpty()) return List.of();
        boolean brewing = outputSlots.stream().flatMap(List::stream)
                .anyMatch(value -> isPotion(value.resource()))
                && inputs.stream().flatMap(value -> value.alternatives().stream())
                        .map(CraftResource::parse).anyMatch(JeiCatalystIndex::isPotion);
        if (brewing) {
            inputs = normalizeBrewingInputs(inputs);
            outputSlots = outputSlots.stream().map(slot -> slot.stream()
                    .map(JeiCatalystIndex::normalizeBrewingOutput).toList()).toList();
        }
        List<ResourceAmount> outputs = outputSlots.stream().flatMap(List::stream).limit(32).toList();

        // getRegistryName may be absent or supplied by a display wrapper whose
        // toString includes an object identity. Rebinding that same machine would
        // then invent different recipe ids and lose the player's saved priority.
        // Derive ids from the normalized recipe content, independent of JEI slot
        // enumeration order and wrapper lifetime.
        String inputFingerprint = inputs.stream().map(value -> value.alternatives().stream()
                .sorted().collect(java.util.stream.Collectors.joining(","))
                + ":" + value.amount() + ":" + value.usesPerUnit())
                .sorted().collect(java.util.stream.Collectors.joining("|"));
        String outputFingerprint = outputs.stream().map(value -> value.resource().wire()
                + ":" + value.amount() + ":" + value.probabilityPpm())
                .sorted().collect(java.util.stream.Collectors.joining("|"));
        List<CraftlinePayloads.ExternalRecipeView> captured = new ArrayList<>();
        for (int outputIndex = 0; outputIndex < outputs.size(); outputIndex++) {
            ResourceAmount output = outputs.get(outputIndex);
            String fingerprint = type.getUid() + "|" + inputFingerprint + "|" + outputFingerprint
                    + "|" + output.resource().wire() + ":" + output.amount();
            String hash = UUID.nameUUIDFromBytes(fingerprint.getBytes(StandardCharsets.UTF_8))
                    .toString().replace("-", "");
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(
                    "recursivecraft", "jei/" + type.getUid().getNamespace() + "/"
                            + type.getUid().getPath() + "/" + hash);
            captured.add(new CraftlinePayloads.ExternalRecipeView(
                    id.toString(), type.getUid().toString(), output.resource().wire(),
                    output.amount(), inputs,
                    outputSlots.stream().flatMap(List::stream)
                            .filter(value -> value != output && !value.resource().equals(output.resource()))
                            .map(value -> new CraftlinePayloads.ExternalOutputView(
                                    value.resource().wire(), value.amount(), value.probabilityPpm()))
                            .distinct().limit(31).toList()));
        }
        return List.copyOf(captured);
    }

    private static CraftlinePayloads.ExternalIngredientView captureInput(IRecipeSlotView slot) {
        List<ResourceAmount> values = slot.getAllIngredients()
                .map(JeiCatalystIndex::resource)
                .filter(value -> value != null && value.amount() > 0)
                .distinct().limit(64).toList();
        if (values.isEmpty()) return null;
        long amount = values.getFirst().amount();
        List<String> alternatives = values.stream().map(ResourceAmount::resource)
                .distinct().map(CraftResource::wire).toList();
        return alternatives.isEmpty() ? null
                : new CraftlinePayloads.ExternalIngredientView(alternatives, amount, 1);
    }

    private static List<CraftlinePayloads.ExternalIngredientView> normalizeBrewingInputs(
            List<CraftlinePayloads.ExternalIngredientView> inputs) {
        LinkedHashSet<String> bottleAlternatives = new LinkedHashSet<>();
        long bottleUses = 1;
        for (var input : inputs) {
            if (!isBottleInput(input)) continue;
            input.alternatives().stream().filter(value -> isPotion(CraftResource.parse(value)))
                    .forEach(bottleAlternatives::add);
            bottleUses = Math.max(bottleUses, input.usesPerUnit());
        }
        List<CraftlinePayloads.ExternalIngredientView> result = new ArrayList<>();
        boolean bottlesAdded = false;
        for (var input : inputs) {
            if (isBottleInput(input)) {
                if (!bottlesAdded) {
                    result.add(new CraftlinePayloads.ExternalIngredientView(
                            List.copyOf(bottleAlternatives), 3, bottleUses));
                    bottlesAdded = true;
                }
            } else {
                result.add(input);
            }
        }
        return List.copyOf(result);
    }

    private static boolean isBottleInput(CraftlinePayloads.ExternalIngredientView input) {
        return input.alternatives().stream().map(CraftResource::parse)
                .anyMatch(JeiCatalystIndex::isPotion);
    }

    private static ResourceAmount normalizeBrewingOutput(ResourceAmount output) {
        return isPotion(output.resource())
                ? new ResourceAmount(output.resource(), 3, output.probabilityPpm()) : output;
    }

    private static boolean isPotion(CraftResource resource) {
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return false;
        if (!resource.variant().isEmpty() && ResourceLocation.tryParse(resource.variant())!=null) return true;
        return resource.id().equals(ResourceLocation.withDefaultNamespace("potion"))
                || resource.id().equals(ResourceLocation.withDefaultNamespace("splash_potion"))
                || resource.id().equals(ResourceLocation.withDefaultNamespace("lingering_potion"));
    }

    private static ResourceAmount resource(ITypedIngredient<?> typed) {
        ItemStack item = typed.getItemStack().orElse(ItemStack.EMPTY);
        if (!item.isEmpty()) {
            return new ResourceAmount(CraftResource.item(item), Math.max(1, item.getCount()), 1_000_000);
        }
        Object ingredient = typed.getIngredient();
        if(ingredient instanceof appeng.api.stacks.AEKey key) {
            var lightning=dev.recursivecraft.integration.ae2.AeLightningBridge.resource(key);
            if(lightning!=null)return new ResourceAmount(lightning,1,1_000_000);
        }
        if (ingredient instanceof FluidStack fluid && !fluid.isEmpty()) {
            return new ResourceAmount(CraftResource.fluid(fluid.getFluid()), fluid.getAmount(), 1_000_000);
        }
        ResourceAmount chemical = chemicalResource(ingredient);
        if (chemical != null) return chemical;
        return null;
    }

    /** Avoids making Mekanism a client class-loading requirement. */
    private static ResourceAmount chemicalResource(Object ingredient) {
        if (ingredient == null
                || !ingredient.getClass().getName().equals("mekanism.api.chemical.ChemicalStack")) return null;
        try {
            boolean empty = (boolean) ingredient.getClass().getMethod("isEmpty").invoke(ingredient);
            if (empty) return null;
            ResourceLocation id = (ResourceLocation) ingredient.getClass()
                    .getMethod("getTypeRegistryName").invoke(ingredient);
            long amount = ((Number) ingredient.getClass().getMethod("getAmount")
                    .invoke(ingredient)).longValue();
            return id == null ? null : new ResourceAmount(
                    CraftResource.chemical(id), amount, 1_000_000);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    public static void clear() {
        typesByCatalyst = Map.of();
        titlesByType = Map.of();
        recipeCache.clear();
        runtime = null;
    }

    /**
     * Reads numeric probability metadata exposed by the recipe object. JEI has no
     * universal chance method on slot views, so unknown categories remain 100%
     * instead of parsing localized tooltip text.
     */
    private static int probabilityPpm(Object recipe, int outputIndex, int outputSlots) {
        if (recipe == null || outputSlots < 2 || outputIndex == 0) return 1_000_000;
        for (java.lang.reflect.Method method : recipe.getClass().getMethods()) {
            String name = method.getName().toLowerCase(java.util.Locale.ROOT);
            if (method.getParameterCount() != 0
                    || (!name.contains("chance") && !name.contains("probability"))) continue;
            try {
                Object value = method.invoke(recipe);
                if (value instanceof Number number) return normalizeProbability(number.doubleValue());
                if (value instanceof List<?> values && outputIndex - 1 < values.size()
                        && values.get(outputIndex - 1) instanceof Number number) {
                    return normalizeProbability(number.doubleValue());
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        return 1_000_000;
    }

    private static int normalizeProbability(double value) {
        if (!Double.isFinite(value) || value < 0) return 1_000_000;
        if (value <= 1) return (int) Math.round(value * 1_000_000);
        if (value <= 100) return (int) Math.round(value * 10_000);
        return (int) Math.min(1_000_000, Math.round(value));
    }

    private record ResourceAmount(CraftResource resource, long amount, int probabilityPpm) {
    }

    private enum EmptyFocusGroup implements IFocusGroup {
        INSTANCE;

        @Override public boolean isEmpty() { return true; }
        @Override public List<IFocus<?>> getAllFocuses() { return List.of(); }
        @Override public Stream<IFocus<?>> getFocuses(RecipeIngredientRole role) { return Stream.empty(); }
        @Override public <T> Stream<IFocus<T>> getFocuses(IIngredientType<T> type) { return Stream.empty(); }
        @Override public <T> Stream<IFocus<T>> getFocuses(
                IIngredientType<T> type, RecipeIngredientRole role) { return Stream.empty(); }
    }
}
