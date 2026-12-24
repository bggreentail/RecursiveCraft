package dev.recursivecraft.search;

import com.google.gson.JsonObject;
import java.util.*;
import static dev.recursivecraft.search.SearchMappings.*;

/** Structural errors block; uncertain matching remains part of the expression and requires explicit consent. */
public final class AutomationRuleValidator {
    private AutomationRuleValidator(){}
    public static Set<String> reliable(Compiled mappings){
        var lexicon=new SearchLexicon(mappings,new ArrayList<>());var rules=new HashMap<String,JsonObject>();
        mappings.rules().forEach((id,rule)->{if(!SearchLexicon.metadata(rule))rules.put(id,lexicon.effective(id,rule));});
        var cache=new HashMap<String,Boolean>();for(String id:rules.keySet())safe(id,rules,cache,new HashSet<>());
        var result=new HashSet<String>();cache.forEach((id,value)->{if(value)result.add(id);});return Set.copyOf(result);
    }
    private static boolean safe(String id,Map<String,JsonObject> rules,Map<String,Boolean> cache,Set<String> path){
        if(cache.containsKey(id))return cache.get(id);if(!path.add(id))return false;
        var rule=rules.get(id);boolean valid=rule!=null;
        if(valid){String kind=str(rule,"kind","");valid=kind.equals("tag")||kind.equals("type")||kind.equals("purpose");
            valid&=strings(rule,"searchRoots").isEmpty();
            if(id.equals("material:any"))valid=false;
            for(String ref:strings(rule,"concepts"))valid&=safe(ref,rules,cache,path);
        }
        path.remove(id);cache.put(id,valid);return valid;
    }
    public static String validate(EnhancedSearchIndex.Query query,Set<String> reliable,Set<String> knownItems){
        var assessment=assess(query,reliable);return assessment.error();
    }
    public record Assessment(String error,String warning){}
    public static Assessment assess(EnhancedSearchIndex.Query query,Set<String> reliable){
        if(!query.error().isEmpty())return new Assessment(query.error(),"");
        var uncertain=new LinkedHashSet<String>();
        for(var term:query.allTerms()){
            if(term.ambiguous())return new Assessment("条件尚未明确，请重新选择："+term.token().text(),"");
            var condition=term.condition();
            boolean certain=condition!=null&&condition.roots().isEmpty()&&(condition.id().startsWith("tag:")&&!condition.tags().isEmpty()||reliable.contains(condition.id())
                    ||condition.id().matches("attribute:(stack|durability)[<>=]+[0-9]+")
                    ||Set.of("food","tool","stackable","block","item").contains(condition.predicate())||condition.predicate().startsWith("mod:"));
            if(!certain)uncertain.add(term.token().text());
        }
        if(query.allTerms().isEmpty())return new Assessment("请选择过滤条件","");
        return new Assessment("",uncertain.isEmpty()?"":"包含名称、词根或通配匹配："+String.join("、",uncertain));
    }
}
