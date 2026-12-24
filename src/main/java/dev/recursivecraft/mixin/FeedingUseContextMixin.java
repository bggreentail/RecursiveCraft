package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.FeedingUseContext;
import java.util.function.Supplier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class FeedingUseContextMixin implements FeedingUseContext {
    @Shadow protected ItemStack useItem;
    @Shadow protected int useItemRemaining;
    @Unique private boolean recursivecraft$feeding;

    @Override public <T> T recursivecraft$withFood(ItemStack food, int remaining, Supplier<T> action) {
        ItemStack previous = useItem;
        int ticks = useItemRemaining;
        boolean nested = recursivecraft$feeding;
        useItem = food; useItemRemaining = remaining; recursivecraft$feeding = true;
        try { return action.get(); }
        finally { useItem = previous; useItemRemaining = ticks; recursivecraft$feeding = nested; }
    }

    @Inject(method = "isUsingItem", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$using(CallbackInfoReturnable<Boolean> cir) {
        if (recursivecraft$feeding) cir.setReturnValue(true);
    }

    @Inject(method = "getUsedItemHand", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$hand(CallbackInfoReturnable<InteractionHand> cir) {
        if (recursivecraft$feeding) cir.setReturnValue(InteractionHand.OFF_HAND);
    }
}
