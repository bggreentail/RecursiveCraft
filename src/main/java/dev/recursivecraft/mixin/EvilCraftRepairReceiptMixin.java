package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.EvilCraftNativeOperations;
import net.minecraft.world.item.ItemStack;
import org.cyclops.evilcraft.blockentity.BlockEntityBloodChest;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="org.cyclops.evilcraft.blockentity.tickaction.bloodchest.RepairItemTickAction",remap=false)
abstract class EvilCraftRepairReceiptMixin {
    @Unique private boolean recursivecraft$owned;
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntityBloodChest;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("HEAD"),require=1)
    private void recursivecraft$before(BlockEntityBloodChest t,ItemStack s,int slot,int tick,CallbackInfo ci){recursivecraft$owned=EvilCraftNativeOperations.before(t,slot);}
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntityBloodChest;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("RETURN"),require=1)
    private void recursivecraft$after(BlockEntityBloodChest t,ItemStack s,int slot,int tick,CallbackInfo ci){EvilCraftNativeOperations.after(t,slot,recursivecraft$owned,false);}
}
