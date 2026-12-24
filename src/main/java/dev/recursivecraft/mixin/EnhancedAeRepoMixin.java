package dev.recursivecraft.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.client.gui.me.common.Repo;
import appeng.client.gui.me.search.RepoSearch;
import appeng.client.gui.widgets.ISortSource;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.util.prioritylist.IPartitionList;
import dev.recursivecraft.client.*;
import dev.recursivecraft.search.EnhancedSearchIndex;
import java.util.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=Repo.class,remap=false)
public abstract class EnhancedAeRepoMixin implements EnhancedAeRepository {
    @Shadow @Final private RepoSearch search;
    @Shadow @Final private ISortSource sortSrc;
    @Shadow private IPartitionList partitionList;
    @Shadow @Final private ArrayList<GridInventoryEntry> view;
    @Shadow @Final private ArrayList<GridInventoryEntry> pinnedRow;
    @Override public void recursivecraft$prepareSearch(){
        Repo repo=(Repo)(Object)this;var host=EnhancedAeSearch.of(repo);host.prepare(repo,partitionList,sortSrc);
        ((EnhancedAeRepoSearch)search).recursivecraft$host(host);
    }
    @Inject(method="updateView",at=@At("HEAD"),require=1) private void prepare(CallbackInfo ci){recursivecraft$prepareSearch();}
    @Inject(method="handleUpdate(ZLjava/util/List;)V",at=@At("HEAD"),require=1) private void dirty(boolean full,List<GridInventoryEntry> entries,CallbackInfo ci){EnhancedAeSearch.of((Repo)(Object)this).inventoryChanged();}
    @Inject(method="clear",at=@At("HEAD"),require=1) private void clear(CallbackInfo ci){EnhancedAeSearch.of((Repo)(Object)this).inventoryChanged();SearchInventory.reset();}
    @Inject(method="updateView",at=@At(value="INVOKE",target="Ljava/lang/Runnable;run()V"),require=1) private void filterBeforeScrollbar(CallbackInfo ci){recursivecraft$filter();}
    @Inject(method="updateView",at=@At("RETURN"),require=1) private void filterPinnedAndPaused(CallbackInfo ci){recursivecraft$filter();}
    @Unique private void recursivecraft$filter(){
        if(!EnhancedSearchIndex.enhanced(search.getSearchString()))return;var host=EnhancedAeSearch.of((Repo)(Object)this);
        view.removeIf(e->!host.matches(e.getWhat()));
        pinnedRow.removeIf(e->!host.matches(e.getWhat()));
    }
}
