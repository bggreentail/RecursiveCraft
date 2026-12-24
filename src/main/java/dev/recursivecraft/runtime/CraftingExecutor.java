package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;

final class CraftingExecutor {
    private CraftingExecutor() {
    }

    static Attempt craftOne(
            ServerPlayer player, IGrid grid, RecipeHolder<?> holder,
            List<CraftResource> preferredIngredients) {
        return craftBatch(player, grid, holder, preferredIngredients, 1).attempt();
    }

    /**
     * Whether the recipe is a plain linear crafting recipe that can be batched in one transaction.
     *
     * <p>Deliberately an {@code instanceof} test rather than an exact class comparison. Mods rewrite
     * ordinary workbench recipes into subclasses at load time — Mystical Agriculture's data pack turns
     * every shaped recipe whose key is a tag into {@code ShapedTagRecipe extends ShapedNoMirrorRecipe
     * extends ShapedRecipe} (that is how the infusion crystal essence recipes are declared). An exact
     * {@code getClass() == ShapedRecipe.class} test silently pushed all of those onto the single-craft
     * path, so the planning tree could never craft them faster than one at a time.
     *
     * <p>The checks that actually make batching safe stay where they are: no synthetic fluid container
     * slots, no container/tool remainders, and the output must not feed back into the inputs.
     */
    static boolean plainRecipe(RecipeHolder<?> holder) {
        if (holder == null) return false;
        return holder.value() instanceof ShapedRecipe
                || holder.value() instanceof net.minecraft.world.item.crafting.ShapelessRecipe;
    }

    record BatchAttempt(Attempt attempt, long operations) {
        static BatchAttempt failed(String message) { return new BatchAttempt(Attempt.failed(message), 0); }
    }

