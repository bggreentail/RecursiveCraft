package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.FoodRecipeWinnerAccess;
import net.minecraft.world.item.crafting.RecipeManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;
@Pseudo @Mixin(targets={"vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity","vectorwing.farmersdelight.common.block.entity.CuttingBoardBlockEntity"},remap=false)
interface FoodRecipeWinnerMixin extends FoodRecipeWinnerAccess {
    @Accessor("quickCheck") RecipeManager.CachedCheck<?,?> recursivecraft$recipeCheck();
}
