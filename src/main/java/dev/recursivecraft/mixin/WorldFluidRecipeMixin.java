package dev.recursivecraft.mixin;

import appeng.recipes.transform.TransformLogic;
import appeng.recipes.transform.TransformRecipe;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.recursivecraft.runtime.WorldFluidInteraction;
import java.util.Collection;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Restrict only an active paid job; ordinary dropped items keep native recipe selection. */
@Mixin(value=TransformLogic.class,remap=false)
public abstract class WorldFluidRecipeMixin {
    @ModifyExpressionValue(method="tryTransform",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/item/crafting/RecipeManager;byType(Lnet/minecraft/world/item/crafting/RecipeType;)Ljava/util/Collection;"),require=1)
    private static Collection<RecipeHolder<TransformRecipe>> selectPaidRecipe(Collection<RecipeHolder<TransformRecipe>> original) {
        return WorldFluidInteraction.recipes(original);
    }
}
