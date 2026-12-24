package dev.recursivecraft.client;

import dev.recursivecraft.client.integration.jei.JeiSearchBookmark;
import dev.recursivecraft.search.EnhancedSearchIndex;
import java.lang.reflect.*;
import java.util.*;
import java.util.stream.Stream;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.gui.ingredients.IListElement;
import mezz.jei.gui.search.IElementSearch;
import mezz.jei.gui.overlay.elements.*;

/** Evaluates saved queries independently; never edits JEI's live search or its editing session. */
public final class JeiBookmarkQueries {
    private static final Map<JeiSearchBookmark.Search,List<IElement<?>>> cache = new LinkedHashMap<>();
    private static Object cachedFilter;
    private static long generation = -1;
    private static long stockRevision=-1;
    private static List<ITypedIngredient<?>> enhancedCandidates;
    private static EnhancedSearchIndex enhancedIndex;
    private static EnhancedSearchIndex inventoryIndex;
    private static List<ITypedIngredient<?>> inventoryCandidates;
    private static long inventoryShape=-1;
    private static final Set<JeiSearchBookmark.Search> failed = new HashSet<>();
    private JeiBookmarkQueries() { }
    public static void invalidate() { cache.clear(); cachedFilter = null; enhancedCandidates=null;enhancedIndex=null;inventoryIndex=null;inventoryCandidates=null;inventoryShape=-1;failed.clear();JeiSelectionOverlay.queryResultsChanged(); }
    public static void refreshGeneration(){
        if(generation!=EnhancedSearchCatalog.generation){invalidate();generation=EnhancedSearchCatalog.generation;}
        long next=SearchInventory.revision();
        if(next!=stockRevision){stockRevision=next;cache.keySet().removeIf(q->EnhancedSearchIndex.usesStock(q.text()));
            if(enhancedIndex!=null)enhancedIndex.stockQuantities(SearchInventory.quantities(enhancedCandidates));
            if(inventoryIndex!=null)inventoryIndex.stockQuantities(SearchInventory.quantities(inventoryCandidates));
            JeiSelectionOverlay.queryResultsChanged();EnhancedJeiSearch.SESSION.inventoryRefresh();}
    }
    static List<IElement<?>> enhancedMatches(List<? extends ITypedIngredient<?>> candidates,EnhancedSearchIndex index,JeiSearchBookmark.Search query){
        var parsed=index.parse(query.text(),query.text().length(),true,query.bindings());
        return index.results(parsed,false).stream().<IElement<?>>mapToObj(i->new IngredientElement<>(candidates.get(i))).toList();
    }
    static Object field(Object owner,String name) throws ReflectiveOperationException {
        for(Class<?> c=owner.getClass();c!=null;c=c.getSuperclass())try {
            Field f=c.getDeclaredField(name); f.setAccessible(true); return f.get(owner);
        } catch(NoSuchFieldException ignored) { }
        throw new NoSuchFieldException(name);
    }
    public static List<IElement<?>> results(IJeiRuntime runtime,JeiSearchBookmark.Search query) {
        try {
            refreshGeneration();
            Object api = runtime.getIngredientFilter(); Object filter;
            if(api.getClass().getName().equals("mezz.jei.gui.ingredients.IngredientFilter"))filter=api;
            else filter=field(api,"ingredientFilter");
            if(filter!=cachedFilter||generation!=EnhancedSearchCatalog.generation){
                invalidate();cachedFilter=filter;generation=EnhancedSearchCatalog.generation;
            }
            var known=cache.get(query);if(known!=null)return known;
            List<IElement<?>> found;
            if(EnhancedSearchIndex.enhanced(query.text())){
                if(enhancedIndex==null){
                var source=(IElementSearch)field(filter,"elementSearch");
                @SuppressWarnings("unchecked") var comparator=(Comparator<IListElement<?>>)field(filter,"ingredientComparator");
                enhancedCandidates=source.getAllIngredients().stream().filter(IListElement::isVisible).sorted(comparator)
                    .<ITypedIngredient<?>>map(IListElement::getTypedIngredient).toList();
                var supported=new ArrayList<ITypedIngredient<?>>();var facts=new ArrayList<EnhancedSearchIndex.Fact>();
                for(var candidate:enhancedCandidates){var resource=EnhancedSearchResource.jei(candidate);if(resource!=null){supported.add(candidate);facts.add(resource.fact());}}
                enhancedCandidates=List.copyOf(supported);enhancedIndex=new EnhancedSearchIndex(facts,EnhancedSearchCatalog.definitions());
                enhancedIndex.stockQuantities(SearchInventory.quantities(enhancedCandidates));
                }
                if(EnhancedSearchIndex.usesStock(query.text())){
                    long shape=SearchInventory.shapeRevision();
                    if(inventoryIndex==null||shape!=inventoryShape){
                        var withStock=SearchInventory.includeStoredVariants(enhancedCandidates);var supported=new ArrayList<ITypedIngredient<?>>();var facts=new ArrayList<EnhancedSearchIndex.Fact>();
                        for(var candidate:withStock){var resource=EnhancedSearchResource.jei(candidate);if(resource!=null){supported.add(candidate);facts.add(resource.fact());}}
                        inventoryCandidates=List.copyOf(supported);inventoryIndex=new EnhancedSearchIndex(facts,EnhancedSearchCatalog.definitions());
                        inventoryIndex.stockQuantities(SearchInventory.quantities(inventoryCandidates));inventoryShape=shape;
                    }
                    found=enhancedMatches(inventoryCandidates,inventoryIndex,query);
                }else found=enhancedMatches(enhancedCandidates,enhancedIndex,query);
            } else {
                Method method=filter.getClass().getDeclaredMethod("getIngredientListUncached",String.class);method.setAccessible(true);
                try(Stream<?> values=(Stream<?>)method.invoke(filter,query.text().toLowerCase(Locale.ROOT))){
                    found=values.<IElement<?>>map(t->new IngredientElement<>((mezz.jei.api.ingredients.ITypedIngredient<?>)t)).toList();
                }
            }
            if(cache.size()>=256)cache.remove(cache.keySet().iterator().next());
            cache.put(query,found);return found;
        } catch(ReflectiveOperationException | RuntimeException error){
            if(failed.add(query))org.slf4j.LoggerFactory.getLogger("RecursiveCraftSearchBookmarks").warn("Search folder could not be evaluated: {}",query.text(),error);
            return List.of();
        }
    }
}
