package dev.recursivecraft.mixin;

import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityImpl.SaveType;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Native 41.9 writes RecipeHolder.toString(), which cannot be parsed as a recipe ID on load. */
@Pseudo @Mixin(targets="de.ellpeck.naturesaura.blocks.tiles.BlockEntityWoodStand",remap=false)
abstract class NaturesAuraRitualSaveMixin implements dev.recursivecraft.runtime.NaturesAuraRitualState {
    @Shadow private RecipeHolder<?> recipe;
    @Shadow private net.minecraft.core.BlockPos ritualPos;
    public boolean recursivecraft$ritualPending(){return ritualPos!=null;}
    @Unique private String recursivecraft$pendingRecipe;
    @ModifyArg(method="writeNBT",at=@At(value="INVOKE",target="Lnet/minecraft/nbt/CompoundTag;putString(Ljava/lang/String;Ljava/lang/String;)V"),index=1,require=1)
    private String recursivecraft$recipeId(String value){return recipe==null?value:recipe.id().toString();}
    @Inject(method="readNBT",at=@At("TAIL"),require=1)
    private void recursivecraft$deferLookup(CompoundTag tag,SaveType type,HolderLookup.Provider registries,CallbackInfo ci){if(type==SaveType.TILE&&tag.contains("recipe"))recursivecraft$pendingRecipe=tag.getString("recipe");}
    @Inject(method="tick",at=@At("HEAD"),require=1)
    private void recursivecraft$resolveAfterLevel(CallbackInfo ci){
        var level=((BlockEntity)(Object)this).getLevel();if(recursivecraft$pendingRecipe==null||level==null||level.isClientSide)return;
        var id=ResourceLocation.tryParse(recursivecraft$pendingRecipe);if(id!=null)recipe=level.getRecipeManager().byKey(id).filter(h->dev.recursivecraft.minecraft.RecipeFamilies.of(h.value()).equals("naturesaura:tree_ritual")).orElse(null);
        recursivecraft$pendingRecipe=null;
    }
}
