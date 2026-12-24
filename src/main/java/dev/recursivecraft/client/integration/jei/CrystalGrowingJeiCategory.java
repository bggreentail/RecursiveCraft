package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.content.CrystalGrowingRecipe;
import dev.recursivecraft.content.ModContent;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import java.util.ArrayList;
import java.util.List;

final class CrystalGrowingJeiCategory implements IRecipeCategory<CrystalGrowingRecipe> {
    static final RecipeType<CrystalGrowingRecipe> TYPE = RecipeType.create("recursivecraft", "crystal_growing", CrystalGrowingRecipe.class);
    private final IDrawable icon;
    CrystalGrowingJeiCategory(IGuiHelper helper) { icon = helper.createDrawableItemStack(ModContent.AUTO_FARM_ITEM.get().getDefaultInstance()); }
    @Override public RecipeType<CrystalGrowingRecipe> getRecipeType() { return TYPE; }
    @Override public Component getTitle() { return Component.translatable("recipe.recursivecraft.crystal_growing"); }
    @Override public IDrawable getIcon() { return icon; }
    @Override public int getWidth() { return 174; }
    @Override public int getHeight() { return 70; }
    @Override public void setRecipe(IRecipeLayoutBuilder builder, CrystalGrowingRecipe recipe, IFocusGroup focus) {
        builder.addInputSlot(8, 22).setStandardSlotBackground().addIngredients(recipe.seed());
        builder.addInputSlot(62, 22).setStandardSlotBackground().addIngredients(recipe.substrate());
        builder.addOutputSlot(146, 22).setStandardSlotBackground().addItemStack(recipe.result());
    }
    @Override public void draw(CrystalGrowingRecipe recipe, IRecipeSlotsView slots, GuiGraphics graphics, double x, double y) {
        var font = Minecraft.getInstance().font;
        graphics.drawString(font, Component.translatable("recipe.recursivecraft.crystal_seed"), 4, 4, 0xFF404040, false);
        graphics.drawString(font, Component.translatable("recipe.recursivecraft.crystal_substrate"), 57, 4, 0xFF404040, false);
        graphics.drawString(font, "→", 108, 27, 0xFF398F80, false);
        graphics.drawString(font, Component.translatable("recipe.recursivecraft.crystal_retained"), 4, 53, 0xFF606060, false);
    }
    static List<CrystalGrowingRecipe> recipes() {
        var level = Minecraft.getInstance().level;
        if (level == null) return List.of();
        var recipes = new ArrayList<>(level.getRecipeManager().getAllRecipesFor(ModContent.CRYSTAL_GROWING_TYPE.get())
                .stream().map(net.minecraft.world.item.crafting.RecipeHolder::value).toList());
        for (var item : BuiltInRegistries.ITEM) {
            var compatible = CrystalGrowingRecipe.compat(item);
            if (compatible != null && recipes.stream().noneMatch(recipe -> recipe.seed().test(item.getDefaultInstance()))) recipes.add(compatible);
        }
        return List.copyOf(recipes);
    }
}
