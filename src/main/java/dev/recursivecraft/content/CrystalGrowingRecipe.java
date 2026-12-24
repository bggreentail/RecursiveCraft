package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;
import java.util.Optional;

/** Datapack recipe for a retained farm seed, substrate and harvest output. */
public record CrystalGrowingRecipe(Ingredient seed, ItemStack result, Ingredient substrate,
                                   ResourceLocation displayBlock) implements Recipe<SingleRecipeInput> {
    public static final ResourceLocation DEFAULT_DISPLAY = ResourceLocation.withDefaultNamespace("amethyst_cluster");
    public static final MapCodec<CrystalGrowingRecipe> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Ingredient.CODEC_NONEMPTY.fieldOf("seed").forGetter(CrystalGrowingRecipe::seed),
            ItemStack.CODEC.fieldOf("result").forGetter(CrystalGrowingRecipe::result),
            Ingredient.CODEC_NONEMPTY.fieldOf("substrate").forGetter(CrystalGrowingRecipe::substrate),
            ResourceLocation.CODEC.optionalFieldOf("display_block", DEFAULT_DISPLAY).forGetter(CrystalGrowingRecipe::displayBlock)
    ).apply(instance, CrystalGrowingRecipe::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, CrystalGrowingRecipe> STREAM_CODEC = StreamCodec.composite(
            Ingredient.CONTENTS_STREAM_CODEC, CrystalGrowingRecipe::seed,
            ItemStack.STREAM_CODEC, CrystalGrowingRecipe::result,
            Ingredient.CONTENTS_STREAM_CODEC, CrystalGrowingRecipe::substrate,
            ResourceLocation.STREAM_CODEC, CrystalGrowingRecipe::displayBlock, CrystalGrowingRecipe::new);

    @Override public boolean matches(SingleRecipeInput input, Level level) { return seed.test(input.item()); }
    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) { return result.copy(); }
    @Override public boolean canCraftInDimensions(int width, int height) { return true; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) { return result.copy(); }
    @Override public RecipeSerializer<?> getSerializer() { return ModContent.CRYSTAL_GROWING_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return ModContent.CRYSTAL_GROWING_TYPE.get(); }
    @Override public boolean isSpecial() { return true; }

    public static final class Serializer implements RecipeSerializer<CrystalGrowingRecipe> {
        @Override public MapCodec<CrystalGrowingRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, CrystalGrowingRecipe> streamCodec() { return STREAM_CODEC; }
    }

    private static final ClassValue<Optional<java.lang.reflect.Method>> SEED_OUTPUT = new ClassValue<>() {
        @Override protected Optional<java.lang.reflect.Method> computeValue(Class<?> type) {
            try { return Optional.of(type.getMethod("getGrowTo")); }
            catch (ReflectiveOperationException exception) { return Optional.empty(); }
        }
    };

    /** AE2 Crystal Science exposes its actual output, including high-purity variants. */
    public static CrystalGrowingRecipe compat(Item item) {
        var id = BuiltInRegistries.ITEM.getKey(item);
        if (!id.getNamespace().equals("ae2cs")) return null;
        boolean isSeed = false;
        for (Class<?> type = item.getClass(); type != null; type = type.getSuperclass()) {
            if (type.getName().equals("io.github.lounode.ae2cs.common.item.CrystalSeedItem")) {
                isSeed = true;
                break;
            }
        }
        if (!isSeed) return null;
        try {
            var method = SEED_OUTPUT.get(item.getClass()).orElse(null);
            if (method == null || !(method.invoke(item) instanceof Item output) || output == Items.AIR) return null;
            return new CrystalGrowingRecipe(Ingredient.of(item), new ItemStack(output),
                    Ingredient.of(Items.WATER_BUCKET), DEFAULT_DISPLAY);
        } catch (ReflectiveOperationException exception) { return null; }
    }
}
