package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.FoodDropCapture;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo @Mixin(targets={"vectorwing.farmersdelight.common.block.entity.CuttingBoardBlockEntity","vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity"},remap=false)
abstract class FoodDropMixin {
    @Redirect(method={"lambda$processStoredItemUsingTool$2","ejectIngredientRemainder"},at=@At(value="INVOKE",target="Lvectorwing/farmersdelight/common/utility/ItemUtils;spawnItemEntity(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;DDDDDD)V"),require=1)
    private void recursivecraft$ownedDrop(Level l,ItemStack s,double x,double y,double z,double vx,double vy,double vz){FoodDropCapture.spawn(((BlockEntity)(Object)this).getBlockPos(),l,s,x,y,z,vx,vy,vz);}
}
