package dev.recursivecraft.mixin;

import dev.recursivecraft.client.EnhancedSearchOverlay;
import mezz.jei.common.input.IInternalKeyMappings;
import mezz.jei.gui.input.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Runs before JEI's Esc/Enter focus and history; callVanilla leaves simulated key-up untouched. */
@Mixin(targets="mezz.jei.gui.input.handlers.TextFieldInputHandler",remap=false)
public abstract class EnhancedJeiInputMixin {
    @Shadow @Final private GuiTextFieldFilter textFieldFilter;
    @Inject(method="handleUserInputBoolean",at=@At("HEAD"),cancellable=true,require=1)
    private void enhanced(UserInput input,IInternalKeyMappings keys,CallbackInfoReturnable<Boolean> cir){
        if(input.callVanilla((key,scan,mods)->EnhancedSearchOverlay.key(textFieldFilter,key,mods)))cir.setReturnValue(true);
    }
}
