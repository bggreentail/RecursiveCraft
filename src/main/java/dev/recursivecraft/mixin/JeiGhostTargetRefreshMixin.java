package dev.recursivecraft.mixin;

import dev.recursivecraft.client.JoinedUpgradeSidecar;
import java.util.List;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A terminal can change panels/search/scale without changing Screen or hovered ingredient. */
@Mixin(targets="mezz.jei.gui.ghost.GhostIngredientDragManager",remap=false)
public abstract class JeiGhostTargetRefreshMixin {
    @Shadow private ITypedIngredient<?> hoveredIngredient;
    @Shadow private List<Rect2i> hoveredTargetAreas;
    @Unique private boolean recursivecraft$wasJoined;

    @Inject(method="drawGhostIngredientHighlights",at=@At("HEAD"))
    private void recursivecraft$refresh(GuiGraphics graphics,int x,int y,CallbackInfo ci) {
        boolean joined = JoinedUpgradeSidecar.isOpenOn(Minecraft.getInstance().screen);
        if (joined || recursivecraft$wasJoined) {
            hoveredIngredient = null;
            hoveredTargetAreas = List.of();
        }
        recursivecraft$wasJoined = joined;
    }
}
