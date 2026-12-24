package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.FoodDropCapture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo @Mixin(targets="vectorwing.farmersdelight.common.utility.ItemUtils",remap=false)
abstract class FoodNativeDropCaptureMixin {
    @Redirect(method="spawnItemEntity",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=1)
    private static boolean recursivecraft$capture(Level l,Entity e){return FoodDropCapture.capture(l,e)||l.addFreshEntity(e);}
}
