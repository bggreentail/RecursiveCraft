package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.NativeMachineOutputs;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo @Mixin(targets="net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity",remap=false)
abstract class FoodToasterOutputMixin {
    @Redirect(method="serverTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=1)
    private boolean recursivecraft$ownedDrop(Level l,Entity e){return NativeMachineOutputs.capture(l,((BlockEntity)(Object)this).getBlockPos(),e)||l.addFreshEntity(e);}
}
