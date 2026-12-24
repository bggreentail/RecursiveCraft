package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.EvilCraftNativeOperations;
import net.minecraft.world.item.ItemStack;
import org.cyclops.evilcraft.blockentity.BlockEntitySpiritReanimator;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="org.cyclops.evilcraft.blockentity.tickaction.spiritreanimator.ReanimateTickAction",remap=false)
abstract class EvilCraftReanimatorReceiptMixin {
    @Unique private boolean recursivecraft$owned;
    @Shadow public abstract float getRequiredTicks(BlockEntitySpiritReanimator t,int slot,int tick);
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntitySpiritReanimator;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("HEAD"),require=1,cancellable=true)
    private void recursivecraft$before(BlockEntitySpiritReanimator t,ItemStack s,int slot,int tick,CallbackInfo ci){recursivecraft$owned=false;if(EvilCraftNativeOperations.stopped(t)||!EvilCraftNativeOperations.mayReanimate(t)){ci.cancel();return;}recursivecraft$owned=EvilCraftNativeOperations.before(t,slot);}
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntitySpiritReanimator;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("RETURN"),require=1)
    private void recursivecraft$after(BlockEntitySpiritReanimator t,ItemStack s,int slot,int tick,CallbackInfo ci){EvilCraftNativeOperations.after(t,slot,recursivecraft$owned,tick>=getRequiredTicks(t,slot,tick)&&!t.getInventory().getItem(BlockEntitySpiritReanimator.SLOTS_OUTPUT).isEmpty());}
}
