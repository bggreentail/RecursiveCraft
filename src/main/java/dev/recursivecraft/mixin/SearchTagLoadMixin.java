package dev.recursivecraft.mixin;

import dev.recursivecraft.search.SearchLoadedTagKeys;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.tags.TagManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=ReloadableServerResources.class,remap=false)
public abstract class SearchTagLoadMixin {
    @Shadow @Final private TagManager tagManager;
    @Inject(method="updateRegistryTags",at=@At("RETURN"),require=1)
    private void loaded(CallbackInfo ci){SearchLoadedTagKeys.publish(tagManager.getResult());}
}
