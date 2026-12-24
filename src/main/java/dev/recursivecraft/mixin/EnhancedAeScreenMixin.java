package dev.recursivecraft.mixin;

import appeng.client.gui.me.common.*;
import appeng.client.gui.widgets.AETextField;
import dev.recursivecraft.client.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=MEStorageScreen.class,remap=false)
public abstract class EnhancedAeScreenMixin {
    @Shadow @Final private AETextField searchField;
    @Shadow @Final protected Repo repo;
    @Inject(method="updateBeforeRender",at=@At("RETURN"),require=1) private void attach(CallbackInfo ci){
        EnhancedSearchOverlay.attach(searchField,EnhancedAeSearch.of(repo).session,()->((EnhancedAeRepository)repo).recursivecraft$prepareSearch(),true);
    }
    @Inject(method="keyPressed",at=@At("HEAD"),cancellable=true,require=1) private void key(int key,int scan,int mods,CallbackInfoReturnable<Boolean> cir){
        if(EnhancedSearchOverlay.key(searchField,key,mods))cir.setReturnValue(true);
    }
    @Inject(method="mouseClicked",at=@At("HEAD"),cancellable=true,require=1) private void click(double x,double y,int button,CallbackInfoReturnable<Boolean> cir){
        if(EnhancedSearchOverlay.click(x,y,button))cir.setReturnValue(true);
    }
    @Inject(method="mouseScrolled",at=@At("HEAD"),cancellable=true,require=1) private void scroll(double x,double y,double dx,double dy,CallbackInfoReturnable<Boolean> cir){
        if(EnhancedSearchOverlay.scroll(x,y,dy))cir.setReturnValue(true);
    }
    @Inject(method="removed",at=@At("HEAD"),require=1) private void close(CallbackInfo ci){EnhancedSearchOverlay.detach(searchField);SearchInventory.detach();}
}
