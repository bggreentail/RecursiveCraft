package dev.recursivecraft.mixin;

import dev.recursivecraft.client.EnhancedJeiSearch;
import dev.recursivecraft.search.EnhancedSearchIndex;
import java.util.*;
import java.util.stream.Stream;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.gui.ingredients.*;
import mezz.jei.gui.search.IElementSearch;
import mezz.jei.gui.filter.IFilterTextSource;
import dev.recursivecraft.client.EnhancedSearchOverlay;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Identical native seam on JEI 19.39 and 19.44; keeps visibility/edit-mode restrictions. */
@Mixin(targets="mezz.jei.gui.ingredients.IngredientFilter",remap=false)
public abstract class EnhancedJeiFilterMixin {
    @Shadow private IElementSearch elementSearch;
    @Shadow @Final private IFilterTextSource filterTextSource;
    @Shadow @Final private Comparator<IListElement<?>> ingredientComparator;
    @Shadow public abstract void invalidateCache();
    @Shadow private void notifyListenersOfChange(){throw new AssertionError("Mixin shadow");}
    @Unique private List<ITypedIngredient<?>> recursivecraft$candidates=List.of();
    @Inject(method="<init>",at=@At("RETURN"),require=1)
    private void created(CallbackInfo ci){EnhancedJeiSearch.SESSION.dirty();dev.recursivecraft.client.JeiBookmarkQueries.invalidate();}
    @Inject(method="getIngredientListUncached",at=@At("HEAD"),cancellable=true,require=1)
    private void search(String text,CallbackInfoReturnable<Stream<ITypedIngredient<?>>> cir){
        if(!EnhancedSearchIndex.enhanced(text))return;
        // JEI lowercases its cache key. Preserve original casing, cursor and accepted ambiguous IDs.
        text=filterTextSource.getFilterText();
        var session=EnhancedJeiSearch.SESSION;session.refreshWith(()->{invalidateCache();notifyListenersOfChange();});
        session.pollSnapshot();
        if(session.needsSnapshot()&&!session.snapshotPending()){
            recursivecraft$candidates=elementSearch.getAllIngredients().stream().filter(IListElement::isVisible)
                .sorted(ingredientComparator).<ITypedIngredient<?>>map(IListElement::getTypedIngredient).toList();
            var supported=new ArrayList<ITypedIngredient<?>>();var resources=new ArrayList<dev.recursivecraft.client.EnhancedSearchResource>();
            for(var candidate:recursivecraft$candidates){var resource=dev.recursivecraft.client.EnhancedSearchResource.jei(candidate);if(resource!=null){supported.add(candidate);resources.add(resource);}}
            recursivecraft$candidates=List.copyOf(supported);session.resourceSnapshot(resources);
        }
        if(!session.snapshotReady()){cir.setReturnValue(Stream.empty());return;}
        if(!text.equals(session.text()))session.observe(text,EnhancedSearchOverlay.cursorFor(session,text));
        var result=session.results();cir.setReturnValue(result.stream().mapToObj(recursivecraft$candidates::get));
    }
    @Inject(method={"onIngredientsAdded","onIngredientsRemoved","onIngredientVisibilityChanged","onIngredientsVisibilityChanged","rebuildItemFilter","updateHidden","onEditModeChanged"},at=@At("HEAD"),require=1)
    private void dirty(CallbackInfo ci){EnhancedJeiSearch.SESSION.dirty();dev.recursivecraft.client.JeiBookmarkQueries.invalidate();}
}
