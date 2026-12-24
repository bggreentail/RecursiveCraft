package dev.recursivecraft.mixin;

import dev.recursivecraft.client.*;
import mezz.jei.gui.input.GuiTextFieldFilter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets="mezz.jei.gui.overlay.IngredientListOverlay",remap=false)
public abstract class EnhancedJeiOverlayMixin {
    @Shadow @Final private GuiTextFieldFilter searchField;
    @Shadow public abstract boolean isListDisplayed();
    // Both 19.39 and 19.44 call this seam; 19.44 no longer calls drawScreen.
    @Inject(method="drawTooltips",at=@At("RETURN"),require=1)
    private void attach(Minecraft mc,GuiGraphics graphics,int x,int y,CallbackInfo ci){
        if(isListDisplayed()){
            EnhancedSearchOverlay.attach(searchField,EnhancedJeiSearch.SESSION,()->{if(EnhancedJeiSearch.SESSION.needsSnapshot()&&!EnhancedJeiSearch.SESSION.snapshotPending())EnhancedJeiSearch.SESSION.refresh();});
            EnhancedSearchOverlay.renderNative(searchField,graphics,x,y);
        }
        else EnhancedSearchOverlay.detach(searchField);
    }
}
