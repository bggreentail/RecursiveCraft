package dev.recursivecraft.mixin;

import dev.recursivecraft.content.MimeticToolItem;
import dev.recursivecraft.runtime.MimeticTravel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Native HUD and travel packets recognize this upgrade without introducing an FE battery. */
@Pseudo
@Mixin(targets="com.enderio.enderio.content.travel.TravelHandler", remap=false)
public abstract class EnderIoMimeticTravelMixin {
    @Inject(method="hasResources(Lnet/minecraft/world/item/ItemStack;)Z", at=@At("HEAD"), cancellable=true, require=1)
    private static void recursivecraft$travelReady(ItemStack stack, CallbackInfoReturnable<Boolean> result) {
        if (stack.getItem() instanceof MimeticToolItem) result.setReturnValue(MimeticTravel.active(stack));
    }
    @Inject(method="consumeResources(Lnet/minecraft/world/item/ItemStack;)V", at=@At("HEAD"), cancellable=true, require=1)
    private static void recursivecraft$travelFree(ItemStack stack, CallbackInfo result) {
        if (stack.getItem() instanceof MimeticToolItem) result.cancel();
    }
}