    static BatchAttempt craftBatch(
            ServerPlayer player, IGrid grid, RecipeHolder<?> holder,
            List<CraftResource> preferredIngredients, long requestedOperations) {
        if (!(holder.value() instanceof CraftingRecipe recipe)) {
            return BatchAttempt.failed("order.recursivecraft.recipe_unavailable");
        }
        Prepared prepared = prepare(grid, recipe, player.serverLevel(), player, preferredIngredients);
        if (prepared == null) {
            return BatchAttempt.failed("order.recursivecraft.waiting_inputs");
        }
        ItemStack output;
        NonNullList<ItemStack> remainders;
        try {
            output = recipe.assemble(prepared.input(), player.registryAccess());
            remainders = recipe.getRemainingItems(prepared.input());
        } catch (RuntimeException exception) {
            return BatchAttempt.failed("order.recursivecraft.recipe_failed");
        }
        if (output.isEmpty()) {
            return BatchAttempt.failed("order.recursivecraft.recipe_failed");
        }

        Map<AEKey, Long> consumed = new LinkedHashMap<>();
        prepared.consumptions().forEach(value -> {
            if (value != null) consumed.merge(value.key(), value.amount(), Long::sum);
        });
        Map<AEItemKey, Long> returned = new LinkedHashMap<>();
        add(returned, output);
        for (int slot = 0; slot < remainders.size(); slot++) {
            // A fluid supplied directly from AE is materialized as a temporary
            // filled bucket only for recipe matching. Its empty-container
            // remainder must not be created from nothing.
            if (!prepared.syntheticContainerSlots().contains(slot)) add(returned, remainders.get(slot));
        }

        // Exact vanilla classes, no returns and no self-feeding output: one validated bulk transaction.
        boolean batchSafe = plainRecipe(holder) && prepared.syntheticContainerSlots().isEmpty()
                && remainders.stream().allMatch(ItemStack::isEmpty)
                && !consumed.containsKey(AEItemKey.of(output));
        if (batchSafe) {
            var batch = dev.recursivecraft.planner.BatchCrafting.execute(consumed, (AEKey) AEItemKey.of(output),
                    output.getCount(), requestedOperations,
                    new dev.recursivecraft.planner.BatchCrafting.Storage<AEKey>() {
                        @Override public long extract(AEKey key, long amount, boolean simulate) {
                            return AeStorageAccess.extract(grid, key, amount, simulate, player);
                        }
                        @Override public long insert(AEKey key, long amount, boolean simulate) {
                            return AeStorageAccess.insert(grid, key, amount, simulate, player);
                        }
                    });
            return batch.operations() > 0 ? new BatchAttempt(Attempt.succeeded(output), batch.operations())
                    : BatchAttempt.failed("order.recursivecraft." + batch.error());
        }

        long completedOperations=1;
        if(requestedOperations>1&&prepared.syntheticContainerSlots().isEmpty()){
            var sequence=toolSequence(player,grid,recipe,prepared,output,remainders,requestedOperations);
            if(sequence!=null){
                consumed.clear();consumed.putAll(sequence.consumed());
                returned.clear();returned.put(AEItemKey.of(output),(long)output.getCount()*sequence.operations());
                remainders=sequence.remainders();for(var remainder:remainders)add(returned,remainder);
                completedOperations=sequence.operations();
            }
        }

        for (var entry : consumed.entrySet()) {
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player) != entry.getValue()) {
                return BatchAttempt.failed("order.recursivecraft.waiting_inputs");
            }
        }
        for (var entry : returned.entrySet()) {
            if (AeStorageAccess.insert(grid, entry.getKey(), entry.getValue(), true, player) != entry.getValue()) {
                return BatchAttempt.failed("order.recursivecraft.network_full");
            }
        }

        Map<AEKey, Long> extracted = new LinkedHashMap<>();
        for (var entry : consumed.entrySet()) {
            long taken = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (taken != entry.getValue()) {
                if (taken > 0) extracted.put(entry.getKey(), taken);
                rollback(grid, player, extracted);
                return BatchAttempt.failed("order.recursivecraft.inputs_changed");
            }
            extracted.put(entry.getKey(), taken);
        }

        Map<AEItemKey, Long> inserted = new LinkedHashMap<>();
        for (var entry : returned.entrySet()) {
            long accepted = AeStorageAccess.insert(grid, entry.getKey(), entry.getValue(), false, player);
            if (accepted != entry.getValue()) {
                if (accepted > 0) inserted.put(entry.getKey(), accepted);
                inserted.forEach((key, amount) -> AeStorageAccess.extract(grid, key, amount, false, player));
                rollback(grid, player, extracted);
                return BatchAttempt.failed("order.recursivecraft.transaction_rolled_back");
            }
            inserted.put(entry.getKey(), accepted);
        }
        List<ItemStack> nonPrimaryReturns = new ArrayList<>();
        for (int slot = 0; slot < remainders.size(); slot++) {
            if (!prepared.syntheticContainerSlots().contains(slot) && !remainders.get(slot).isEmpty()) {
                nonPrimaryReturns.add(remainders.get(slot).copy());
            }
        }
        return new BatchAttempt(Attempt.succeeded(output, nonPrimaryReturns), completedOperations);
    }

    private record ToolSequence(long operations,Map<AEKey,Long> consumed,NonNullList<ItemStack> remainders){}
    /** Retained tools stay in a local crafting grid for the admitted batch. Every
     * operation still calls the recipe, so damage, breakage and special remainders
     * are real; only repeated AE withdrawal/reinsertion is removed. */
    private static ToolSequence toolSequence(ServerPlayer player,IGrid grid,CraftingRecipe recipe,Prepared prepared,
            ItemStack output,NonNullList<ItemStack> firstRemainders,long requested){
        var input=prepared.input();int size=input.size();
        if(firstRemainders.size()!=size||prepared.consumptions().size()!=size)return null;
        var reusable=new boolean[size];var fixed=new LinkedHashMap<AEKey,Long>();var each=new LinkedHashMap<AEKey,Long>();boolean found=false;
        for(int i=0;i<size;i++){
            var before=input.getItem(i);var after=firstRemainders.get(i);var consumption=prepared.consumptions().get(i);
            if(!after.isEmpty()){
                if(before.isEmpty()||after.getCount()!=1||!ItemStack.isSameItem(before,after))return null;
                reusable[i]=true;found=true;
            }
            if(consumption!=null)(reusable[i]?fixed:each).merge(consumption.key(),consumption.amount(),Long::sum);
        }
        if(!found||each.isEmpty()||each.containsKey(AEItemKey.of(output)))return null;
        long limit=Math.min(requested,512);
        for(var entry:each.entrySet()){
            long needed=safeMultiply(entry.getValue(),limit);
            long fixedAmount=fixed.getOrDefault(entry.getKey(),0L);
            long query=needed>Long.MAX_VALUE-fixedAmount?Long.MAX_VALUE:needed+fixedAmount;
            long available=AeStorageAccess.extract(grid,entry.getKey(),query,true,player)-fixedAmount;
            limit=Math.min(limit,Math.max(0,available)/entry.getValue());
        }
        if(limit<2)return null;
        long operations=1;var last=firstRemainders;long deadline=System.nanoTime()+2_000_000L;
        while(operations<limit&&System.nanoTime()<deadline){
            var slots=new ArrayList<ItemStack>();boolean broken=false;
            for(int i=0;i<size;i++){
                var stack=reusable[i]?last.get(i):input.getItem(i);
                if(reusable[i]&&stack.isEmpty()){broken=true;break;}slots.add(stack.copy());
            }
            if(broken)break;
            var next=CraftingInput.of(input.width(),input.height(),slots);
            try{
                if(!recipe.matches(next,player.serverLevel()))break;
                var product=recipe.assemble(next,player.registryAccess());
                if(!ItemStack.isSameItemSameComponents(product,output)||product.getCount()!=output.getCount())break;
                var remains=recipe.getRemainingItems(next);boolean compatible=remains.size()==size;
                if(compatible)for(int i=0;i<size;i++){
                    var remainder=remains.get(i);
                    if(!reusable[i]&&!remainder.isEmpty()||reusable[i]&&!remainder.isEmpty()&&(remainder.getCount()!=1||!ItemStack.isSameItem(input.getItem(i),remainder))){compatible=false;break;}
                }
                if(!compatible)break;last=remains;operations++;
            }catch(RuntimeException unsupported){break;}
        }
        var consumed=new LinkedHashMap<AEKey,Long>(fixed);for(var entry:each.entrySet())consumed.merge(entry.getKey(),entry.getValue()*operations,Long::sum);
        return new ToolSequence(operations,consumed,last);
    }

    private static Prepared prepare(
            IGrid grid, CraftingRecipe recipe, ServerLevel level, ServerPlayer player,
            List<CraftResource> preferredIngredients) {
        // A tool's component key changes after every use. AE's cached inventory can
        // still advertise the previous damage value during the same server tick.
        var liveItems = new ArrayList<AeStorageAccess.AvailableItem>();
        var privateItems = OrderSandbox.snapshot(grid);
        if (privateItems != null) {
            for (var entry : privateItems.entrySet())
                if (entry.getKey() instanceof AEItemKey key && entry.getValue() > 0)
                    liveItems.add(new AeStorageAccess.AvailableItem(key, entry.getValue()));
        } else for (var entry : grid.getStorageService().getInventory().getAvailableStacks())
            if (entry.getKey() instanceof AEItemKey key && entry.getLongValue() > 0)
                liveItems.add(new AeStorageAccess.AvailableItem(key, entry.getLongValue()));
        liveItems.sort(java.util.Comparator.comparingLong(AeStorageAccess.AvailableItem::amount).reversed());
        List<ItemStack> chosen = new ArrayList<>();
        List<Consumption> consumptions = new ArrayList<>();
        Map<AEKey, Long> allocated = new LinkedHashMap<>();
        java.util.Set<Integer> syntheticContainerSlots = new java.util.HashSet<>();
        int preferredIndex = 0;
        int slot = 0;
        List<Ingredient> sourceIngredients = net.neoforged.fml.ModList.get().isLoaded("occultism")
                && dev.recursivecraft.minecraft.OccultismBookRecipes.supports(recipe)
                        ? dev.recursivecraft.minecraft.OccultismBookRecipes.ingredients(preferredIngredients)
                        : recipe.getIngredients();
        var dynamicIngredients = dev.recursivecraft.minecraft.DynamicCraftingRecipeSupport.ingredients(
                recipe, preferredIngredients, player.registryAccess());
        if (dynamicIngredients != null) {
            if (dynamicIngredients.isEmpty()) return null;
            sourceIngredients = dynamicIngredients;
        }
        for (Ingredient ingredient : sourceIngredients) {
            if (ingredient.isEmpty()) {
                chosen.add(ItemStack.EMPTY);
                consumptions.add(null);
                slot++;
                continue;
            }
            CraftResource preferred = preferredIndex < preferredIngredients.size()
                    ? preferredIngredients.get(preferredIndex) : null;
            preferredIndex++;

            if (preferred != null && preferred.kind() == CraftResource.Kind.FLUID) {
                var fluid = BuiltInRegistries.FLUID.get(preferred.id());
                ItemStack bucket = fluid == null ? ItemStack.EMPTY : fluid.getBucket().getDefaultInstance();
                AEKey key = AeStorageAccess.key(preferred);
                long needed = 1_000;
                long alreadyAllocated = allocated.getOrDefault(key, 0L);
                boolean directFluid = key != null && AeStorageAccess.extract(
                        grid, key, alreadyAllocated + needed, true, player) >= alreadyAllocated + needed;
                AEItemKey filledBucket = AEItemKey.of(bucket);
                long allocatedBuckets = filledBucket == null
                        ? 0 : allocated.getOrDefault(filledBucket, 0L);
                boolean containerFluid = !directFluid && filledBucket != null
                        && AeStorageAccess.filledBucket(preferred) == bucket.getItem()
                        && AeStorageAccess.extract(grid, filledBucket, allocatedBuckets + 1, true, player)
                                >= allocatedBuckets + 1;
                if (bucket.isEmpty() || bucket.is(Items.AIR) || !ingredient.test(bucket)
                        || !directFluid && !containerFluid) {
                    return null;
                }
                chosen.add(bucket.copyWithCount(1));
                if (directFluid) {
                    consumptions.add(new Consumption(key, needed));
                    allocated.merge(key, needed, Long::sum);
                    syntheticContainerSlots.add(slot);
                } else {
                    consumptions.add(new Consumption(filledBucket, 1));
                    allocated.merge(filledBucket, 1L, Long::sum);
                }
                slot++;
                continue;
            }
            AEItemKey selected = null;
            for (AeStorageAccess.AvailableItem candidate : liveItems) {
                if (!ingredient.test(candidate.key().getReadOnlyStack())) continue;
                CraftResource candidateResource = CraftResource.item(candidate.key().getReadOnlyStack());
                if ((preferred == null || ItemComponentMode.matches(preferred, candidateResource,
                        OrderSandbox.ignoreItemComponents()))
                        && candidate.amount() > allocated.getOrDefault(candidate.key(), 0L)) {
                    selected = candidate.key();
                    break;
                }
            }
            if (selected == null) return null;
            allocated.merge(selected, 1L, Long::sum);
            consumptions.add(new Consumption(selected, 1));
            chosen.add(selected.toStack());
            slot++;
        }
        CraftingInput input = matchingInput(recipe, chosen, level);
        // Empty shaped-recipe slots use null placeholders so that the chosen keys stay
        // aligned with CraftingInput. List.copyOf rejects null and crashed the server
        // on ordinary shaped recipes such as a piston.
        return input == null ? null
                : new Prepared(input,
                        java.util.Collections.unmodifiableList(new ArrayList<>(consumptions)),
                        java.util.Set.copyOf(syntheticContainerSlots));
    }

    private static CraftingInput matchingInput(CraftingRecipe recipe, List<ItemStack> chosen, ServerLevel level) {
        if (chosen.size() > 9) return null;
        if (recipe instanceof ShapedRecipe shaped) {
            CraftingInput input = input(shaped.getWidth(), shaped.getHeight(), chosen);
            if (recipe.matches(input, level)) return input;
        }
        for (int width = 1; width <= 3; width++) {
            int height = (chosen.size() + width - 1) / width;
            if (height >= 1 && height <= 3) {
                CraftingInput input = input(width, height, chosen);
                if (recipe.matches(input, level)) return input;
            }
        }
        return null;
    }

    private static CraftingInput input(int width, int height, List<ItemStack> chosen) {
        List<ItemStack> slots = new ArrayList<>(chosen);
        while (slots.size() < width * height) slots.add(ItemStack.EMPTY);
        return CraftingInput.of(width, height, slots);
    }

    private static void add(Map<AEItemKey, Long> values, ItemStack stack) {
        AEItemKey key = AEItemKey.of(stack);
        if (key != null) values.merge(key, (long) stack.getCount(), Long::sum);
    }

    private static void rollback(IGrid grid, ServerPlayer player, Map<AEKey, Long> extracted) {
        extracted.forEach((key, amount) -> AeStorageAccess.insert(grid, key, amount, false, player));
    }

    private static long safeMultiply(long left, long right) {
        return left <= 0 || right <= 0 ? 0
                : left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    record Attempt(boolean success, String message, ItemStack output, List<ItemStack> returns) {
        Attempt {
            output = output.copy();
            returns = returns.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
        }

        static Attempt succeeded(ItemStack output) { return succeeded(output, List.of()); }
        static Attempt succeeded(ItemStack output, List<ItemStack> returns) {
            return new Attempt(true, "", output, returns);
        }
        static Attempt failed(String message) {
            return new Attempt(false, message, ItemStack.EMPTY, List.of());
        }
    }

    private record Prepared(
            CraftingInput input, List<Consumption> consumptions,
            java.util.Set<Integer> syntheticContainerSlots) {
    }

    private record Consumption(AEKey key, long amount) {
    }
}
