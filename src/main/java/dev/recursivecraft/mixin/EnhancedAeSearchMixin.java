package dev.recursivecraft.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.client.gui.me.search.RepoSearch;
import appeng.menu.me.common.GridInventoryEntry;
import dev.recursivecraft.client.*;
import dev.recursivecraft.search.EnhancedSearchIndex;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value=RepoSearch.class,remap=false)
public abstract class EnhancedAeSearchMixin implements EnhancedAeRepoSearch {
    @Shadow private String searchString;
    @Unique private EnhancedAeSearch recursivecraft$host;
    @Override public void recursivecraft$host(EnhancedAeSearch host){recursivecraft$host=host;}
    @Inject(method="matches",at=@At("HEAD"),cancellable=true,require=1)
    private void enhanced(GridInventoryEntry entry,CallbackInfoReturnable<Boolean> cir){
        if(EnhancedSearchIndex.enhanced(searchString))cir.setReturnValue(recursivecraft$host!=null&&recursivecraft$host.matches(entry.getWhat()));
    }
}
