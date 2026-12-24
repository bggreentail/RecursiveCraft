package dev.recursivecraft.mixin;

import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.ActiveRitualData;
import dev.recursivecraft.runtime.ForbiddenArcanusNativeOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo @Mixin(targets="com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.RitualManager",remap=false)
abstract class ForbiddenArcanusRitualReceiptMixin {
    @Shadow private ServerLevel level;
    @Shadow private BlockPos pos;
    @Inject(method="finishRitual",at=@At("RETURN"),require=1)
    private void recursivecraft$finish(ActiveRitualData data,CallbackInfoReturnable<ItemStack> ci){ForbiddenArcanusNativeOperation.finished(level,pos,ci.getReturnValue(),true);}
    @Inject(method="failRitual",at=@At("RETURN"),require=1)
    private void recursivecraft$fail(CallbackInfoReturnable<ItemStack> ci){ForbiddenArcanusNativeOperation.finished(level,pos,ci.getReturnValue(),false);}
}
