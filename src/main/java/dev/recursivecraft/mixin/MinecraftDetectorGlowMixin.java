package dev.recursivecraft.mixin;

import dev.recursivecraft.client.ItemDetectorOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds detector-selected entities to vanilla's client-local outline pass. */
@Mixin(Minecraft.class)
public abstract class MinecraftDetectorGlowMixin {
    @Inject(method = "shouldEntityAppearGlowing", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$detectorGlow(
            Entity entity, CallbackInfoReturnable<Boolean> callback) {
        if (ItemDetectorOverlay.shouldGlow(entity)) callback.setReturnValue(true);
    }
}
