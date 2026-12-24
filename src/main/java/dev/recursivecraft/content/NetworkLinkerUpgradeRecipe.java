package dev.recursivecraft.content;

import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;

/** Legacy serializer kept for old datapacks; upgrades now execute through a virtual order. */
public final class NetworkLinkerUpgradeRecipe extends CustomRecipe {
    private final NetworkLinkerUpgradeData.Upgrade upgrade;

    public NetworkLinkerUpgradeRecipe(CraftingBookCategory category, NetworkLinkerUpgradeData.Upgrade upgrade) {
        super(category);
        this.upgrade = upgrade;
    }

    @Override public boolean matches(CraftingInput input, net.minecraft.world.level.Level level) {
        return false;
    }

    @Override public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        return ItemStack.EMPTY;
    }

    @Override public boolean canCraftInDimensions(int width, int height) {
        return false;
    }

    @Override public RecipeSerializer<?> getSerializer() { return ModContent.linkerUpgradeSerializer(upgrade); }
}
