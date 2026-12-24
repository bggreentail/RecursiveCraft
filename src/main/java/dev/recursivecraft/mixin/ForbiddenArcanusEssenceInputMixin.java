package dev.recursivecraft.mixin;
import com.stal111.forbidden_arcanus.common.block.entity.forge.essence.EssenceType;
import com.stal111.forbidden_arcanus.common.block.entity.forge.input.HephaestusForgeInput;
import dev.recursivecraft.runtime.ForbiddenArcanusEssenceSupply;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity",remap=false)
abstract class ForbiddenArcanusEssenceInputMixin {
    @Unique private boolean recursivecraft$ownedInput;
    @Inject(method="fillWith",at=@At("HEAD"),require=1)
    private void recursivecraft$before(EssenceType type,ItemStack stack,HephaestusForgeInput input,int slot,CallbackInfo ci){recursivecraft$ownedInput=ForbiddenArcanusEssenceSupply.beforeInput((BlockEntity)(Object)this,slot,stack);}
    @Inject(method="fillWith",at=@At("RETURN"),require=1)
    private void recursivecraft$after(EssenceType type,ItemStack stack,HephaestusForgeInput input,int slot,CallbackInfo ci){ForbiddenArcanusEssenceSupply.afterInput((BlockEntity)(Object)this,slot,recursivecraft$ownedInput);}
}
