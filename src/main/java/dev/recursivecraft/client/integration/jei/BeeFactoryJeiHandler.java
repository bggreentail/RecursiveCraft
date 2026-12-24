package dev.recursivecraft.client.integration.jei;

import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredientFactory;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import cy.jdkdigital.productivebees.compat.jei.ProductiveBeesJeiPlugin;
import dev.recursivecraft.client.BeeBreedingFactoryScreen;
import dev.recursivecraft.content.BeeBreedingFactoryBlockEntity;
import dev.recursivecraft.content.BeeBreedingFactoryMenu;
import java.util.Optional;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.runtime.IClickableIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

public final class BeeFactoryJeiHandler
        implements IGuiContainerHandler<BeeBreedingFactoryScreen> {

    @Override
    public Optional<IClickableIngredient<?>> getClickableIngredientUnderMouse(
            IClickableIngredientFactory factory, BeeBreedingFactoryScreen screen,
            double mouseX, double mouseY) {
        int cell = screen.beeCellAtScreen(mouseX, mouseY);
        if (cell < 0 || cell >= BeeBreedingFactoryBlockEntity.BEE_SLOTS) return Optional.empty();
        ItemStack cage = screen.getMenu().slots
                .get(BeeBreedingFactoryBlockEntity.BEE_START + cell).getItem();
        BeeIngredient ingredient = ingredientOf(cage);
        if (ingredient == null) return Optional.empty();
        int[] rect = screen.cellScreenRect(BeeBreedingFactoryMenu.BLOCK_BEE_IN, cell);
        Optional<IClickableIngredient<BeeIngredient>> built =
                factory.createBuilder(ProductiveBeesJeiPlugin.BEE_INGREDIENT, ingredient)
                        .buildWithArea(new Rect2i(rect[0], rect[1], rect[2], rect[3]));
        return built.map(value -> (IClickableIngredient<?>) value);
    }

    /** 蜂笼 → JEI 的蜜蜂原料（拿不到返回 null）。 */
    private static BeeIngredient ingredientOf(ItemStack cage) {
        if (cage.isEmpty() || !(cage.getItem() instanceof BeeCage)) return null;
        String beeType = BeeCage.getBeeType(cage);
        if (beeType == null || beeType.isEmpty()) return null;
        ResourceLocation id = ResourceLocation.tryParse(beeType);
        if (id == null) return null;
        try {
            return BeeIngredientFactory.getIngredient(id).get();
        } catch (RuntimeException error) {
            return null;
        }
    }
}
