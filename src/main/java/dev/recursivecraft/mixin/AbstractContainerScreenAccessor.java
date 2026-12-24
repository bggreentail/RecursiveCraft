package dev.recursivecraft.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
    @Accessor("leftPos")
    int recursivecraft$getLeftPos();

    @Accessor("topPos")
    int recursivecraft$getTopPos();
    @Accessor("imageWidth")
    int recursivecraft$getImageWidth();
    @Accessor("imageHeight")
    int recursivecraft$getImageHeight();

    @Accessor("imageHeight")
    void recursivecraft$setImageHeight(int height);
}
