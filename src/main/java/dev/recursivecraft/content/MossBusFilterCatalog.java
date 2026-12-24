package dev.recursivecraft.content;

import dev.recursivecraft.search.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import static dev.recursivecraft.search.SearchMappings.*;

/** Server snapshot. Translated editor labels never determine the identity of a saved rule. */
public final class MossBusFilterCatalog {
    private MossBusFilterCatalog() {}
    private static final Map<MinecraftServer, Catalog> CACHE = new WeakHashMap<>();
    private static long generation;
    public static final Compiled EMPTY=new Compiled(Set.of(),0,"");
    public static void invalidate() { CACHE.clear(); generation++; }
    public static long generation(){return generation;}
    public record Compiled(Set<String> items, int terms, String error,String warning) {
        public Compiled(Set<String> items,int terms,String error){this(items,terms,error,"");}
        public boolean valid() { return error.isEmpty(); }
    }
    public record Catalog(long generation, EnhancedSearchIndex index,Set<String> reliable) {
        public Catalog(long generation,EnhancedSearchIndex index){this(generation,index,Set.of());}
        public Compiled compileAutomation(String text,Map<String,String> bindings,int limit){
            if(text.isBlank())return EMPTY;
            if(text.length()>2048||bindings.size()>63)return new Compiled(Set.of(),0,"过滤条件过长");
            String value=EnhancedSearchIndex.enhanced(text)?text:"!"+text;
            var query=index.parse(value,value.length(),true,bindings);
            var assessment=AutomationRuleValidator.assess(query,reliable);int terms=query.allTerms().size();
            if(!assessment.error().isEmpty())return new Compiled(Set.of(),terms,assessment.error());
            if(terms>limit)return new Compiled(Set.of(),terms,"过滤条件超过容量");
            // Exactly the same Boolean evaluation as the search preview; never drop an uncertain leaf.
            var mask=index.results(query,false);var items=new HashSet<String>();
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))items.add(index.facts().get(i).id());
            return new Compiled(Set.copyOf(items),terms,"",assessment.warning());
        }
        public Compiled compile(String text, Map<String,String> bindings, int limit) {
            if (text.isBlank()) return new Compiled(Set.of(), 0, "");
            if (text.length() > 2048 || bindings.size() > 63) return new Compiled(Set.of(), 0, "过滤条件过长");
            String value = EnhancedSearchIndex.enhanced(text) ? text : "!" + text;
            var query = index.parse(value, value.length(), true, bindings);
            if (!query.error().isEmpty()) return new Compiled(Set.of(), 0, query.error());
            if (query.terms().isEmpty()) return new Compiled(Set.of(), 0, "请选择过滤条件");
            if (query.terms().size() > limit) return new Compiled(Set.of(), query.terms().size(), "过滤条件超过容量");
            for (var term : query.terms()) {
                // A name is language-dependent. Accept stable catalogue conditions or explicit ID patterns.
                if (term.ambiguous() || term.condition() == null && !term.token().text().contains(":"))
                    return new Compiled(Set.of(), query.terms().size(), "请选择明确标签、用途或模组条件");
            }
            var mask = index.results(query, false);
            var items = new HashSet<String>();
            for (int i = mask.nextSetBit(0); i >= 0; i = mask.nextSetBit(i + 1)) items.add(index.facts().get(i).id());
            return new Compiled(Set.copyOf(items), query.terms().size(), "");
        }
    }
    public static Compiled compile(MinecraftServer server,String text,Map<String,String> bindings,int limit){
        return text.isBlank()?EMPTY:get(server).compile(text,bindings,limit);
    }
    public static Catalog get(MinecraftServer server) {
        return CACHE.computeIfAbsent(server, key -> {
            var universe = SearchRegistrySnapshot.capture(SearchLoadedTagKeys.keys());
            var mappings=SearchMappings.compile(SearchMappingFiles.load(server.getResourceManager()),SearchMappingFiles.mods());
            var result = SearchMappings.resolve(mappings, universe);
            var conditions = new ArrayList<>(result.conditions());
            var namespaces = new TreeSet<String>();
            for (String item : universe.items()) namespaces.add(item.substring(0, item.indexOf(':')));
            for (String mod : namespaces) conditions.add(new EnhancedSearchIndex.Condition("mod:" + mod, mod, "模组", "", List.of(mod), Set.of(), Set.of(), false, "", "mod:" + mod));
            var facts = universe.properties().values().stream().sorted(Comparator.comparing(EnhancedSearchIndex.Fact::id)).toList();
            return new Catalog(generation, new EnhancedSearchIndex(facts, conditions),AutomationRuleValidator.reliable(mappings));
        });
    }
}
