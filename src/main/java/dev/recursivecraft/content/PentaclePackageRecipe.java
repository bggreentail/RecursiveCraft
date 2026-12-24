package dev.recursivecraft.content;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.Level;

/** Visible in JEI, executable only by Recursive Craft's server-side planner. */
public record PentaclePackageRecipe(ResourceLocation pentacle, int bowls) implements Recipe<SingleRecipeInput> {
    public static final String FAMILY = "recursivecraft:pentacle_package";
    public static final MapCodec<PentaclePackageRecipe> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.fieldOf("pentacle").forGetter(PentaclePackageRecipe::pentacle),
            com.mojang.serialization.Codec.intRange(0,128).fieldOf("bowls").forGetter(PentaclePackageRecipe::bowls)
    ).apply(i, PentaclePackageRecipe::new));
    @Override public boolean matches(SingleRecipeInput input, Level level) { return false; }
    @Override public ItemStack assemble(SingleRecipeInput input, HolderLookup.Provider registries) { return ItemStack.EMPTY; }
    @Override public boolean canCraftInDimensions(int width, int height) { return false; }
    @Override public ItemStack getResultItem(HolderLookup.Provider registries) {
        var item = ModContent.PENTACLE_PACKAGES.get(pentacle.getPath());
        return item == null ? ItemStack.EMPTY : item.get().getDefaultInstance();
    }
    @Override public RecipeSerializer<?> getSerializer() { return ModContent.PENTACLE_PACKAGE_SERIALIZER.get(); }
    @Override public RecipeType<?> getType() { return ModContent.PENTACLE_PACKAGE_TYPE.get(); }
    @Override public boolean isSpecial() { return true; }
    public static final class Serializer implements RecipeSerializer<PentaclePackageRecipe> {
        @Override public MapCodec<PentaclePackageRecipe> codec() { return CODEC; }
        @Override public StreamCodec<RegistryFriendlyByteBuf, PentaclePackageRecipe> streamCodec() {
            return StreamCodec.composite(ResourceLocation.STREAM_CODEC, PentaclePackageRecipe::pentacle,
                    net.minecraft.network.codec.ByteBufCodecs.VAR_INT, PentaclePackageRecipe::bowls, PentaclePackageRecipe::new);
        }
    }
}
