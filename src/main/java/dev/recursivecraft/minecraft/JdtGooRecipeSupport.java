package dev.recursivecraft.minecraft;

import com.direwolf20.justdirethings.datagen.recipes.GooSpreadRecipe;
import com.direwolf20.justdirethings.datagen.recipes.GooSpreadRecipeTag;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Optional Just Dire Things decoder for goo spread recipes.
 *
 * <p>JDT models these as block-to-block conversions and its {@code getResultItem()} deliberately
 * returns {@link ItemStack#EMPTY}, so the generic decoder would throw them away. Both the plain and
 * the tag flavoured recipe types are decoded here; they are separate recipe types in JDT but drive
 * the same goo block.
 */
public final class JdtGooRecipeSupport {
    private static final String SPREAD = dev.recursivecraft.runtime.JustDireGooCompat.SPREAD_FAMILY;
    private static final String SPREAD_TAG = dev.recursivecraft.runtime.JustDireGooCompat.SPREAD_TAG_FAMILY;

    private JdtGooRecipeSupport() {
    }

    /**
     * Detection deliberately works off the registered recipe type ids rather than JDT classes, so it
     * stays safe to call while justdirethings is absent.
     */
    public static boolean supports(RecipeHolder<?> holder) {
        if (holder == null) return false;
        RecipeType<?> type = holder.value().getType();
        ResourceLocation id = BuiltInRegistries.RECIPE_TYPE.getKey(type);
        return id != null && (id.toString().equals(SPREAD) || id.toString().equals(SPREAD_TAG));
    }

    /** The input block the goo has to be given, as the item that represents it. */
    public static ItemStack inputStack(RecipeHolder<?> holder) {
        return blockItem(inputState(holder));
    }

    /** The exact block state the executor must place on a face. */
    public static BlockState inputState(RecipeHolder<?> holder) {
        Object value = holder == null ? null : holder.value();
        if (value instanceof GooSpreadRecipe recipe) return recipe.getInput();
        if (value instanceof GooSpreadRecipeTag recipe) {
            // Tag flavoured recipes accept any block in the tag, so place the first one that has an item.
            for (Holder<Block> candidate : BuiltInRegistries.BLOCK.getTagOrEmpty(recipe.getInput().getTag())) {
                BlockState state = candidate.value().defaultBlockState();
                if (!blockItem(state).isEmpty()) return state;
            }
            return null;
        }
        return null;
    }

    /** The block state the goo turns the input into. */
    public static BlockState outputState(RecipeHolder<?> holder) {
        Object value = holder == null ? null : holder.value();
        if (value instanceof GooSpreadRecipe recipe) return recipe.getOutput();
        if (value instanceof GooSpreadRecipeTag recipe) return recipe.getOutput();
        return null;
    }

    public static List<RecipeSpec<CraftResource>> specsFor(
            RecipeHolder<?> holder, HolderLookup.Provider registries) {
        if (!supports(holder)) return List.of();
        Object value = holder.value();
        List<CraftResource> alternatives;
        if (value instanceof GooSpreadRecipe recipe) {
            alternatives = single(blockItem(recipe.getInput()));
        } else if (value instanceof GooSpreadRecipeTag recipe) {
            alternatives = taggedBlockItems(recipe.getInput().getTag());
        } else {
            return List.of();
        }
        BlockState produced = outputState(holder);
        // 凝胶是把输入方块**换成产物方块**，而收取时是**破坏该方块拿掉落**——所以规划的产物必须是
        // 掉落物本身。用方块本体建模会让规划树停在方块形态（例如「粗苍穹晶矿簇」），
        // 于是下游材料（例如「苍穹晶」）永远算不到。数量取多次采样的最小值，规划偏保守。
        ItemStack output = BlockDrops.primary(dev.recursivecraft.minecraft.ServerLevelHint.get(), produced);
        if (output.isEmpty()) output = blockItem(produced);
        CraftResource result = CraftResource.item(output);
        if (output.isEmpty() || result == null || alternatives.isEmpty()) return List.of();
        // A recipe whose input and output are the very same state would make the placed input
        // indistinguishable from a finished product, so it cannot be automated safely.
        BlockState in = inputState(holder);
        if (in != null && in.equals(produced)) return List.of();
        // One placed input block yields the output block's drops.
        List<RecipeSpec.IngredientSpec<CraftResource>> inputs = List.of(
                new RecipeSpec.IngredientSpec<>(alternatives, 1, 1));
        return List.of(new RecipeSpec<>(
                holder.id().toString(), result, output.getCount(), inputs));
    }

    /**
     * 哪个产物方块「破坏后能掉落该物品」。
     *
     * <p>收取时要靠它找到已完成的面：规划产物是掉落物（例如苍穹晶），而世界里站着的是产物方块
     * （例如粗苍穹晶矿簇），只能反查。
     */
    public static BlockState outputBlockDropping(ServerLevel level, ItemStack item) {
        if (level == null || item.isEmpty()) return null;
        for (RecipeHolder<?> holder : gooRecipes(level)) {
            BlockState out = outputState(holder);
            if (out != null && dropsMatch(level, out, item)) return out;
        }
        return null;
    }

    /** 方块破坏后的掉落是否就是这个物品（掉落建模不出来时退回「方块本体」口径）。 */
    private static boolean dropsMatch(ServerLevel level, BlockState out, ItemStack item) {
        ItemStack drop = BlockDrops.primary(level, out);
        return !drop.isEmpty() ? ItemStack.isSameItem(drop, item)
                : out.getBlock().asItem() == item.getItem();
    }

    /**
     * True when the block is the input or the output of some goo recipe. Reclaim only ever breaks
     * blocks that pass this test, so a player's own building next to a goo is never touched.
     */
    public static boolean isGooRelated(ServerLevel level, BlockState state) {
        if (level == null || state == null) return false;
        for (RecipeHolder<?> holder : gooRecipes(level)) {
            BlockState in = inputState(holder);
            if (in != null && in.getBlock() == state.getBlock()) return true;
            BlockState out = outputState(holder);
            if (out != null && out.getBlock() == state.getBlock()) return true;
        }
        return false;
    }

    /**
     * Input block states whose goo recipe produces that item. Collect uses this to tell "a face still
     * working on our order" apart from "a block the player put there", without ever touching the latter.
     */
    public static List<BlockState> inputsProducing(ServerLevel level, ItemStack outputItem) {
        List<BlockState> result = new ArrayList<>();
        if (level == null || outputItem.isEmpty()) return result;
        for (RecipeHolder<?> holder : gooRecipes(level)) {
            BlockState out = outputState(holder);
            if (out == null || !dropsMatch(level, out, outputItem)) continue;
            BlockState in = inputState(holder);
            if (in != null && !result.contains(in)) result.add(in);
        }
        return result;
    }

    /** Every goo recipe loaded on the server, plain and tag flavoured. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List<RecipeHolder<?>> gooRecipes(ServerLevel level) {
        List<RecipeHolder<?>> result = new ArrayList<>();
        for (RecipeType<?> type : gooRecipeTypes()) {
            if (type == null) continue;
            for (Object holder : level.getRecipeManager().getAllRecipesFor((RecipeType) type)) {
                result.add((RecipeHolder<?>) holder);
            }
        }
        return result;
    }

    private static List<RecipeType<?>> gooRecipeTypes() {
        List<RecipeType<?>> types = new ArrayList<>(2);
        types.add(BuiltInRegistries.RECIPE_TYPE.get(ResourceLocation.parse(SPREAD)));
        types.add(BuiltInRegistries.RECIPE_TYPE.get(ResourceLocation.parse(SPREAD_TAG)));
        return types;
    }

    /** Tier gate for a goo recipe, or 0 when the holder is not a goo recipe. */
    public static int tierRequirement(RecipeHolder<?> holder) {
        if (!supports(holder)) return 0;
        Object value = holder.value();
        if (value instanceof GooSpreadRecipe recipe) return recipe.getTierRequirement();
        if (value instanceof GooSpreadRecipeTag recipe) return recipe.getTierRequirement();
        return 0;
    }

    /** Ticks a single conversion takes, or 0 when unknown. */
    public static int craftingDuration(RecipeHolder<?> holder) {
        if (!supports(holder)) return 0;
        Object value = holder.value();
        if (value instanceof GooSpreadRecipe recipe) return recipe.getCraftingDuration();
        if (value instanceof GooSpreadRecipeTag recipe) return recipe.getCraftingDuration();
        return 0;
    }

    private static List<CraftResource> single(ItemStack stack) {
        CraftResource resource = CraftResource.item(stack);
        return resource == null ? List.of() : List.of(resource);
    }

    private static ItemStack blockItem(BlockState state) {
        return state == null || state.isAir() ? ItemStack.EMPTY : new ItemStack(state.getBlock());
    }

    private static List<CraftResource> taggedBlockItems(TagKey<Block> tag) {
        List<CraftResource> result = new ArrayList<>();
        for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(tag)) {
            CraftResource resource = CraftResource.item(new ItemStack(holder.value()));
            if (resource != null && !result.contains(resource)) result.add(resource);
        }
        return result;
    }
}
