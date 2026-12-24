package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Reflection-isolated fusion-core/injector automation for Draconic Evolution. */
final class DraconicEvolutionMachineExecutor {
    private static final String FUSION_RECIPE =
            "com.brandon3055.draconicevolution.api.crafting.IFusionRecipe";
    private static final String FUSION_CORE =
            "com.brandon3055.draconicevolution.blocks.tileentity.TileFusionCraftingCore";
    private static final Set<Class<?>> REPORTED_FAILURES = ConcurrentHashMap.newKeySet();

    private DraconicEvolutionMachineExecutor() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && hasType(holder.value().getClass(), FUSION_RECIPE);
    }

    static boolean isMachine(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return false;
        BlockEntity blockEntity = level.getBlockEntity(position);
        return blockEntity != null && blockEntity.getClass().getName().equals(FUSION_CORE);
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, List<CraftResource> preferredResources,
            long requestedOperations) {
        if (!isRecipe(holder) || spec == null || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !isMachine(level, binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        Object core = level.getBlockEntity(binding.position());
        try {
            call(core, "updateInjectors");
            if (booleanValue(call(core, "isCrafting"))) {
                return MachineExecutor.FeedResult.retryable(
                        "order.recursivecraft.machine_processing");
            }
            List<Object> injectors = objectList(call(core, "getInjectors"));
            List<Ingredient> ingredients = recipeIngredients(holder.value());
            if (ingredients.size() < 2 || injectors.size() < ingredients.size() - 1) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            }
            List<Slot> allSlots = slots(core, injectors);
            if (allSlots.stream().anyMatch(slot -> !slot.get().isEmpty())) {
                return MachineExecutor.FeedResult.retryable(
                        "order.recursivecraft.clear_machine_output");
            }
            List<Chosen> chosen = chooseAll(grid, ingredients, preferredResources);
            if (chosen == null) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            }
            if (!extractAll(player, grid, chosen)) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            }
            setItem(core, "setCatalystStack", chosen.getFirst().stack());
            for (int index = 1; index < chosen.size(); index++) {
                setItem(injectors.get(index - 1), "setInjectorStack", chosen.get(index).stack());
            }
            call(core, "startCraft");
            if (!booleanValue(call(core, "isCrafting"))) {
                reclaimAll(player, grid, level, binding.position());
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
            }
            return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
        } catch (RuntimeException | LinkageError exception) {
            report(core, exception);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !isMachine(level, wait.position())) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        Object core = level.getBlockEntity(wait.position());
        try {
            if (booleanValue(call(core, "isCrafting"))) {
                return MachineExecutor.CollectResult.waiting();
            }
            ItemStack output = item(call(core, "getOutputStack"));
            if (output.isEmpty() || !wait.output().equals(CraftResource.item(output))) {
                return MachineExecutor.CollectResult.waiting();
            }
            List<Object> injectors = objectList(call(core, "getInjectors"));
            TransferResult moved = transferSlots(
                    player, grid, slots(core, injectors));
            if (!moved.complete()) {
                return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
            }
            return MachineExecutor.CollectResult.collected(
                    output.getCount(), output.getCount() >= wait.expectedAmount());
        } catch (RuntimeException | LinkageError exception) {
            report(core, exception);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
        }
    }

    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        if (!isMachine(level, position)) return new MachineExecutor.ReclaimResult(true, "", 0);
        Object core = level.getBlockEntity(position);
        try {
            if (booleanValue(call(core, "isCrafting"))) call(core, "cancelCraft");
            call(core, "updateInjectors");
            TransferResult moved = transferSlots(
                    player, grid, slots(core, objectList(call(core, "getInjectors"))));
            return new MachineExecutor.ReclaimResult(moved.complete(),
                    moved.complete() ? "" : "order.recursivecraft.network_full", moved.returned());
        } catch (RuntimeException | LinkageError exception) {
            report(core, exception);
            return new MachineExecutor.ReclaimResult(
                    false, "order.recursivecraft.machine_changed", 0);
        }
    }

    private static List<Ingredient> recipeIngredients(Object recipe) {
        List<Ingredient> result = new ArrayList<>();
        Object catalyst = call(recipe, "getCatalyst");
        if (catalyst instanceof Ingredient ingredient) result.add(ingredient);
        for (Object entry : objectList(call(recipe, "fusionIngredients"))) {
            Object value = call(entry, "get");
            if (value instanceof Ingredient ingredient) result.add(ingredient);
        }
        return List.copyOf(result);
    }

    private static List<Chosen> chooseAll(
            IGrid grid, List<Ingredient> ingredients, List<CraftResource> preferred) {
        Map<AEItemKey, Long> allocated = new LinkedHashMap<>();
        List<Chosen> result = new ArrayList<>();
        for (int index = 0; index < ingredients.size(); index++) {
            CraftResource wanted = index < preferred.size() ? preferred.get(index) : null;
            AEItemKey selected = AeStorageAccess.matching(grid, ingredients.get(index)).stream()
                    .filter(value -> wanted == null
                            || wanted.equals(CraftResource.item(value.key().getReadOnlyStack())))
                    .filter(value -> value.amount() > allocated.getOrDefault(value.key(), 0L))
                    .map(AeStorageAccess.AvailableItem::key).findFirst().orElse(null);
            if (selected == null) return null;
            allocated.merge(selected, 1L, Long::sum);
            result.add(new Chosen(selected, selected.toStack().copyWithCount(1)));
        }
        return List.copyOf(result);
    }

    private static boolean extractAll(
            ServerPlayer player, IGrid grid, List<Chosen> chosen) {
        Map<AEItemKey, Long> counts = new LinkedHashMap<>();
        chosen.forEach(value -> counts.merge(value.key(), 1L, Long::sum));
        for (var entry : counts.entrySet()) {
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player)
                    != entry.getValue()) return false;
        }
        Map<AEItemKey, Long> extracted = new LinkedHashMap<>();
        for (var entry : counts.entrySet()) {
            long taken = AeStorageAccess.extract(
                    grid, entry.getKey(), entry.getValue(), false, player);
            if (taken > 0) extracted.put(entry.getKey(), taken);
            if (taken != entry.getValue()) {
                extracted.forEach((key, amount) ->
                        AeStorageAccess.insert(grid, key, amount, false, player));
                return false;
            }
        }
        return true;
    }

    private static List<Slot> slots(Object core, List<Object> injectors) {
        List<Slot> result = new ArrayList<>();
        result.add(new Slot(() -> item(call(core, "getCatalystStack")),
                stack -> setItem(core, "setCatalystStack", stack)));
        result.add(new Slot(() -> item(call(core, "getOutputStack")),
                stack -> setItem(core, "setOutputStack", stack)));
        for (Object injector : injectors) {
            result.add(new Slot(() -> item(call(injector, "getInjectorStack")),
                    stack -> setItem(injector, "setInjectorStack", stack)));
        }
        return List.copyOf(result);
    }

    private static TransferResult transferSlots(
            ServerPlayer player, IGrid grid, List<Slot> slots) {
        List<ItemStack> original = slots.stream().map(Slot::get).map(ItemStack::copy).toList();
        Map<AEItemKey, Long> totals = new LinkedHashMap<>();
        for (ItemStack stack : original) {
            AEItemKey key = AEItemKey.of(stack);
            if (key != null && !stack.isEmpty()) totals.merge(key, (long) stack.getCount(), Long::sum);
        }
        for (var entry : totals.entrySet()) {
            if (AeStorageAccess.insert(grid, entry.getKey(), entry.getValue(), true, player)
                    != entry.getValue()) return new TransferResult(false, 0);
        }
        for (Slot slot : slots) slot.set(ItemStack.EMPTY);
        Map<AEItemKey, Long> inserted = new LinkedHashMap<>();
        long returned = 0;
        for (var entry : totals.entrySet()) {
            long moved = AeStorageAccess.insert(
                    grid, entry.getKey(), entry.getValue(), false, player);
            if (moved > 0) inserted.put(entry.getKey(), moved);
            returned += moved;
            if (moved != entry.getValue()) {
                inserted.forEach((key, amount) ->
                        AeStorageAccess.extract(grid, key, amount, false, player));
                for (int index = 0; index < slots.size(); index++) {
                    slots.get(index).set(original.get(index));
                }
                return new TransferResult(false, 0);
            }
        }
        return new TransferResult(true, returned);
    }

    private static Object call(Object target, String method) {
        if (target == null) throw new IllegalStateException("Missing Draconic Evolution target");
        try {
            Method value = target.getClass().getMethod(method);
            return value.invoke(target);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unsupported Draconic Evolution machine layout", exception);
        }
    }

    private static void setItem(Object target, String method, ItemStack stack) {
        try {
            target.getClass().getMethod(method, ItemStack.class).invoke(target, stack.copy());
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Unsupported Draconic Evolution machine layout", exception);
        }
    }

    private static ItemStack item(Object value) {
        return value instanceof ItemStack stack ? stack : ItemStack.EMPTY;
    }

    private static List<Object> objectList(Object value) {
        return value instanceof Collection<?> collection
                ? collection.stream().filter(item -> item != null).map(item -> (Object) item).toList()
                : List.of();
    }

    private static boolean booleanValue(Object value) {
        return value instanceof Boolean bool && bool;
    }

    private static boolean hasType(Class<?> type, String name) {
        if (type == null) return false;
        if (type.getName().equals(name)) return true;
        for (Class<?> contract : type.getInterfaces()) {
            if (hasType(contract, name)) return true;
        }
        return hasType(type.getSuperclass(), name);
    }

    private static void report(Object target, Throwable exception) {
        if (target != null && REPORTED_FAILURES.add(target.getClass())) {
            RecursiveCraftMod.LOGGER.warn(
                    "Unable to automate Draconic Evolution fusion machine {}",
                    target.getClass().getName(), exception);
        }
    }

    private record Chosen(AEItemKey key, ItemStack stack) {
        private Chosen {
            stack = stack.copy();
        }
    }

    private record Slot(Supplier<ItemStack> source, Consumer<ItemStack> target) {
        ItemStack get() {
            ItemStack value = source.get();
            return value == null ? ItemStack.EMPTY : value;
        }

        void set(ItemStack value) {
            target.accept(value);
        }
    }

    private record TransferResult(boolean complete, long returned) {
    }
}
