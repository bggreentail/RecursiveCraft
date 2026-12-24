package dev.recursivecraft.mixin;
import dev.recursivecraft.minecraft.ToasterIngredientAccess;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;
@Pseudo @Mixin(targets="net.blay09.mods.cookingforblockheads.recipe.ToasterRecipe",remap=false)
interface FoodToasterIngredientMixin extends ToasterIngredientAccess {
    @Accessor("ingredient") Ingredient recursivecraft$ingredient();
}
