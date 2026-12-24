package dev.recursivecraft.search;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;
import static dev.recursivecraft.search.SearchMappings.*;

/** Naming only: whole words, explicit English variants and protected compounds never select members. */
public final class SearchRootLexicon {
    private record Entry(String id,String name,List<String> pinyin,String source){}
    private final Map<String,List<Entry>> names=new HashMap<>();
    private final Map<String,JsonObject> searchWords=new LinkedHashMap<>();
    private final List<Issue> issues;
    private int longest=1;
    private static final Pattern SPLIT=Pattern.compile("[_/\\-\\s]+");
    private static final Map<String,String> IRREGULAR=Map.ofEntries(
        Map.entry("child","children"),Map.entry("person","people"),Map.entry("man","men"),Map.entry("woman","women"),
        Map.entry("mouse","mice"),Map.entry("goose","geese"),Map.entry("foot","feet"),Map.entry("tooth","teeth"),
        Map.entry("leaf","leaves"),Map.entry("knife","knives"),Map.entry("wolf","wolves"),Map.entry("shelf","shelves"),
        Map.entry("loaf","loaves"),Map.entry("life","lives"),Map.entry("half","halves"),
        Map.entry("potato","potatoes"),Map.entry("tomato","tomatoes"),Map.entry("fungus","fungi"),Map.entry("cactus","cacti"));
    public static List<String> pieces(String path){return Arrays.stream(SPLIT.split(path.toLowerCase(Locale.ROOT))).filter(s->!s.isBlank()).toList();}
    private static String normalized(String path){return String.join("_",pieces(path));}
    private static String plural(String path){
        int separator=path.lastIndexOf('_');String prefix=separator<0?"":path.substring(0,separator+1),tail=path.substring(separator+1);
        String irregular=IRREGULAR.get(tail);if(irregular!=null)return prefix+irregular;
        if(tail.matches(".*[^aeiou]y"))return prefix+tail.substring(0,tail.length()-1)+"ies";
        if(tail.endsWith("s")||tail.endsWith("x")||tail.endsWith("z")||tail.endsWith("ch")||tail.endsWith("sh"))return path+"es";
        return path+"s";
    }
    public SearchRootLexicon(Compiled compiled,List<Issue> issues){
        this.issues=issues;
        for(var row:compiled.rules().entrySet()){
            var rule=row.getValue();if(!str(rule,"kind","").equals("word")||!str(rule,"group","").equals("tag_root"))continue;
            try{
                String label=str(rule,"name","");if(label.isBlank())throw new IllegalArgumentException("root needs a Chinese name");
                var entry=new Entry(str(rule,"id",""),label,strings(rule,"pinyin"),compiled.sources().getOrDefault(row.getKey(),""));
                var declared=new HashSet<>(strings(rule,"roots"));var roots=new LinkedHashSet<>(declared);roots.addAll(strings(rule,"variants"));
                if(roots.isEmpty())throw new IllegalArgumentException("root needs complete English words");
                for(String raw:roots){
                    String root=normalized(raw);if(root.isBlank())continue;add(root,entry);
                    // Generate plural forms from declared nouns. Never strip s from an arbitrary new word.
                    if(declared.contains(raw)&&rule.has("inflect")&&rule.get("inflect").getAsBoolean())add(plural(root),entry);
                }
                searchWords.put(entry.id,rule);
            }catch(Exception e){issues.add(new Issue("error","INVALID_TAG_ROOT",row.getKey(),e.getMessage()));}
        }
    }
    private void add(String root,Entry entry){
        var values=names.computeIfAbsent(root,k->new ArrayList<>());if(values.stream().noneMatch(e->e.id.equals(entry.id)))values.add(entry);
        longest=Math.max(longest,Math.min(8,pieces(root).size()));
    }
    /** Explicit word filters, separate from actual registry tags and purpose definitions. */
    public List<EnhancedSearchIndex.Condition> searchConditions(){
        var rootsById=new TreeMap<String,Set<String>>();
        names.forEach((root,entries)->entries.forEach(entry->rootsById.computeIfAbsent(entry.id,k->new TreeSet<>()).add(root)));
        var result=new ArrayList<EnhancedSearchIndex.Condition>();
        for(var row:searchWords.entrySet()){
            var rule=row.getValue();String name=str(rule,"name","");var roots=new TreeSet<>(rootsById.getOrDefault(row.getKey(),Set.of()));
            roots.add(name); // The immutable dictionary name is a search root; personal aliases only affect discovery.
            var aliases=new LinkedHashSet<>(strings(rule,"aliases"));aliases.addAll(rootsById.getOrDefault(row.getKey(),Set.of()));
            result.add(new EnhancedSearchIndex.Condition(row.getKey(),name,"词根","名称、物品 ID 或分类标签包含该词根",List.copyOf(aliases),Set.of(),Set.of(),false,
                "词根匹配："+String.join(" / ",rootsById.getOrDefault(row.getKey(),Set.of())),"",List.copyOf(roots),strings(rule,"pinyin"),Set.of()));
        }
        return List.copyOf(result);
    }
    public JsonObject generated(TagId tag){
        return generatedPath(tag.id().substring(tag.id().indexOf(':')+1),tag.key());
    }
    /** Structured naming rules can also translate a complete path slot using the same word table. */
    public JsonObject generatedPath(String path,String context){
        var words=pieces(path);
        if(words.isEmpty()||words.size()>64)return null;
        var labels=new ArrayList<String>();var origins=new ArrayList<String>();var corrections=new ArrayList<String>();
        boolean partial=false,corrected=false;int matched=0;
        for(int i=0;i<words.size();){
            List<Entry> found=null;String phrase="";int width=1;
            for(int n=Math.min(longest,words.size()-i);n>0;n--){
                String candidate=String.join("_",words.subList(i,i+n));var values=names.get(candidate);
                if(values!=null){found=values;phrase=candidate;width=n;break;}
            }
            if(found==null){labels.add("["+words.get(i)+"]");corrections.add(words.get(i));partial=true;i++;continue;}
            var meanings=found.stream().map(Entry::name).distinct().toList();
            if(meanings.size()!=1){
                issues.add(new Issue("warning","AMBIGUOUS_TAG_ROOT",context,phrase+" -> "+meanings));
                labels.add("["+phrase+"]");corrections.add(phrase);partial=true;i+=width;continue;
            }
            var entry=found.getFirst();labels.add(entry.name);matched++;
            origins.add(phrase+" → "+entry.name+" ("+entry.id+")");
            if(entry.pinyin.isEmpty())corrections.add(dev.recursivecraft.client.PinyinSearch.fullPinyin(entry.name));
            else{corrections.add(entry.pinyin.getFirst());corrected=true;}
            i+=width;
        }
        if(matched==0)return null;
        String name=String.join(" ",labels);var result=new JsonObject();result.addProperty("name",name);
        result.addProperty("description",partial?"统一词根组合；方括号内词根暂无中文映射":"统一词根中文组合；仅说明标签名称，不推定用途");
        result.add("aliases",array(List.of(String.join("",labels),String.join("_",words),String.join(" ",words))));
        if(corrected)result.add("pinyin",array(List.of(String.join("",corrections))));
        result.addProperty("source","统一词根组合："+String.join(" / ",origins));
        result.addProperty("partial",partial);return result;
    }
    public static JsonObject statistics(Collection<TagId> tags){
        var counts=new TreeMap<String,Integer>();var examples=new TreeMap<String,List<String>>();
        for(var tag:tags)for(String word:new HashSet<>(pieces(tag.id().substring(tag.id().indexOf(':')+1)))){
            counts.merge(word,1,Integer::sum);var sample=examples.computeIfAbsent(word,k->new ArrayList<>());if(sample.size()<5)sample.add(tag.key());
        }
        var result=new JsonObject();result.addProperty("tagCount",tags.size());result.addProperty("rootCount",counts.size());
        var rows=new JsonArray();counts.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).forEach(entry->{
            var row=new JsonObject();row.addProperty("root",entry.getKey());row.addProperty("tagCount",entry.getValue());row.add("examples",array(examples.get(entry.getKey())));rows.add(row);
        });result.add("roots",rows);return result;
    }
}
