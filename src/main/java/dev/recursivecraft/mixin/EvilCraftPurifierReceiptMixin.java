package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.EvilCraftNativeOperations;
import org.cyclops.evilcraft.blockentity.BlockEntityPurifier;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Pseudo @Mixin(targets="org.cyclops.evilcraft.blockentity.tickaction.purifier.PurifierActionRegistry",remap=false)
abstract class EvilCraftPurifierReceiptMixin {
    @Unique private boolean recursivecraft$owned;
    @Inject(method="work",at=@At("HEAD"),cancellable=true,require=1)
    private void recursivecraft$before(int action,BlockEntityPurifier t,CallbackInfoReturnable<Boolean> ci){recursivecraft$owned=EvilCraftNativeOperations.before(t,0);if(recursivecraft$owned&&!EvilCraftNativeOperations.mayPurify(t))ci.setReturnValue(false);}
    @Inject(method="work",at=@At("RETURN"),require=1)
    private void recursivecraft$after(int action,BlockEntityPurifier t,CallbackInfoReturnable<Boolean> ci){EvilCraftNativeOperations.after(t,0,recursivecraft$owned,false);}
}
