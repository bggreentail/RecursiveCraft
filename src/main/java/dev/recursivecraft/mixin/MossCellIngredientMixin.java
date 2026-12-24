package dev.recursivecraft.mixin;

import dev.recursivecraft.storage.MossCellInventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A storage cell with resources must not be consumed as an ordinary recipe component. */
@Mixin(Ingredient.class)
public abstract class MossCellIngredientMixin {
    @Inject(method = "test(Lnet/minecraft/world/item/ItemStack;)Z", at = @At("HEAD"), cancellable = true, require = 1)
    private void preserveStoredResources(ItemStack stack, CallbackInfoReturnable<Boolean> callback) {
        if (stack != null && MossCellInventory.containsStoredResources(stack)) callback.setReturnValue(false);
    }
}
