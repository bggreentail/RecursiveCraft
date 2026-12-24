package dev.recursivecraft.search;

import com.google.gson.*;
import java.util.*;
import dev.recursivecraft.client.PinyinSearch;
import dev.recursivecraft.search.SearchMappings.*;
import static dev.recursivecraft.search.SearchMappings.*;

/** Words describe meaning; bindings select registry tags/items. Rules only name supported full structures. */
public final class SearchLexicon {
    private record Word(String id,String group,String name,List<String> aliases,List<String> roots,List<String> pinyin,String description){}
    private record Rule(String id,Set<String> namespaces,Set<String> registries,List<String> path,Map<String,String> slots,List<String> order,boolean fallbackRaw,String source){}
    private final Map<String,Word> words=new TreeMap<>();
    private final List<Rule> rules=new ArrayList<>();
    private final Map<String,List<Word>> byRoot=new HashMap<>();
    private final Map<TagId,JsonObject> generatedNames=new HashMap<>();
    private final SearchRootLexicon rootLexicon;
    private final List<Issue> issues;
    public SearchLexicon(Compiled compiled,List<Issue> issues){
        this.issues=issues;rootLexicon=new SearchRootLexicon(compiled,issues);
        for(var entry:compiled.rules().entrySet()){
            var data=entry.getValue();String kind=str(data,"kind","");
            try{
                if(kind.equals("word")){
                    String id=str(data,"id","");String name=str(data,"name","");
                    if(name.isBlank())throw new IllegalArgumentException("word needs a semantic name");
                    words.put(id,new Word(id,str(data,"group","concept"),name,strings(data,"aliases"),strings(data,"roots"),strings(data,"pinyin"),str(data,"description","概念词典")));
                }else if(kind.equals("name_rule")){
                    var namespaces=Set.copyOf(strings(data,"namespaces"));var registries=Set.copyOf(strings(data,"registries"));
                    if(namespaces.isEmpty()||registries.isEmpty())throw new IllegalArgumentException("explicit namespaces and registries required");
                    var slots=new TreeMap<String,String>();if(data.has("slots"))data.getAsJsonObject("slots").entrySet().forEach(e->slots.put(e.getKey(),e.getValue().getAsString()));
                    var path=List.of(str(data,"path","").split("/",-1));var order=strings(data,"order");
                    if(path.size()>8||path.contains("")||order.isEmpty())throw new IllegalArgumentException("invalid bounded path structure");
                    for(String part:path)if(part.startsWith("{")&&(!part.endsWith("}")||!slots.containsKey(part.substring(1,part.length()-1))))throw new IllegalArgumentException("unbound path slot");
                    rules.add(new Rule(str(data,"id",""),namespaces,registries,path,Map.copyOf(slots),order,data.has("fallbackRaw")&&data.get("fallbackRaw").getAsBoolean(),compiled.sources().getOrDefault(entry.getKey(),"")));
                }
            }catch(Exception e){issues.add(new Issue("error","INVALID_LEXICON",entry.getKey(),e.getMessage()));}
        }
        for(var word:words.values()){
            var terms=new HashSet<String>(word.roots);terms.addAll(word.aliases);terms.add(word.name);
            for(String term:terms)byRoot.computeIfAbsent(word.group+"\u0000"+term,k->new ArrayList<>()).add(word);
        }
    }
    public static boolean metadata(JsonObject rule){return Set.of("word","name_rule").contains(str(rule,"kind",""));}
    public List<EnhancedSearchIndex.Condition> rootConditions(){return rootLexicon.searchConditions();}
    /** Explicit fields override word metadata; changing aliases never changes membership. */
    public JsonObject effective(String id,JsonObject rule){
        var out=rule.deepCopy();String reference=str(out,"concept",id);Word word=words.get(reference);
        if(out.has("concept")&&word==null)issues.add(new Issue("warning","MISSING_WORD_CONCEPT",id,reference));
        if(word!=null){
            if(!out.has("name"))out.addProperty("name",word.name);
            if(!out.has("description"))out.addProperty("description",word.description);
            if(!out.has("pinyin"))out.add("pinyin",array(word.pinyin));
            if(!out.has("useConceptAliases")||out.get("useConceptAliases").getAsBoolean()){
                var aliases=new LinkedHashSet<>(word.aliases);aliases.addAll(word.roots);if(!str(out,"name","").equals(word.name))aliases.add(word.name);aliases.addAll(strings(out,"aliases"));out.add("aliases",array(aliases));}
        }
        boolean material=str(out,"kind","").equals("purpose")&&(str(out,"category","").equals("材料")||id.startsWith("material:"));
        if(material&&!id.equals("material:any")&&!out.has("searchRoots")){
            var roots=new LinkedHashSet<String>();if(word!=null&&word.group.equals("material"))roots.addAll(word.roots);
            if(roots.isEmpty())for(String alias:strings(out,"aliases"))if(alias.matches("[a-zA-Z][a-zA-Z0-9_]*"))roots.add(alias.toLowerCase(Locale.ROOT));
            if(roots.isEmpty()){String tail=id.substring(id.lastIndexOf(':')+1);if(tail.matches("[a-zA-Z][a-zA-Z0-9_]*"))roots.add(tail.toLowerCase(Locale.ROOT));}
            out.add("searchRoots",array(roots));
        }
        return out;
    }
    private Word lookup(String group,String token){
        var found=byRoot.getOrDefault(group+"\u0000"+token,List.of());
        if(found.size()>1){issues.add(new Issue("warning","AMBIGUOUS_WORD_ROOT",group+":"+token,found.stream().map(Word::id).toList().toString()));return null;}
        return found.isEmpty()?null:found.getFirst();
    }
    public JsonObject generated(TagId tag){
        if(generatedNames.containsKey(tag))return generatedNames.get(tag);
        var result=generate(tag);
        // Exact structured names remain first; token composition expands new namespaces/structures.
        if(result==null||str(result,"source","").startsWith("公共分类 / 原始细分词")){
            var composed=rootLexicon.generated(tag);
            if(composed!=null&&(result==null||!composed.get("partial").getAsBoolean()))result=composed;
        }
        generatedNames.put(tag,result);return result;
    }
    private JsonObject generate(TagId tag){
        int colon=tag.id().indexOf(':');if(colon<0)return null;
        String namespace=tag.id().substring(0,colon);var parts=List.of(tag.id().substring(colon+1).split("/",-1));
        JsonObject chosen=null;
        for(var rule:rules){
            if(!rule.namespaces.contains(namespace)||!rule.registries.contains(tag.registry())||parts.size()!=rule.path.size())continue;
            var slots=new HashMap<String,Word>();boolean valid=true,partial=false;
            for(int i=0;i<parts.size();i++){
                String segment=rule.path.get(i);
                if(segment.startsWith("{")){
                    String slot=segment.substring(1,segment.length()-1),raw=parts.get(i),group=rule.slots.get(slot);var word=lookup(group,raw);
                    // Only unknown slots use word composition; ambiguous explicit meanings stay unresolved.
                    if(word==null&&!byRoot.containsKey(group+"\u0000"+raw)){
                        var composed=rootLexicon.generatedPath(raw,tag.key());
                        if(composed!=null&&!composed.get("partial").getAsBoolean())
                            word=new Word("composed:"+raw,group,str(composed,"name",raw).replace(" ",""),strings(composed,"aliases"),List.of(raw),strings(composed,"pinyin"),str(composed,"description",""));
                    }
                    if(word==null&&rule.fallbackRaw){word=new Word("raw:"+raw,"raw","["+raw+"]",List.of(),List.of(raw),List.of(),"");partial=true;}
                    if(word==null){valid=false;break;}slots.put(slot,word);
                }
                else if(!segment.equals(parts.get(i))){valid=false;break;}
            }
            if(!valid)continue;
            var ordered=new ArrayList<Word>();for(String key:rule.order){var word=slots.containsKey(key)?slots.get(key):words.get(key);if(word==null){valid=false;break;}ordered.add(word);}
            if(!valid){issues.add(new Issue("warning","MISSING_WORD_CONCEPT",rule.id,rule.order.toString()));continue;}
            String name=ordered.stream().map(Word::name).reduce("",String::concat);
            var result=new JsonObject();result.addProperty("name",name);result.addProperty("description",partial?"公共分类已中文化；方括号内细分词保留原始 ID":"规范路径组合名称；不推断复杂用途");
            var english=new ArrayList<String>();for(var word:ordered)english.add(word.roots.isEmpty()?word.id.substring(word.id.lastIndexOf(':')+1):word.roots.getFirst());
            result.add("aliases",array(List.of(String.join("_",english),String.join(" ",english))));
            if(ordered.stream().anyMatch(w->!w.pinyin.isEmpty()))result.add("pinyin",array(List.of(ordered.stream().map(w->w.pinyin.isEmpty()?PinyinSearch.fullPinyin(w.name):w.pinyin.getFirst()).reduce("",String::concat))));
            result.addProperty("source",(partial?"公共分类 / 原始细分词：":"限定路径命名：")+rule.id+" · "+rule.source);
            if(chosen!=null&&!str(chosen,"name","").equals(name)){issues.add(new Issue("warning","AMBIGUOUS_NAME_RULE",tag.key(),str(chosen,"name","")+" / "+name));return null;}
            chosen=result;
        }return chosen;
    }
}
