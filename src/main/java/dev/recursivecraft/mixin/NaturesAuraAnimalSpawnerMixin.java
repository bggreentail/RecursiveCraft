package dev.recursivecraft.mixin;

import de.ellpeck.naturesaura.blocks.tiles.BlockEntityImpl.SaveType;
import dev.recursivecraft.runtime.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo @Mixin(targets="de.ellpeck.naturesaura.blocks.tiles.BlockEntityAnimalSpawner",remap=false)
abstract class NaturesAuraAnimalSpawnerMixin implements NaturesAuraRitualState {
    @Shadow private RecipeHolder<?> currentRecipe;
    @Unique private String recursivecraft$pending;
    public boolean recursivecraft$ritualPending(){return currentRecipe!=null||recursivecraft$pending!=null;}
    @Inject(method="readNBT",at=@At("TAIL"),require=1)
    private void recursivecraft$read(CompoundTag tag,SaveType type,HolderLookup.Provider r,CallbackInfo ci){if(type!=SaveType.BLOCK)recursivecraft$pending=tag.contains("recipe")?tag.getString("recipe"):null;}
    @Inject(method="tick",at=@At("HEAD"),require=1)
    private void recursivecraft$resolve(CallbackInfo ci){var l=((BlockEntity)(Object)this).getLevel();if(recursivecraft$pending!=null&&l!=null&&!l.isClientSide){var id=ResourceLocation.tryParse(recursivecraft$pending);currentRecipe=id==null?null:l.getRecipeManager().byKey(id).filter(h->h.value() instanceof de.ellpeck.naturesaura.recipes.AnimalSpawnerRecipe).orElse(null);recursivecraft$pending=null;}}
    @Inject(method="writeNBT",at=@At("TAIL"),require=1)
    private void recursivecraft$savePending(CompoundTag tag,SaveType type,HolderLookup.Provider r,CallbackInfo ci){if(type!=SaveType.BLOCK&&recursivecraft$pending!=null)tag.putString("recipe",recursivecraft$pending);}
    @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=1)
    private boolean recursivecraft$spawn(Level l,Entity entity){boolean added=l.addFreshEntity(entity);if(added)NativeOperationJobs.spawned(l,((BlockEntity)(Object)this).getBlockPos(),entity);return added;}
}
