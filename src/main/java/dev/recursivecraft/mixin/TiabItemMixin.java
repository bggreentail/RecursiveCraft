package dev.recursivecraft.mixin;

import dev.recursivecraft.config.RecursiveCraftConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Optional TIAB hook: scales real ticks as they are converted into stored bottle time. */
@Mixin(targets = "org.mangorage.tiab.common.items.TiabItem", remap = false)
public abstract class TiabItemMixin {
    @ModifyVariable(method = "tickBottle", at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private static int recursivecraft$scaleStoredTime(int amount) {
        long scaled = (long) amount * RecursiveCraftConfig.TIME_BOTTLE_CONVERSION_MULTIPLIER.get();
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, scaled));
    }
}
