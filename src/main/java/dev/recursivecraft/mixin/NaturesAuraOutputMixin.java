package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.NativeMachineOutputs;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo @Mixin(targets={"de.ellpeck.naturesaura.blocks.tiles.BlockEntityWoodStand","de.ellpeck.naturesaura.blocks.tiles.BlockEntityOfferingTable"},remap=false)
abstract class NaturesAuraOutputMixin {
    @Redirect(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=1)
    private boolean recursivecraft$nativeDrop(Level level,Entity entity){return NativeMachineOutputs.capture(level,((BlockEntity)(Object)this).getBlockPos(),entity)||level.addFreshEntity(entity);}
}
