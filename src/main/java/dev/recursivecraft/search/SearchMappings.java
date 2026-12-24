package dev.recursivecraft.search;

import com.google.gson.*;
import java.util.*;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import dev.recursivecraft.search.EnhancedSearchIndex.Condition;

/** Pure mapping compiler. Stored rules reference final registry tags, never recipe files. */
public final class SearchMappings {
    private SearchMappings(){}
    public record TagId(String registry,String id) implements Comparable<TagId>{
        public String key(){return registry+"|"+id;}
        public String conditionId(){return "tag:"+registry+":"+id;}
        @Override public int compareTo(TagId other){return key().compareTo(other.key());}
    }
    public record Universe(Map<TagId,Set<String>> tags,Set<String> items,Map<String,Set<String>> blockItems,Map<String,EnhancedSearchIndex.Fact> properties){
        public Universe(Map<TagId,Set<String>> tags,Set<String> items,Map<String,Set<String>> blockItems){this(tags,items,blockItems,Map.of());}
        public Universe {
            var copy=new TreeMap<TagId,Set<String>>();tags.forEach((k,v)->copy.put(k,Set.copyOf(v)));
            tags=Collections.unmodifiableMap(copy);items=Set.copyOf(items);var blocks=new TreeMap<String,Set<String>>();blockItems.forEach((k,v)->blocks.put(k,Set.copyOf(v)));blockItems=Map.copyOf(blocks);properties=Map.copyOf(properties);
        }
        public Set<String> projected(TagId tag){
            var raw=tags.getOrDefault(tag,Set.of());
            if(tag.registry.equals("minecraft:item"))return raw;
            if(!tag.registry.equals("minecraft:block"))return Set.of();
            var result=new TreeSet<String>();for(String block:raw)result.addAll(blockItems.getOrDefault(block,Set.of()));return Set.copyOf(result);
        }
    }
    public record Document(String source,int priority,JsonObject data){}
    public record Issue(String severity,String code,String rule,String detail){}
    public record Compiled(Map<String,JsonObject> rules,Map<String,String> sources,List<Issue> issues){
        public Compiled{rules=Collections.unmodifiableMap(new LinkedHashMap<>(rules));sources=Map.copyOf(sources);issues=List.copyOf(issues);}
    }
    public record Result(List<Condition> conditions,Map<String,Set<String>> members,
                         Map<String,Map<String,List<String>>> reasons,List<Issue> issues,Universe universe){
        public Result {conditions=List.copyOf(conditions);members=Map.copyOf(members);reasons=Map.copyOf(reasons);issues=List.copyOf(issues);}
        public List<String> why(String rule,String item){return reasons.getOrDefault(rule,Map.of()).getOrDefault(item,List.of());}
    }
    public static Compiled compile(List<Document> documents,Map<String,String> mods){
        var rules=new LinkedHashMap<String,JsonObject>();var sources=new HashMap<String,String>();var issues=new ArrayList<Issue>();
        // Same-priority duplicate IDs are rejected, not silently settled by filename/load order.
        var grouped=new TreeMap<Integer,List<Document>>();for(var d:documents)grouped.computeIfAbsent(d.priority,k->new ArrayList<>()).add(d);
        for(var layer:grouped.values()){
            var candidates=new TreeMap<String,List<Map.Entry<Document,JsonObject>>>();
            for(var document:layer){
                if(document.data.has("loadError")){issues.add(new Issue("error","DOCUMENT_LOAD_FAILED",document.source,document.data.get("loadError").getAsString()));continue;}
                if(!requirements(document.data,mods,document.source,issues))continue;
                for(String section:List.of("dictionary","purposes","types","conditions","vocabulary","tagNameRules","bindings","tagRoots")){
                    if(!document.data.has(section))continue;
                    try{for(var value:document.data.getAsJsonArray(section)){
                        try{var rule=value.getAsJsonObject().deepCopy();String id=str(rule,"id","");if(id.isBlank())throw new IllegalArgumentException("missing stable id");
                            if(!requirements(rule,mods,id,issues))continue;
                            if(!rule.has("kind"))rule.addProperty("kind",switch(section){case "dictionary"->"tag";case "vocabulary","tagRoots"->"word";case "tagNameRules"->"name_rule";case "types"->"type";default->str(rule,"type","").equals("block")?"type":"purpose";});
                            if(section.equals("tagRoots"))rule.addProperty("group","tag_root");
                            if(str(rule,"kind","").equals("word"))id="word:"+id;
                            if(str(rule,"kind","").equals("name_rule"))id="name-rule:"+id;
                            candidates.computeIfAbsent(id,k->new ArrayList<>()).add(Map.entry(document,rule));
                        }catch(Exception e){issues.add(new Issue("error","INVALID_RULE",document.source,e.getMessage()));}
                    }}catch(Exception e){issues.add(new Issue("error","INVALID_DOCUMENT",document.source,e.toString()));}
                }
            }
            for(var entry:candidates.entrySet()){
                String id=entry.getKey();if(entry.getValue().size()!=1){issues.add(new Issue("error","DUPLICATE_ID",id,"same priority: "+entry.getValue().stream().map(e->e.getKey().source).toList()));continue;}
                var candidate=entry.getValue().getFirst();var rule=candidate.getValue();String op=str(rule,"operation","replace");
                if(op.equals("disable")){rules.remove(id);sources.put(id,candidate.getKey().source+" (disabled)");continue;}
                if(!op.equals("append")&&!op.equals("replace")){issues.add(new Issue("error","INVALID_OPERATION",id,op));continue;}
                if(op.equals("append")&&rules.containsKey(id)){
                    var original=rules.get(id);if(!str(original,"kind","").equals(str(rule,"kind",""))){issues.add(new Issue("error","KIND_CONFLICT",id,"append cannot change kind"));continue;}
                    var merged=original.deepCopy();for(var field:rule.entrySet()){
                        if(field.getKey().equals("id")||field.getKey().equals("operation"))continue;
                        if(field.getValue().isJsonArray()){
                            var values=merged.has(field.getKey())&&merged.get(field.getKey()).isJsonArray()?merged.getAsJsonArray(field.getKey()).deepCopy():new JsonArray();
                            for(var value:field.getValue().getAsJsonArray())if(!values.contains(value))values.add(value.deepCopy());merged.add(field.getKey(),values);
                        }else merged.add(field.getKey(),field.getValue().deepCopy());
                    }
                    rule=merged;
                }
                rules.put(id,rule);sources.put(id,candidate.getKey().source);
            }
        }
        return new Compiled(rules,sources,issues);
    }
    private static boolean requirements(JsonObject data,Map<String,String> mods,String id,List<Issue> issues){
        if(!data.has("requiresMods"))return true;
        try{for(var e:data.getAsJsonObject("requiresMods").entrySet()){
            String version=mods.get(e.getKey());String range=e.getValue().getAsString();
            boolean supported=version!=null&&(range.equals("*")||((range.startsWith("[")||range.startsWith("("))?VersionRange.createFromVersionSpec(range).containsVersion(new DefaultArtifactVersion(version)):range.equals(version)));
            if(!supported){
                issues.add(new Issue("info","INCOMPATIBLE_MOD",id,e.getKey()+" required "+range+", loaded "+version));return false;}
        }}catch(Exception e){issues.add(new Issue("error","INVALID_REQUIREMENT",id,e.toString()));return false;}
        return true;
    }
    public static Result resolve(Compiled compiled,Universe universe){return new Resolver(compiled,universe).run();}
    private static final class Resolver {
        final Compiled compiled;final Universe universe;final List<Issue> issues=new ArrayList<>();
        final Map<String,Set<String>> members=new LinkedHashMap<>();final Map<String,Map<String,List<String>>> reasons=new LinkedHashMap<>();
        final Set<String> visiting=new LinkedHashSet<>(),invalid=new HashSet<>();
        final SearchLexicon lexicon;
        final Map<String,JsonObject> effective=new LinkedHashMap<>();
        Resolver(Compiled c,Universe u){compiled=c;universe=u;issues.addAll(c.issues);lexicon=new SearchLexicon(c,issues);
            c.rules.forEach((id,rule)->effective.put(id,SearchLexicon.metadata(rule)?rule:lexicon.effective(id,rule)));}
        Result run(){
            for(var e:effective.entrySet())if(!SearchLexicon.metadata(e.getValue()))expand(e.getKey());
            var conditions=new LinkedHashMap<String,Condition>();
            var rootConditions=lexicon.rootConditions();
            var rootFacts=List.copyOf(universe.properties.values());
            var rootMembers=EnhancedSearchIndex.rootMemberships(rootFacts,rootConditions);
            for(var condition:rootConditions){
                conditions.put(condition.id(),condition);
                var matching=rootMembers.getOrDefault(condition.id(),new BitSet());var values=new TreeSet<String>();var why=new TreeMap<String,List<String>>();
                matching.stream().forEach(index->{String item=rootFacts.get(index).id();values.add(item);why.put(item,List.of(condition.source()));});
                members.put(condition.id(),Set.copyOf(values));reasons.put(condition.id(),why);
            }
            for(var tag:universe.tags.keySet()){
                var generated=lexicon.generated(tag);var aliases=new LinkedHashSet<>(List.of(tag.id,"#"+tag.id,tag.key()));
                if(generated!=null)aliases.addAll(strings(generated,"aliases"));
                conditions.put(tag.conditionId(),new Condition(tag.conditionId(),generated==null?tag.id:str(generated,"name",tag.id),tag.registry.equals("minecraft:item")?"物品标签":"方块标签",
                    generated==null?"暂无中文说明":str(generated,"description",""),List.copyOf(aliases),Set.of(),Set.of(tag.key()),false,tag.registry+" #"+tag.id+(generated==null?"":" · "+str(generated,"source","")),"",List.of(),generated==null?List.of():strings(generated,"pinyin"),Set.of()));
            }
            for(var entry:effective.entrySet()){
                String id=entry.getKey();var rule=entry.getValue();if(invalid.contains(id))continue;
                if(SearchLexicon.metadata(rule))continue;
                String kind=str(rule,"kind","");boolean blocks=kind.equals("type")&&str(rule,"type","").equals("block");
                if(kind.equals("tag")){
                    TagId tag=tag(rule);if(!universe.tags.containsKey(tag))continue;
                    var generated=lexicon.generated(tag);
                    if(generated!=null&&(!rule.has("useGeneratedAliases")||rule.get("useGeneratedAliases").getAsBoolean())){
                        var aliases=new LinkedHashSet<>(strings(generated,"aliases"));aliases.addAll(strings(rule,"aliases"));rule=rule.deepCopy();rule.add("aliases",array(aliases));
                        if(!rule.has("pinyin")&&generated.has("pinyin"))rule.add("pinyin",generated.get("pinyin").deepCopy());}
                    // A translated row replaces its raw row, preserving the typed stable tag ID.
                    conditions.remove(tag.conditionId());
                    conditions.put(id,new Condition(id,str(rule,"name",tag.id),str(rule,"category",tag.registry.equals("minecraft:item")?"物品标签":"方块标签"),
                        str(rule,"description","已审核中文映射"),aliases(rule,tag),Set.of(),Set.of(tag.key()),false,tag.registry+" #"+tag.id+" · 精确映射 · "+compiled.sources.get(id),"",List.of(),strings(rule,"pinyin"),Set.of()));
                }else conditions.put(id,new Condition(id,str(rule,"name",id),str(rule,"category",kind.equals("type")?"类型":"用途"),str(rule,"description",""),strings(rule,"aliases"),
                    members.getOrDefault(id,Set.of()),Set.of(),blocks,(kind.equals("type")?"物品数据判断："+str(rule,"type",""):!strings(rule,"searchRoots").isEmpty()?"材料词根："+strings(rule,"searchRoots")+" · 名称 / 物品路径 / 标签路径":"用途规则："+id+" · "+summary(rule))+" · "+compiled.sources.get(id),kind.equals("type")?str(rule,"type",""):"",strings(rule,"searchRoots"),strings(rule,"pinyin"),excluded(rule)));
                for(String item:strings(rule,"positive"))example(id,item,true);
                for(String item:strings(rule,"negative"))example(id,item,false);
            }
            var aliases=new TreeMap<String,Set<String>>();for(var c:conditions.values()){
                var words=new ArrayList<>(c.aliases());words.add(c.name());for(String word:words)aliases.computeIfAbsent(word,k->new TreeSet<>()).add(c.id());
            }
            aliases.forEach((word,ids)->{if(ids.size()>1)issues.add(new Issue("warning","ALIAS_CONFLICT",word,String.join(", ",ids)));});
            return new Result(List.copyOf(conditions.values()),members,reasons,issues,universe);
        }
        void example(String id,String item,boolean expected){
            if(!universe.items.contains(item)){issues.add(new Issue("warning","MISSING_EXAMPLE_ITEM",id,item));return;}
            if(members.getOrDefault(id,Set.of()).contains(item)!=expected)issues.add(new Issue("error","EXAMPLE_FAILED",id,(expected?"must include ":"must exclude ")+item));
        }
        Set<String> expand(String id){
            if(members.containsKey(id))return members.get(id);
            if(!visiting.add(id)){invalid.addAll(visiting);issues.add(new Issue("error","CYCLE",id,String.join(" -> ",visiting)+" -> "+id));return Set.of();}
            if(visiting.size()>64){invalid.addAll(visiting);issues.add(new Issue("error","GRAPH_DEPTH_LIMIT",id,"concept references exceed 64 levels"));visiting.remove(id);return Set.of();}
            var rule=effective.get(id);var values=new TreeSet<String>();var why=new TreeMap<String,List<String>>();
            if(rule==null){issues.add(new Issue("warning","MISSING_CONCEPT",id,"referenced concept does not exist"));visiting.remove(id);return Set.of();}
            try{
                String kind=str(rule,"kind","");
                if(kind.equals("type")){
                    String type=str(rule,"type","");
                    if(!SearchResourceTypes.supportedPredicate(type))throw new IllegalArgumentException("unsupported type");
                    if(type.equals("block"))for(var block:universe.blockItems.values())for(String item:block)add(values,why,item,"BlockItem");
                    else for(var fact:universe.properties.values())if(EnhancedSearchIndex.property(type,fact))add(values,why,fact.id(),"default ItemStack data: "+type);
                }else if(kind.equals("tag"))includeTag(id,tag(rule),values,why);
                else if(kind.equals("purpose")){
                    for(var t:tags(rule,"tags"))includeTag(id,t,values,why);
                    for(String item:strings(rule,"items")){
                        if(universe.items.contains(item))add(values,why,item,"explicit item "+item);
                        else issues.add(new Issue("warning","MISSING_ITEM",id,item));
                    }
                    for(String ref:strings(rule,"concepts"))for(String item:expand(ref)){
                        for(String path:reasons.getOrDefault(ref,Map.of()).getOrDefault(item,List.of("concept "+ref)))add(values,why,item,"concept "+ref+" -> "+path);
                    }
                    if(id.equals("material:any"))for(var e:effective.entrySet())if(!e.getKey().equals(id)&&!SearchLexicon.metadata(e.getValue())&&(e.getKey().startsWith("material:")||str(e.getValue(),"category","").equals("材料")))for(String item:expand(e.getKey()))add(values,why,item,"material concept "+e.getKey());
                    if(!strings(rule,"searchRoots").isEmpty()){
                        var condition=new Condition(id,str(rule,"name",id),"材料","",strings(rule,"aliases"),Set.of(),Set.of(),false,"","",strings(rule,"searchRoots"),List.of(),Set.of());
                        for(var fact:universe.properties.values())if(EnhancedSearchIndex.rootMatches(condition,fact))add(values,why,fact.id(),"material root "+strings(rule,"searchRoots")+" matched name/id/tag paths");
                    }
                    var excluded=new TreeSet<String>();for(var t:tags(rule,"excludeTags")){
                        includeTag(id,t,excluded,new HashMap<>());
                    }
                    for(String item:strings(rule,"excludeItems")){
                        if(!universe.items.contains(item))issues.add(new Issue("warning","MISSING_EXCLUDED_ITEM",id,item));excluded.add(item);
                    }
                    values.removeAll(excluded);excluded.forEach(why::remove);
                    if(values.isEmpty())issues.add(new Issue("warning","EMPTY_PURPOSE",id,"no final members"));
                }else throw new IllegalArgumentException("unsupported kind "+kind);
            }catch(Exception e){invalid.add(id);issues.add(new Issue("error","INVALID_RULE",id,e.toString()));}
            visiting.remove(id);if(invalid.contains(id)){values.clear();why.clear();}
            members.put(id,Set.copyOf(values));var immutable=new TreeMap<String,List<String>>();why.forEach((k,v)->immutable.put(k,List.copyOf(v)));reasons.put(id,Map.copyOf(immutable));return members.get(id);
        }
        Set<String> excluded(JsonObject rule){
            var result=new TreeSet<>(strings(rule,"excludeItems"));for(var tag:tags(rule,"excludeTags"))result.addAll(universe.projected(tag));return Set.copyOf(result);
        }
        void includeTag(String id,TagId tag,Set<String> values,Map<String,List<String>> why){
            if(!tag.registry.equals("minecraft:item")&&!tag.registry.equals("minecraft:block")){issues.add(new Issue("error","UNSUPPORTED_REGISTRY",id,tag.key()));return;}
            if(!universe.tags.containsKey(tag)){issues.add(new Issue("warning","MISSING_TAG",id,tag.key()));return;}
            if(universe.tags.get(tag).isEmpty())issues.add(new Issue("info","EMPTY_TAG",id,tag.key()));
            for(String item:universe.projected(tag))add(values,why,item,"tag "+tag.key());
        }
        void add(Set<String> values,Map<String,List<String>> why,String item,String origin){values.add(item);var paths=why.computeIfAbsent(item,k->new ArrayList<>());if(!paths.contains(origin))paths.add(origin);}
    }
    public static JsonObject report(Result result,Universe previous){
        var root=new JsonObject();var issues=new JsonArray();for(var issue:result.issues){var o=new JsonObject();o.addProperty("severity",issue.severity);o.addProperty("code",issue.code);o.addProperty("rule",issue.rule);o.addProperty("detail",issue.detail);issues.add(o);}root.add("issues",issues);
        var tags=new JsonArray();for(var entry:result.universe.tags.entrySet()){
            var o=new JsonObject();o.addProperty("registry",entry.getKey().registry);o.addProperty("id",entry.getKey().id);o.add("members",array(entry.getValue()));o.addProperty("count",entry.getValue().size());tags.add(o);
        }root.add("tags",tags);root.add("tagRootStatistics",SearchRootLexicon.statistics(result.universe.tags.keySet()));
        var concepts=new JsonObject();result.members.forEach((id,values)->concepts.add(id,array(values)));root.add("resolvedMembers",concepts);
        var reasons=new JsonObject();result.reasons.forEach((id,values)->{var o=new JsonObject();values.forEach((item,paths)->o.add(item,array(paths)));reasons.add(id,o);});root.add("reasons",reasons);
        var changes=new JsonArray();if(previous!=null){var keys=new TreeSet<>(previous.tags.keySet());keys.addAll(result.universe.tags.keySet());for(var key:keys){
            var old=previous.tags.get(key);var next=result.universe.tags.get(key);if(Objects.equals(old,next))continue;
            var o=new JsonObject();o.addProperty("tag",key.key());o.addProperty("status",old==null?"added":next==null?"removed":"changed");
            var added=new TreeSet<>(next==null?Set.<String>of():next);if(old!=null)added.removeAll(old);var removed=new TreeSet<>(old==null?Set.<String>of():old);if(next!=null)removed.removeAll(next);
            o.add("added",array(added));o.add("removed",array(removed));changes.add(o);
        }}root.add("tagChanges",changes);root.addProperty("hasPreviousSnapshot",previous!=null);return root;
    }
    static List<String> aliases(JsonObject rule,TagId tag){var names=new LinkedHashSet<>(strings(rule,"aliases"));names.add(tag.id);names.add("#"+tag.id);names.add(tag.key());return List.copyOf(names);}
    public static TagId tag(JsonObject o){return new TagId(str(o,"registry","minecraft:item"),str(o,"tag",""));}
    static List<TagId> tags(JsonObject o,String key){var tags=new ArrayList<TagId>();if(o.has(key))for(var v:o.getAsJsonArray(key))tags.add(v.isJsonPrimitive()?new TagId("minecraft:item",v.getAsString()):tag(v.getAsJsonObject()));return tags;}
    public static List<String> strings(JsonObject o,String key){var values=new ArrayList<String>();if(o.has(key))for(var v:o.getAsJsonArray(key))values.add(v.getAsString());return values;}
    public static String str(JsonObject o,String key,String fallback){return o.has(key)?o.get(key).getAsString():fallback;}
    static String summary(JsonObject o){return "标签 "+tags(o,"tags")+" / 概念 "+strings(o,"concepts");}
    static JsonArray array(Collection<String> values){var a=new JsonArray();values.stream().sorted().forEach(a::add);return a;}
}
