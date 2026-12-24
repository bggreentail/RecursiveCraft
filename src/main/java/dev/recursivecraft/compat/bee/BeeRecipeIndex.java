package dev.recursivecraft.compat.bee;

import appeng.api.stacks.AEItemKey;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.common.recipe.AdvancedBeehiveRecipe;
import cy.jdkdigital.productivebees.common.recipe.CentrifugeRecipe;
import cy.jdkdigital.productivebees.init.ModRecipeTypes;
import cy.jdkdigital.productivebees.util.BeeHelper;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import org.jetbrains.annotations.Nullable;

public final class BeeRecipeIndex {
    private static RecipeManager cachedManager;

    /** 物品 + 组件 → 离心配方。 */
    private static Map<AEItemKey, RecipeHolder<CentrifugeRecipe>> centrifugeByStack = Map.of();
    /** 蜂种 id → 蜂箱产出配方。 */
    private static Map<String, RecipeHolder<AdvancedBeehiveRecipe>> produceByType = Map.of();

    /** 索引没兜住时的兜底扫描结论（含空结论），按同一个键只扫一次。 */
    private static final Map<AEItemKey, Optional<RecipeHolder<CentrifugeRecipe>>> centrifugeScanned =
            new HashMap<>();
    private static final Map<String, Optional<RecipeHolder<AdvancedBeehiveRecipe>>> produceScanned =
            new HashMap<>();

    private BeeRecipeIndex() {
    }

    /** 离心配方：配方认这个输入就返回它，认不了返回 {@code null}。 */
    @Nullable
    public static RecipeHolder<CentrifugeRecipe> centrifuge(ServerLevel level, ItemStack input) {
        if (input == null || input.isEmpty()) return null;
        ensure(level);
        AEItemKey key = AEItemKey.of(input);
        if (key == null) return scanCentrifuge(level, input);
        RecipeHolder<CentrifugeRecipe> indexed = centrifugeByStack.get(key);
        // 命中也要复核：索引只保证「这条配方枚举过这个键」
        if (indexed != null && indexed.value().ingredient.test(input)) return indexed;
        Optional<RecipeHolder<CentrifugeRecipe>> known = centrifugeScanned.get(key);
        if (known == null) {
            known = Optional.ofNullable(scanCentrifuge(level, input));
            centrifugeScanned.put(key, known);
        }
        return known.orElse(null);
    }

    /** 蜂箱产出配方：命中不了返回 {@code null}。 */
    @Nullable
    public static RecipeHolder<AdvancedBeehiveRecipe> produce(ServerLevel level, String beeType) {
        if (beeType == null) return null;
        ensure(level);
        RecipeHolder<AdvancedBeehiveRecipe> indexed = produceByType.get(beeType);
        if (indexed != null) return indexed;
        Optional<RecipeHolder<AdvancedBeehiveRecipe>> known = produceScanned.get(beeType);
        if (known == null) {
            known = Optional.ofNullable(scanProduce(level, beeType));
            produceScanned.put(beeType, known);
        }
        return known.orElse(null);
    }

    /** 手动作废（夹具 / 调试用；正常情况下换 RecipeManager 实例就够了）。 */
    public static void invalidate() {
        cachedManager = null;
    }

    private static void ensure(ServerLevel level) {
        RecipeManager manager = level.getRecipeManager();
        if (manager == cachedManager) return;
        cachedManager = manager;
        centrifugeScanned.clear();
        produceScanned.clear();

        Map<AEItemKey, RecipeHolder<CentrifugeRecipe>> byStack = new HashMap<>();
        for (RecipeHolder<CentrifugeRecipe> holder : manager.getAllRecipesFor(
                ModRecipeTypes.CENTRIFUGE_TYPE.get())) {
            ItemStack[] accepted;
            try {
                accepted = holder.value().ingredient.getItems();
            } catch (RuntimeException unsupported) {
                // 枚举不出来的自定义 Ingredient：交给 centrifuge(...) 的兜底扫描
                continue;
            }
            for (ItemStack stack : accepted) {
                if (stack.isEmpty()) continue;
                AEItemKey key = AEItemKey.of(stack);
                if (key != null) byStack.putIfAbsent(key, holder);
            }
        }
        centrifugeByStack = Map.copyOf(byStack);

        Map<String, RecipeHolder<AdvancedBeehiveRecipe>> byType = new HashMap<>();
        for (RecipeHolder<AdvancedBeehiveRecipe> holder : manager.getAllRecipesFor(
                ModRecipeTypes.ADVANCED_BEEHIVE_TYPE.get())) {
            BeeIngredient ingredient;
            try {
                ingredient = holder.value().ingredient.get();
            } catch (RuntimeException failure) {
                continue;
            }
            if (ingredient == null || ingredient.getBeeType() == null) continue;
            byType.putIfAbsent(ingredient.getBeeType().toString(), holder);
        }
        produceByType = Map.copyOf(byType);
    }

    @Nullable
    private static RecipeHolder<CentrifugeRecipe> scanCentrifuge(ServerLevel level, ItemStack input) {
        for (RecipeHolder<CentrifugeRecipe> holder : level.getRecipeManager().getAllRecipesFor(
                ModRecipeTypes.CENTRIFUGE_TYPE.get())) {
            if (holder.value().ingredient.test(input)) return holder;
        }
        return null;
    }

    @Nullable
    private static RecipeHolder<AdvancedBeehiveRecipe> scanProduce(ServerLevel level, String beeType) {
        var inventory = new BeeHelper.IdentifierInventory(beeType);
        for (RecipeHolder<AdvancedBeehiveRecipe> holder : level.getRecipeManager().getAllRecipesFor(
                ModRecipeTypes.ADVANCED_BEEHIVE_TYPE.get())) {
            if (holder.value().matches(inventory, level)) return holder;
        }
        return null;
    }
}
