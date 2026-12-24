package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.recipe.WorldRecipeService;
import java.util.*;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.crafting.*;

/** Refreshes JEI through its public runtime API, preserving all foreign recipes. */
public final class RecipeEditorJeiBridge {
    private static IJeiRuntime runtime;
    private static final RecipeEditorNativeIndex<RecipeHolder<?>, Object, net.minecraft.resources.ResourceLocation> nativeIds = new RecipeEditorNativeIndex<>();
    public static net.minecraft.resources.ResourceLocation nativeId(Object recipe) { return nativeIds.id(recipe); }
    public static boolean currentRecipe(Object value) {
        if (value instanceof LinkerUpgradeJeiCategory.Display) return linkers.contains(value);
        if (value instanceof MimeticUpgradeJeiCategory.Display) return mimetics.contains(value);
        var mc = Minecraft.getInstance(); if (mc.level == null) return false;
        net.minecraft.resources.ResourceLocation id = value instanceof RecipeHolder<?> holder ? holder.id()
                : value instanceof PentaclePackageJeiCategory.Display display ? display.id() : nativeIds.id(value);
        if (id == null || !WorldRecipeService.owns(id.toString())) return true;
        var current = mc.level.getRecipeManager().byKey(id);
        if (current.isEmpty()) return false;
        Recipe<?> recipe = value instanceof RecipeHolder<?> holder ? holder.value()
                : value instanceof PentaclePackageJeiCategory.Display display ? display.recipe() : (Recipe<?>)value;
        return recipe == current.get().value() || RecipeEditorRecipeIdentity.fingerprint(recipe, mc.level.registryAccess())
                .equals(RecipeEditorRecipeIdentity.fingerprint(current.get().value(), mc.level.registryAccess()));
    }
    private static void rememberNative() {
        var mc = Minecraft.getInstance(); if (mc.level == null) return;
        nativeIds.rebuild(mc.level.getRecipeManager().getRecipes(),RecipeHolder::value,RecipeHolder::id,
                id -> WorldRecipeService.owns(id.toString()));
    }
    private static List<LinkerUpgradeJeiCategory.Display> linkers = List.of();
    private static List<MimeticUpgradeJeiCategory.Display> mimetics = List.of();
    private static final Map<RecipeType<?>, RecipeEditorDisplayCache> versions = new HashMap<>();
    private static final Map<RecipeType<?>, List<?>> installed = new HashMap<>();
    private static final Map<RecipeType<?>, List<?>> hiddenOriginals = new HashMap<>();
    private RecipeEditorJeiBridge() { }
    static void runtime(IJeiRuntime value) {
        clear(); runtime = value;
        if (value != null) {
            try { refresh(); }
            catch (RuntimeException failure) { dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Recipe editor JEI initial refresh failed; existing recipes preserved", failure); }
        }
    }
    public static void clear() { installed.clear(); hiddenOriginals.clear(); versions.clear(); nativeIds.clear(); linkers = List.of(); mimetics = List.of(); }
    public static void refresh() {
        if (runtime == null || Minecraft.getInstance().level == null) return;
        rememberNative();
        var manager = runtime.getRecipeManager();
        if (linkers.isEmpty()) linkers = manager.createRecipeLookup(LinkerUpgradeJeiCategory.TYPE).get().toList();
        if (mimetics.isEmpty()) mimetics = manager.createRecipeLookup(MimeticUpgradeJeiCategory.TYPE).get().toList();
        linkers = replace(LinkerUpgradeJeiCategory.TYPE, LinkerUpgradeJeiCategory.displays(), linkers);
        mimetics = replace(MimeticUpgradeJeiCategory.TYPE, MimeticUpgradeJeiCategory.displays(), mimetics);
        for (var category : manager.createRecipeCategoryLookup().get().toList()) try { refreshCategory(category); }
        catch (RuntimeException failure) { dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Recipe editor JEI category refresh failed: {}", category.getRecipeType(), failure); }
        JeiCatalystIndex.recipesChanged();
    }
    @SuppressWarnings({"rawtypes", "unchecked"}) private static void refreshCategory(mezz.jei.api.recipe.category.IRecipeCategory category) {
        RecipeType type = category.getRecipeType();
        if (type.equals(LinkerUpgradeJeiCategory.TYPE) || type.equals(MimeticUpgradeJeiCategory.TYPE)) return;
        var mc = Minecraft.getInstance(); var manager = runtime.getRecipeManager();
        // Vanilla and native categories expose holders or recipe values. Special wrapper category below.
        if (type.equals(PentaclePackageJeiCategory.TYPE)) {
            List old = manager.createRecipeLookup(type).get().toList(); replace(type, PentaclePackageJeiCategory.recipes(), old); return;
        }
        if (type.equals(CrystalGrowingJeiCategory.TYPE)) {
            List old = manager.createRecipeLookup(type).get().toList(); replace(type, CrystalGrowingJeiCategory.recipes(), old); return;
        }
        List values = manager.createRecipeLookup(type).get().toList();
        List old = (List) hiddenOriginals.computeIfAbsent(type, ignored -> values.stream().filter(value -> owned(category, value)).toList());
        List previous = new ArrayList(old); previous.addAll((List) installed.getOrDefault(type, List.of()));
        var ids = new HashSet<net.minecraft.resources.ResourceLocation>();
        var samples = new HashMap<net.minecraft.resources.ResourceLocation, Recipe<?>>();
        for (Object value : old) {
            var id = value instanceof RecipeHolder<?> holder ? holder.id() : nativeIds.id(value);
            if (id == null) id = category.getRegistryName(value);
            if (id != null) {
                ids.add(id);
                if (value instanceof RecipeHolder<?> holder) samples.put(id, holder.value());
                else if (value instanceof Recipe<?> recipe) samples.put(id, recipe);
            }
        }
        List next = new ArrayList();
        for (var holder : nativeIds.current()) {
            // Refresh only IDs already represented here, including derived Create categories.
            boolean nativeCategory = type.getUid().equals(BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType()));
            if (!ids.contains(holder.id()) && !nativeCategory) continue;
            var sample = samples.get(holder.id());
            // Converted displays belong to their integration; never replace them with a raw native recipe.
            if (sample != null && (sample.getClass() != holder.value().getClass() || sample.getSerializer() != holder.value().getSerializer())) return;
            if (type.getRecipeClass().isInstance(holder)) next.add(holder);
            else if (type.getRecipeClass().isInstance(holder.value())) next.add(holder.value());
        }
        if (old.isEmpty() && next.isEmpty()) return;
        next = replace(type, next, previous); installed.put(type, next);
    }
    @SuppressWarnings({"rawtypes", "unchecked"}) private static boolean owned(mezz.jei.api.recipe.category.IRecipeCategory category, Object value) {
        if (value instanceof RecipeHolder<?> holder) return WorldRecipeService.owns(holder.id().toString());
        var remembered = nativeIds.id(value);
        if (remembered != null) return WorldRecipeService.owns(remembered.toString());
        var id = category.getRegistryName(value);
        if (id != null) return WorldRecipeService.owns(id.toString());
        return false;
    }
    /** Stage all identities before hiding anything; network identities work for client shaped recipes. */
    @SuppressWarnings("unchecked") private static <T> List<T> replace(RecipeType<T> type, List<T> values, List<T> previous) {
        var manager = runtime.getRecipeManager();
        var category = manager.getRecipeCategory(type);
        List<T> seed = manager.createRecipeLookup(type).includeHidden().get().filter(value ->
                type.equals(LinkerUpgradeJeiCategory.TYPE) || type.equals(MimeticUpgradeJeiCategory.TYPE)
                || type.equals(PentaclePackageJeiCategory.TYPE) || type.equals(CrystalGrowingJeiCategory.TYPE)
                || owned(category, value)).toList();
        return versions.computeIfAbsent(type, ignored -> new RecipeEditorDisplayCache()).replace(seed, previous, values,
                RecipeEditorJeiBridge::fingerprint, additions -> manager.addRecipes(type, additions),
                hidden -> manager.hideRecipes(type, hidden), shown -> manager.unhideRecipes(type, shown));
    }
    private static String fingerprint(Object value) {
        var registry = Minecraft.getInstance().level.registryAccess();
        if (value instanceof RecipeHolder<?> holder) return holder.id() + ":" + RecipeEditorRecipeIdentity.fingerprint(holder.value(), registry);
        if (value instanceof Recipe<?> recipe) return RecipeEditorRecipeIdentity.fingerprint(recipe, registry);
        if (value instanceof PentaclePackageJeiCategory.Display display) return display.id() + ":" + RecipeEditorRecipeIdentity.fingerprint(display.recipe(), registry);
        if (value instanceof LinkerUpgradeJeiCategory.Display display) return display.entries().stream().map(entry -> entry.upgrade().id() + materials(entry.inputs())).toList().toString();
        if (value instanceof MimeticUpgradeJeiCategory.Display display) return display.entries().stream().map(entry -> entry.upgrade().id() + materials(entry.inputs())).toList().toString();
        return value.toString();
    }
    private static String materials(List<List<net.minecraft.world.item.ItemStack>> values) {
        return values.stream().map(slot -> slot.stream().map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()) + "@" + stack.getCount()).toList()).toList().toString();
    }
}
