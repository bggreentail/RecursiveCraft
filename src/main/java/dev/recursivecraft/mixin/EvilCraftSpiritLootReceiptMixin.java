package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.EvilCraftNativeOperations;
import net.minecraft.world.item.ItemStack;
import org.cyclops.evilcraft.blockentity.BlockEntitySpiritFurnace;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Pseudo @Mixin(targets="org.cyclops.evilcraft.blockentity.tickaction.spiritfurnace.BoxCookTickAction",remap=false)
abstract class EvilCraftSpiritLootReceiptMixin {
    @Unique private boolean recursivecraft$owned;
    @Shadow public abstract float getRequiredTicks(BlockEntitySpiritFurnace t,int slot,int tick);
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntitySpiritFurnace;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("HEAD"),require=1,cancellable=true)
    private void recursivecraft$before(BlockEntitySpiritFurnace t,ItemStack s,int slot,int tick,CallbackInfo ci){if(EvilCraftNativeOperations.stopped(t)){ci.cancel();return;}recursivecraft$owned=EvilCraftNativeOperations.before(t,slot);}
    @Inject(method="onTick(Lorg/cyclops/evilcraft/blockentity/BlockEntitySpiritFurnace;Lnet/minecraft/world/item/ItemStack;II)V",at=@At("RETURN"),require=1)
    private void recursivecraft$after(BlockEntitySpiritFurnace t,ItemStack s,int slot,int tick,CallbackInfo ci){EvilCraftNativeOperations.after(t,slot,recursivecraft$owned,tick>=getRequiredTicks(t,slot,tick));}
}
