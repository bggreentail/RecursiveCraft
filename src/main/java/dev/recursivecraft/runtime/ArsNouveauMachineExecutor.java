package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.hollingsworth.arsnouveau.api.util.SourceUtil;
import com.hollingsworth.arsnouveau.common.block.tile.ArcanePedestalTile;
import com.hollingsworth.arsnouveau.common.block.tile.EnchantingApparatusTile;
import com.hollingsworth.arsnouveau.common.block.tile.ImbuementTile;
import com.hollingsworth.arsnouveau.common.block.tile.ScribesTile;
import com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantingApparatusRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.GlyphRecipe;
import com.hollingsworth.arsnouveau.common.crafting.recipes.ImbuementRecipe;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Optional distributed-input executor for Ars Nouveau pedestal machines and the scribe's table.
 *
 * <p>Ars machines own their own crafting cycle: the tile ticks itself, resolves its recipe and
 * consumes the inputs. The executor therefore only places a complete set of inputs and then waits
 * for the tile to finish. Nothing may clear a machine that is mid-cycle, otherwise the tile
 * silently aborts and the inputs travel back to the network.
 */
final class ArsNouveauMachineExecutor {
    /** Enchanting Apparatus drains source from providers within 10 blocks (matches Ars' own attemptCraft). */
    private static final int SOURCE_RANGE = 10;

    private ArsNouveauMachineExecutor() {
    }

    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && (holder.value() instanceof EnchantingApparatusRecipe
                || holder.value() instanceof ImbuementRecipe
                || holder.value() instanceof GlyphRecipe);
    }

    static boolean isMachine(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return false;
        BlockEntity machine = level.getBlockEntity(position);
        return machine instanceof EnchantingApparatusTile || machine instanceof ImbuementTile
                || machine instanceof ScribesTile;
    }

    /** The scribe's table is a multi-part block; the head part owns the logic and inventory. */
    private static ScribesTile scribesTile(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return null;
        if (!(level.getBlockEntity(position) instanceof ScribesTile tile)) return null;
        ScribesTile logic = tile.getLogicTile();
        return logic == null ? tile : logic;
    }

    static MachineExecutor.FeedResult feedBatch(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource outputResource,
            List<CraftResource> preferredResources, long requestedOperations) {
        if (!isRecipe(holder) || spec == null || requestedOperations < 1) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock())
                        .equals(binding.blockId())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }

        if (holder.value() instanceof EnchantingApparatusRecipe recipe
                && level.getBlockEntity(binding.position()) instanceof EnchantingApparatusTile apparatus) {
            return feedApparatus(player, grid, spec, preferredResources, apparatus, recipe);
        }
        if (holder.value() instanceof ImbuementRecipe recipe
                && level.getBlockEntity(binding.position()) instanceof ImbuementTile chamber) {
            return feedImbuement(player, grid, spec, preferredResources, chamber, recipe);
        }
        if (holder.value() instanceof GlyphRecipe glyph) {
            ScribesTile table = scribesTile(level, binding.position());
            if (table != null) {
                return feedScribes(player, grid, holder, spec, preferredResources, table, glyph);
            }
        }
        return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
    }

    private static MachineExecutor.FeedResult feedApparatus(
            ServerPlayer player, IGrid grid,
            RecipeSpec<CraftResource> spec, List<CraftResource> preferred,
            EnchantingApparatusTile apparatus, EnchantingApparatusRecipe recipe) {
        List<ArcanePedestalTile> pedestals = pedestals(apparatus.getLevel(), apparatus.pedestalList());
        if (pedestals.size() < recipe.pedestalItems().size()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        // The apparatus itself drains source from nearby providers while starting the craft.
        // Feeding without enough source only produces a silent rollback loop, so gate it first.
        if (recipe.consumesSource() && recipe.sourceCost() > 0
                && !SourceUtil.hasSourceNearby(
                        apparatus.getBlockPos(), apparatus.getLevel(), SOURCE_RANGE, recipe.sourceCost())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ars_source_shortage");
        }
        if (apparatus.isCrafting || !apparatus.getStack().isEmpty()
                || pedestals.stream().anyMatch(value -> !value.getStack().isEmpty())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        List<Ingredient> ingredients = new ArrayList<>();
        ingredients.add(recipe.reagent());
        ingredients.addAll(recipe.pedestalItems());
        List<Chosen> chosen = chooseAll(player, grid, ingredients, preferred);
        if (chosen == null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        if (!extractAll(player, grid, chosen)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        for (int index = 1; index < chosen.size(); index++) {
            pedestals.get(index - 1).setStack(chosen.get(index).stack().copy());
        }
        apparatus.setItem(0, chosen.getFirst().stack().copy());
        // setItem() starts the craft synchronously. If Ars cannot resolve a recipe for exactly the
        // input set we just placed, the tile would sit there and fail on its next tick, so roll the
        // whole feed back instead of reporting success for a craft that never runs.
        if (!apparatus.isCrafting || apparatus.getRecipe(apparatus.getStack(), null) == null) {
            return rollbackArs(player, grid, apparatus, pedestals,
                    "order.recursivecraft.ars_recipe_mismatch");
        }
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
    }

    private static MachineExecutor.FeedResult feedImbuement(
            ServerPlayer player, IGrid grid,
            RecipeSpec<CraftResource> spec, List<CraftResource> preferred,
            ImbuementTile chamber, ImbuementRecipe recipe) {
        List<ArcanePedestalTile> pedestals = pedestals(chamber.getLevel(), chamber.getNearbyPedestals());
        if (pedestals.size() < recipe.getPedestalItems().size()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        }
        // Imbuement is a source machine: it buffers source in itself and refills from nearby
        // providers. Accept the feed only when the buffer or a provider can cover the cost.
        int sourceCost = recipe.getSourceCost(chamber);
        if (sourceCost > 0 && chamber.getSource() < sourceCost
                && !SourceUtil.hasSourceNearby(
                        chamber.getBlockPos(), chamber.getLevel(), SOURCE_RANGE, sourceCost)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ars_source_shortage");
        }
        if (!chamber.getItem(0).isEmpty()
                || pedestals.stream().anyMatch(value -> !value.getStack().isEmpty())) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        List<Ingredient> ingredients = new ArrayList<>();
        ingredients.add(recipe.getInput());
        ingredients.addAll(recipe.getPedestalItems());
        List<Chosen> chosen = chooseAll(player, grid, ingredients, preferred);
        if (chosen == null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        if (!extractAll(player, grid, chosen)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        for (int index = 1; index < chosen.size(); index++) {
            pedestals.get(index - 1).setStack(chosen.get(index).stack().copy());
        }
        chamber.setItem(0, chosen.getFirst().stack().copy());
        // Only require that *some* imbuement recipe now matches the placed input set. Comparing the
        // resolved recipe instance against ours is wrong: Ars returns the first match from its own
        // registry, which may legitimately be an equivalent duplicate entry.
        if (chamber.getRecipeNow() == null) {
            return rollbackArs(player, grid, chamber, pedestals,
                    "order.recursivecraft.ars_recipe_mismatch");
        }
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
    }

    /**
     * The scribe's table inscribes one glyph at a time. Selecting the recipe charges the owner's
     * experience exactly like the player interaction does; the required items are then handed to
     * the table, and Ars' own tick() drops the finished glyph as an item entity above the table.
     */
    private static MachineExecutor.FeedResult feedScribes(
            ServerPlayer player, IGrid grid, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, List<CraftResource> preferred,
            ScribesTile table, GlyphRecipe glyph) {
        if (table.crafting || !table.consumedStacks.isEmpty()) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        }
        if (glyph.exp > 0 && !player.isCreative()
                && ScribesTile.getTotalPlayerExperience(player) < glyph.exp) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.ars_experience_shortage");
        }
        if (glyph.inputs.isEmpty()) {
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        List<Chosen> chosen = chooseAll(player, grid, glyph.inputs, preferred);
        if (chosen == null) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        }
        @SuppressWarnings("unchecked")
        RecipeHolder<GlyphRecipe> typed = (RecipeHolder<GlyphRecipe>) holder;
        // Re-selecting the same glyph would charge the owner's experience a second time.
        if (table.recipe == null || !table.recipe.id().equals(holder.id())) {
            table.setRecipe(typed, player);
            if (table.recipe == null || !table.recipe.id().equals(holder.id())) {
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.ars_experience_shortage");
            }
        }
        if (!extractAll(player, grid, chosen)) {
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        boolean accepted = true;
        for (Chosen value : chosen) {
            if (!table.consumeStack(value.stack().copy())) { accepted = false; break; }
        }
        if (!accepted || !table.getRemainingRequired().isEmpty()) {
            table.refundConsumed();
            returnToNetwork(player, grid, chosen);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
        }
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(), 0, 1);
    }

    /** Returns freshly extracted items to the network after a refused scribe's table selection. */
    private static void returnToNetwork(ServerPlayer player, IGrid grid, List<Chosen> chosen) {
        Map<AEItemKey, Long> counts = new LinkedHashMap<>();
        for (Chosen value : chosen) counts.merge(value.key(), 1L, Long::sum);
        counts.forEach((key, amount) -> AeStorageAccess.insert(grid, key, amount, false, player));
    }

    static MachineExecutor.CollectResult collect(
            ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        ServerLevel level = player.server.getLevel(wait.dimension());
        if (level == null || !level.isLoaded(wait.position())) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        BlockEntity machine = level.getBlockEntity(wait.position());
        if (machine instanceof ScribesTile) {
            return collectScribes(level, wait);
        }
        ItemStack output;
        List<ArcanePedestalTile> pedestals;
        boolean settled;
        if (machine instanceof EnchantingApparatusTile apparatus) {
            if (apparatus.isCrafting) return MachineExecutor.CollectResult.waiting();
            output = apparatus.getStack();
            pedestals = pedestals(level, apparatus.pedestalList());
            settled = true;
        } else if (machine instanceof ImbuementTile chamber) {
            output = chamber.getItem(0);
            pedestals = pedestals(level, chamber.getNearbyPedestals());
            // While Ars still resolves the reagent as a recipe input the cycle has not finished yet.
            settled = chamber.getRecipeNow() == null;
        } else {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        if (output.isEmpty()) return MachineExecutor.CollectResult.waiting();
        if (!matchesExpected(output, wait, player)) {
            // A finished cycle that produced something else would otherwise wait forever.
            return settled
                    ? MachineExecutor.CollectResult.failed("order.recursivecraft.ars_output_mismatch")
                    : MachineExecutor.CollectResult.waiting();
        }

        List<ItemStack> returns = pedestals.stream().map(ArcanePedestalTile::getStack)
                .filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
        if (!canReturn(player, grid, output, returns)) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        }
        ItemStack removed;
        if (machine instanceof EnchantingApparatusTile apparatus) {
            apparatus.isCrafting = false;
            removed = apparatus.removeItemNoUpdate(0);
        } else {
            removed = ((ImbuementTile) machine).removeItemNoUpdate(0);
        }
        for (ArcanePedestalTile pedestal : pedestals) pedestal.setStack(ItemStack.EMPTY);
        long inserted = AeStorageAccess.insert(grid, removed, removed.getCount(), false, player);
        if (inserted != removed.getCount()) {
            restoreMachine(machine, removed);
            return MachineExecutor.CollectResult.failed("order.recursivecraft.transaction_rolled_back");
        }
        for (ItemStack returned : returns) {
            AeStorageAccess.insert(grid, returned, returned.getCount(), false, player);
        }
        return MachineExecutor.CollectResult.collected(
                removed.getCount(), removed.getCount() >= wait.expectedAmount());
    }

    /**
     * Ars drops the finished glyph as an item entity above the table. The glyph is intentionally
     * left where it lands: once the table has gone idle again the operation counts as finished.
     */
    private static MachineExecutor.CollectResult collectScribes(
            ServerLevel level, CraftOrder.MachineWait wait) {
        ScribesTile table = scribesTile(level, wait.position());
        if (table == null) {
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_offline");
        }
        if (table.crafting || !table.consumedStacks.isEmpty()) {
            return MachineExecutor.CollectResult.waiting();
        }
        return MachineExecutor.CollectResult.collected(1, 1 >= wait.expectedAmount());
    }

    /**
     * Recipes such as {@code keepNbtOfReagent} carry the reagent's components onto the result, so the
     * assembled stack is not component-identical to the declared output. Compare by item identity.
     */
    private static boolean matchesExpected(
            ItemStack actual, CraftOrder.MachineWait wait, ServerPlayer player) {
        ItemStack expected = wait.output().itemStack(player.registryAccess());
        return !expected.isEmpty() && ItemStack.isSameItem(actual, expected);
    }

    /**
     * @param force {@code true} for an explicit reclaim/abort, {@code false} for the cleanup that
     *              runs before a feed. Routine cleanup must never disturb a machine that is already
     *              mid-cycle: Ars drives the cycle from the tile's own tick, so clearing it silently
     *              aborts the craft and pushes the inputs back into the network.
     */
    static MachineExecutor.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position, boolean force) {
        BlockEntity machine = level.getBlockEntity(position);
        List<ArcanePedestalTile> pedestals;
        long returned = 0;
        if (machine instanceof EnchantingApparatusTile apparatus) {
            if (!force && apparatus.isCrafting) return new MachineExecutor.ReclaimResult(true, "", 0);
            pedestals = pedestals(level, apparatus.pedestalList());
            long moved = reclaimStack(player, grid, apparatus::getStack, stack -> {
                // Cancel the craft first: while isCrafting is set, removeItemNoUpdate() reports an
                // empty slot without clearing it, which would leave the reagent in the tile *and*
                // insert a copy into the network.
                apparatus.isCrafting = false;
                apparatus.removeItemNoUpdate(0);
            }, apparatus::setStack);
            if (moved < 0) return reclaimFailed(returned);
            returned += moved;
        } else if (machine instanceof ImbuementTile chamber) {
            if (!force && chamber.getRecipeNow() != null) {
                return new MachineExecutor.ReclaimResult(true, "", 0);
            }
            pedestals = pedestals(level, chamber.getNearbyPedestals());
            long moved = reclaimStack(player, grid, () -> chamber.getItem(0), stack ->
                    chamber.removeItemNoUpdate(0), stack -> chamber.setItem(0, stack));
            if (moved < 0) return reclaimFailed(returned);
            returned += moved;
        } else if (machine instanceof ScribesTile) {
            ScribesTile table = scribesTile(level, position);
            if (table == null) return new MachineExecutor.ReclaimResult(true, "", 0);
            if (!force && (table.crafting || !table.consumedStacks.isEmpty())) {
                return new MachineExecutor.ReclaimResult(true, "", 0);
            }
            long moved = 0;
            for (ItemStack stack : new ArrayList<>(table.consumedStacks)) {
                if (stack.isEmpty()) continue;
                if (AeStorageAccess.insert(grid, stack, stack.getCount(), true, player)
                        != stack.getCount()) {
                    return reclaimFailed(returned + moved);
                }
                moved += AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
            }
            table.consumedStacks.clear();
            table.crafting = false;
            return new MachineExecutor.ReclaimResult(true, "", returned + moved);
        } else {
            return new MachineExecutor.ReclaimResult(true, "", 0);
        }
        for (ArcanePedestalTile pedestal : pedestals) {
            long moved = reclaimStack(player, grid, pedestal::getStack,
                    stack -> pedestal.setStack(ItemStack.EMPTY), pedestal::setStack);
            if (moved < 0) return reclaimFailed(returned);
            returned += moved;
        }
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }

    private static long reclaimStack(
            ServerPlayer player, IGrid grid,
            java.util.function.Supplier<ItemStack> source,
            java.util.function.Consumer<ItemStack> clear,
            java.util.function.Consumer<ItemStack> restore) {
        ItemStack stack = source.get().copy();
        if (stack.isEmpty()) return 0;
        if (AeStorageAccess.insert(grid, stack, stack.getCount(), true, player) != stack.getCount()) return -1;
        clear.accept(stack);
        long inserted = AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
        if (inserted != stack.getCount()) {
            AEItemKey key = AEItemKey.of(stack);
            if (inserted > 0 && key != null) AeStorageAccess.extract(grid, key, inserted, false, player);
            restore.accept(stack);
            return -1;
        }
        return inserted;
    }

    private static MachineExecutor.ReclaimResult reclaimFailed(long returned) {
        return new MachineExecutor.ReclaimResult(
                false, "order.recursivecraft.network_full", returned);
    }

    private static List<ArcanePedestalTile> pedestals(
            net.minecraft.world.level.Level level, List<BlockPos> positions) {
        if (level == null) return List.of();
        return positions.stream().map(level::getBlockEntity)
                .filter(ArcanePedestalTile.class::isInstance)
                .map(ArcanePedestalTile.class::cast).toList();
    }

    private static List<Chosen> chooseAll(
            ServerPlayer player, IGrid grid, List<Ingredient> ingredients,
            List<CraftResource> preferred) {
        Map<AEItemKey, Long> allocated = new LinkedHashMap<>();
        List<Chosen> result = new ArrayList<>();
        for (int index = 0; index < ingredients.size(); index++) {
            CraftResource wanted = index < preferred.size() ? preferred.get(index) : null;
            AEItemKey selected = AeStorageAccess.matching(grid, ingredients.get(index)).stream()
                    .filter(value -> wanted == null || wanted.equals(CraftResource.item(value.key().getReadOnlyStack())))
                    .filter(value -> value.amount() > allocated.getOrDefault(value.key(), 0L))
                    .map(AeStorageAccess.AvailableItem::key).findFirst().orElse(null);
            if (selected == null) return null;
            allocated.merge(selected, 1L, Long::sum);
            result.add(new Chosen(selected, selected.toStack().copyWithCount(1)));
        }
        return result;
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
            long taken = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (taken != entry.getValue()) {
                if (taken > 0) extracted.put(entry.getKey(), taken);
                extracted.forEach((key, amount) -> AeStorageAccess.insert(grid, key, amount, false, player));
                return false;
            }
            extracted.put(entry.getKey(), taken);
        }
        return true;
    }

    private static MachineExecutor.FeedResult rollbackArs(
            ServerPlayer player, IGrid grid, BlockEntity machine,
            List<ArcanePedestalTile> pedestals, String message) {
        ItemStack central;
        if (machine instanceof EnchantingApparatusTile apparatus) {
            // Clear the craft flag first, otherwise removeItemNoUpdate() refuses to hand the
            // reagent back while the tile still believes it is crafting.
            apparatus.isCrafting = false;
            central = apparatus.removeItemNoUpdate(0);
        } else if (machine instanceof ImbuementTile chamber) {
            central = chamber.removeItemNoUpdate(0);
        } else {
            central = ItemStack.EMPTY;
        }
        if (!central.isEmpty()) AeStorageAccess.insert(grid, central, central.getCount(), false, player);
        for (ArcanePedestalTile pedestal : pedestals) {
            ItemStack stack = pedestal.getStack().copy();
            pedestal.setStack(ItemStack.EMPTY);
            if (!stack.isEmpty()) AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
        }
        return MachineExecutor.FeedResult.retryable(message);
    }

    private static boolean canReturn(
            ServerPlayer player, IGrid grid, ItemStack output, List<ItemStack> returns) {
        if (AeStorageAccess.insert(grid, output, output.getCount(), true, player) != output.getCount()) return false;
        for (ItemStack stack : returns) {
            if (AeStorageAccess.insert(grid, stack, stack.getCount(), true, player) != stack.getCount()) return false;
        }
        return true;
    }

    private static void restoreMachine(BlockEntity machine, ItemStack stack) {
        if (machine instanceof EnchantingApparatusTile apparatus) apparatus.setStack(stack);
        else if (machine instanceof ImbuementTile chamber) chamber.setItem(0, stack);
    }

    private record Chosen(AEItemKey key, ItemStack stack) {
        private Chosen {
            stack = stack.copy();
        }
    }
}
