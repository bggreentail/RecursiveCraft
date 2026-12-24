package dev.recursivecraft.search;

import java.util.*;
import java.util.regex.Pattern;
import dev.recursivecraft.client.PinyinSearch;

/** Immutable memberships with host-local query/quantity caches. Never reads recipes or worlds. */
public final class EnhancedSearchIndex {
    public record Fact(String id,String name,boolean block,Set<String> tags,int maxStack,int maxDamage,boolean food,boolean tool,String modName,String resourceKind,int damage) {
        public Fact(String id,String name,boolean block,Set<String> tags,int maxStack,int maxDamage,boolean food,boolean tool,String modName,String resourceKind){this(id,name,block,tags,maxStack,maxDamage,food,tool,modName,resourceKind,0);}
        public Fact(String id,String name,boolean block,Set<String> tags,int maxStack,int maxDamage,boolean food,boolean tool,String modName){this(id,name,block,tags,maxStack,maxDamage,food,tool,modName,"item");}
        public Fact(String id,String name,boolean block,Set<String> tags){this(id,name,block,tags,64,0,false,false,namespace(id));}
        public Fact { tags=Set.copyOf(tags); }
    }
    public record Condition(String id,String name,String category,String description,List<String> aliases,
                            Set<String> items,Set<String> tags,boolean blocks,String provenance,String predicate,List<String> roots,List<String> pinyin,Set<String> excluded) {
        public Condition(String id,String name,String category,String description,List<String> aliases,Set<String> items,Set<String> tags,boolean blocks,String provenance,String predicate){this(id,name,category,description,aliases,items,tags,blocks,provenance,predicate,List.of(),List.of(),Set.of());}
        public Condition(String id,String name,String category,String description,List<String> aliases,Set<String> items,Set<String> tags,boolean blocks){this(id,name,category,description,aliases,items,tags,blocks,"","");}
        public Condition(String id,String name,String category,String description,List<String> aliases,Set<String> items,Set<String> tags,boolean blocks,String provenance){this(id,name,category,description,aliases,items,tags,blocks,provenance,"");}
        public Condition { aliases=List.copyOf(aliases);items=Set.copyOf(items);tags=Set.copyOf(tags);roots=List.copyOf(roots);pinyin=List.copyOf(pinyin);excluded=Set.copyOf(excluded); }
        public String source(){
            if(!provenance.isBlank())return provenance;
            if(blocks)return "类型判断：BlockItem";
            if(!tags.isEmpty())return String.join(", ",new TreeSet<>(tags));
            return "独立用途映射 · "+id;
        }
        public boolean exact(String text){String q=normalize(text);return normalize(id).equals(q)||normalize(name).equals(q)||aliases.stream().anyMatch(a->normalize(a).equals(q));}
        private static boolean technical(String word){return word.contains(":")||word.contains("|")||word.startsWith("#");}
        int rank(String text){
            String q=normalize(text);boolean roman=roman(q);return rank(q,roman,roman?PinyinSearch.prepareQuery(q):"");
        }
        int rank(String q,boolean roman,String pinyinQuery){
            if(q.isEmpty())return description.equals("暂无中文说明")?5:0;
            if(q.contains("*")){
                if(wildcard(name,q)||aliases.stream().filter(a->!technical(a)).anyMatch(a->wildcard(a,q)))return 0;
                if(wildcard(PinyinSearch.fullPinyin(name),q))return 2;
                if(wildcard(id.startsWith("mod:")?id.substring(4):id,q)||tags.stream().anyMatch(t->wildcard(t.substring(t.lastIndexOf('|')+1),q))||aliases.stream().filter(Condition::technical).anyMatch(a->wildcard(a,q)))return 3;
                return -1;
            }
            if(normalize(name).equals(q))return 0;
            for(String alias:aliases)if(!technical(alias)&&normalize(alias).equals(q))return 0;
            if(!technical(name)&&normalize(name).contains(q))return 1;
            for(String alias:aliases)if(!technical(alias)&&normalize(alias).contains(q))return 1;
            if(roman){
                if(!technical(name)){
                    if(pinyin.isEmpty()){if(PinyinSearch.matchesPreparedName(name,pinyinQuery))return 2;}
                    else for(String value:pinyin)if(normalize(value).contains(q))return 2;
                }
                for(String alias:aliases)if(!technical(alias)&&!alias.equals(name)&&PinyinSearch.matchesPreparedName(alias,pinyinQuery))return 2;
            }
            if(normalize(id.startsWith("mod:")?id.substring(4):id).contains(q))return 3;
            for(String tag:tags)if(normalize(tag).contains(q))return 3;
            for(String alias:aliases)if(technical(alias)&&normalize(alias).contains(q))return 3;
            if(normalize(category).contains(q)||roman&&PinyinSearch.matchesPreparedName(category,pinyinQuery))return 5;
            return -1;
        }
        boolean suggests(String text){return rank(text)>=0;}
        boolean exactPinyin(String text){
            String word=normalize(text);if(!roman(word))return false;
            if(!technical(name)&&(pinyin.isEmpty()?PinyinSearch.fullPinyin(name).equals(word):pinyin.stream().anyMatch(p->normalize(p).equals(word))))return true;
            return aliases.stream().filter(a->!technical(a)&&!a.equals(name)).anyMatch(a->PinyinSearch.fullPinyin(a).equals(word));
        }
        /** Within the same match tier, broad semantic conditions precede individual registry tags. */
        public int suggestionPriority(){
            if(category.equals("词根"))return -10;
            if(blocks||category.equals("类型")||category.equals("属性")||id.startsWith("type:")||id.startsWith("attribute:"))return 0;
            if(id.equals("material:any"))return 5;
            if(tags.isEmpty()&&!id.startsWith("mod:"))return 10;
            if(id.startsWith("mod:"))return 20;
            int depth=Integer.MAX_VALUE;
            for(String tag:tags){int count=0;for(int i=0;i<tag.length();i++)if(tag.charAt(i)=='/')count++;depth=Math.min(depth,count);}
            if(depth==Integer.MAX_VALUE)depth=0;
            return 40+depth;
        }
        public String insertion(){return id.startsWith("mod:")?id.substring(4):source().contains("统一词根组合")?name.replace(" ",""):name;}
    }
    public record Token(int start,int end,String text,String bindingKey,boolean mod,int selectorStart) {
        public Token(int start,int end,String text,String bindingKey){this(start,end,text,bindingKey,false,start);}
    }
    public record Term(Token token,Condition condition,boolean ambiguous) {
        public String label(){if(token.mod&&condition==null&&!ambiguous)return "模组匹配："+token.text;return ambiguous?"待选择："+token.text:condition==null?(token.text.contains("*")?"通配匹配：":"名称包含：")+token.text+(roman(token.text)?"（含拼音）":""):condition.category+"："+condition.name;}
    }
    public sealed interface Expression permits Leaf,Join,Negation {}
    public record Leaf(Term term,boolean committed) implements Expression {}
    public record Join(String operator,Expression left,Expression right) implements Expression {}
    public record Negation(Expression child) implements Expression {}
    public record Query(boolean enhanced,List<Term> terms,Token editing,Expression expression,String error) {
        public Query(boolean enhanced,List<Term> terms,Token editing){this(enhanced,terms,editing,null,"");}
        public String relation(Term term){return relationOf(expression,term.token.bindingKey,false,false);}
        public String explanation(){return render(expression,null,true);}
        public List<Term> allTerms(){var values=new ArrayList<Term>();collect(expression,values);return List.copyOf(values);}
        public String previewLabel(){var t=preview(expression);return t==null?"":"输入中 · "+t.label();}
    }
    public record Suggestion(Condition condition,int count,List<Integer> examples,Term removal,String matchSource,boolean pending) {
        public Suggestion(Condition condition,int count,List<Integer> examples,Term removal,String matchSource){this(condition,count,examples,removal,matchSource,false);}
        public Suggestion(Condition condition,int count,List<Integer> examples,Term removal){this(condition,count,examples,removal,"");}
        public Suggestion(Condition condition,int count,List<Integer> examples){this(condition,count,examples,null);}
    }
    private final List<Fact> facts;
    private final List<Condition> conditions;
    private final Map<String,Condition> byCondition=new HashMap<>();
    private final Set<String> exactWords=new HashSet<>();
    private final Map<String,List<Condition>> exactConditions=new HashMap<>();
    private record Candidate(Condition condition,int rank,boolean member,int priority,boolean exactPinyin){}
    private static final Comparator<Candidate> CANDIDATE_ORDER=Comparator.comparingInt(Candidate::rank)
            .thenComparingInt(a->a.exactPinyin?0:1).thenComparingInt(Candidate::priority)
            .thenComparing(a->a.condition.category).thenComparing(a->a.condition.name).thenComparing(a->a.condition.id);
    private final List<Candidate> emptyCandidates,emptyModCandidates;
    private final Map<String,BitSet> masks=new HashMap<>(),names=new HashMap<>();
    private Query countContext;
    private final Map<Expression,BitSet> countConstants=new IdentityHashMap<>();
    private final Map<String,BitSet> modNames=new HashMap<>();
    private final BitSet all=new BitSet();
    private static final Pattern WORD=Pattern.compile("[^\\s()]+|[()]");
    private static final Pattern ATTRIBUTE=Pattern.compile("(最大耐久|剩余耐久|已损耐久|耐久|堆叠上限|AE库存|库存数量|数量|库存)(大于等于|小于等于|不低于|不高于|大于|小于|等于|>=|<=|>|<|=)([0-9]{1,19})");
    private static final Pattern STOCK_QUERY=Pattern.compile("(?:AE库存|库存数量|数量|库存)(?:大于|小于|等于|不低于|不高于|[<>=])");
    private static final List<String> ATTRIBUTE_EXAMPLES=List.of();
    private static String namespace(String id){int p=id.indexOf(':');return p<0?id:id.substring(0,p);}

    public EnhancedSearchIndex(List<Fact> facts,List<Condition> definitions){
        this.facts=List.copyOf(facts);facts.forEach(f->PinyinSearch.prepareName(f.name));var catalog=new LinkedHashMap<String,Condition>();definitions.forEach(c->catalog.put(c.id,c));
        var tags=new TreeSet<String>();facts.forEach(f->tags.addAll(f.tags));
        var representedTags=new HashSet<String>();catalog.values().forEach(c->representedTags.addAll(c.tags));
        for(String key:tags){
            int split=key.indexOf('|');String registry=split<0?"":key.substring(0,split),tag=key.substring(split+1);
            if(split>=0&&representedTags.contains(key))continue;
            String id=split<0?"tag:"+tag:"tag:"+registry+":"+tag;
            catalog.putIfAbsent(id,new Condition(id,tag,SearchResourceTypes.tagCategory(registry),"暂无中文说明",List.of(tag,"#"+tag,key),Set.of(),Set.of(key),false,registry.isEmpty()?tag:registry+" #"+tag));
        }
        var mods=new TreeMap<String,String>();for(var f:facts)mods.putIfAbsent(namespace(f.id),f.modName);
        mods.forEach((id,name)->catalog.putIfAbsent("mod:"+id,new Condition("mod:"+id,name,"模组","注册物品的命名空间："+id,List.of(id,name),Set.of(),Set.of(),false,"注册表命名空间 / 模组元数据","mod:"+id)));
        conditions=List.copyOf(catalog.values());conditions.forEach(c->{
            byCondition.put(c.id,c);exactWords.add(normalize(c.id));exactWords.add(normalize(c.name));
            c.aliases.forEach(alias->exactWords.add(normalize(alias)));
            var words=new LinkedHashSet<String>();words.add(normalize(c.id));words.add(normalize(c.name));
            c.aliases.forEach(alias->words.add(normalize(alias)));
            for(String word:words)exactConditions.computeIfAbsent(word,k->new ArrayList<>()).add(c);
            PinyinSearch.prepareName(c.name);c.aliases.forEach(PinyinSearch::prepareName);
        });all.set(0,facts.size());
        exactConditions.replaceAll((word,values)->List.copyOf(values));
        Map<String,BitSet> byTag=new HashMap<>(),byId=new HashMap<>(),byMod=new HashMap<>();BitSet blocks=new BitSet();
        for(int i=0;i<facts.size();i++){Fact f=facts.get(i);
            byMod.computeIfAbsent(namespace(f.id),k->new BitSet()).set(i);
            // Explicit item bindings must not collect a fluid/chemical with the same registry ID.
            if(f.resourceKind.equals("item")){byId.computeIfAbsent(f.id,k->new BitSet()).set(i);
            }
            if(f.block)blocks.set(i);for(String tag:f.tags)byTag.computeIfAbsent(tag,k->new BitSet()).set(i);}
        var rootMembers=rootMemberships(facts,conditions.stream().filter(c->c.category.equals("词根")).toList());
        var substringMembers=substringRootMemberships(facts,conditions);
        for(Condition c:conditions){BitSet b=new BitSet();
            if(c.predicate.startsWith("mod:"))b.or(byMod.getOrDefault(c.predicate.substring(4),new BitSet()));
            else if(!c.predicate.isEmpty()){for(int i=0;i<facts.size();i++)if(property(c.predicate,facts.get(i)))b.set(i);}
            else if(c.blocks)b.or(blocks);
            else{for(String id:c.items)b.or(byId.getOrDefault(id,new BitSet()));for(String tag:c.tags)b.or(byTag.getOrDefault(tag,new BitSet()));}
            if(c.category.equals("词根"))b.or(rootMembers.getOrDefault(c.id,new BitSet()));
            else for(String root:c.roots){var members=substringMembers.get(normalize(root));if(members!=null)b.or(members);}
            for(String id:c.excluded)b.andNot(byId.getOrDefault(id,new BitSet()));
            masks.put(c.id,b);}
        if(masks.containsKey("material:any"))for(var c:conditions)if(!c.id.equals("material:any")&&(c.id.startsWith("material:")||c.category.equals("材料")))masks.get("material:any").or(masks.get(c.id));
        if(byCondition.containsKey("material:any"))for(String id:byCondition.get("material:any").excluded)masks.get("material:any").andNot(byId.getOrDefault(id,new BitSet()));
        var empty=new ArrayList<Candidate>();
        for(var c:conditions)empty.add(candidate(c,c.rank(""),false,""));
        empty.sort(CANDIDATE_ORDER);emptyCandidates=List.copyOf(empty);
        emptyModCandidates=empty.stream().filter(c->c.condition.id.startsWith("mod:")&&c.rank<5).toList();
    }
    /** Share completed read-only membership masks, but never another host's stock or query caches. */
    public EnhancedSearchIndex fork(){return new EnhancedSearchIndex(this);}
    private EnhancedSearchIndex(EnhancedSearchIndex source){
        facts=source.facts;conditions=source.conditions;emptyCandidates=source.emptyCandidates;emptyModCandidates=source.emptyModCandidates;
        for(var c:conditions){byCondition.put(c.id,c);masks.put(c.id,source.masks.get(c.id));}
        exactWords.addAll(source.exactWords);exactConditions.putAll(source.exactConditions);all.or(source.all);
    }
    /** Substring semantics are distinct from tokenized vocabulary roots. Normalize each unique text once. */
    private static Map<String,BitSet> substringRootMemberships(List<Fact> facts,List<Condition> conditions){
        var roots=new LinkedHashMap<String,BitSet>();
        for(var c:conditions)if(!c.category.equals("词根"))for(String root:c.roots){String q=normalize(root);if(!q.isEmpty())roots.computeIfAbsent(q,k->new BitSet());}
        if(roots.isEmpty())return roots;
        var texts=new HashMap<String,List<BitSet>>();var tagPaths=new HashMap<String,String>();
        for(int i=0;i<facts.size();i++){
            var fact=facts.get(i);addSubstringMembers(fact.name,i,roots,texts);
            addSubstringMembers(fact.id.substring(fact.id.indexOf(':')+1),i,roots,texts);
            for(String tag:fact.tags){String path=tagPaths.computeIfAbsent(tag,t->{String p=normalize(t.substring(t.lastIndexOf(':')+1));return searchableTagPath(p)?p:"";});
                if(!path.isEmpty())addSubstringMembers(path,i,roots,texts);}
        }
        return roots;
    }
    private static void addSubstringMembers(String raw,int index,Map<String,BitSet> roots,Map<String,List<BitSet>> texts){
        for(var mask:texts.computeIfAbsent(raw,text->{String normalized=normalize(text);var matches=new ArrayList<BitSet>();
            for(var entry:roots.entrySet())if(normalized.contains(entry.getKey()))matches.add(entry.getValue());return List.copyOf(matches);}))mask.set(index);
    }
    public static boolean rootMatches(Condition c,Fact f){
        if(c.roots.isEmpty())return false;
        String name=normalize(f.name),path=normalize(f.id.substring(f.id.indexOf(':')+1));
        // Search roots belong to the binding. Renaming or adding personal aliases must never change members.
        for(String root:c.roots){String q=normalize(root);if(q.isEmpty())continue;
            if(name.contains(q)||path.contains(q)||f.tags.stream().anyMatch(t->materialTagPath(t,q)))return true;}return false;
    }
    /** One pass over the safe snapshot; shared roots and English variants reuse the same masks. */
    public static Map<String,BitSet> rootMemberships(List<Fact> facts,List<Condition> conditions){
        var owners=new HashMap<String,List<String>>();var chinese=new HashMap<String,List<String>>();int maxChinese=0;
        for(var condition:conditions)for(String root:condition.roots){
            String key=String.join("_",SearchRootLexicon.pieces(root));if(key.isBlank())continue;
            owners.computeIfAbsent(key,k->new ArrayList<>()).add(condition.id);
            if(root.codePoints().anyMatch(ch->Character.UnicodeScript.of(ch)==Character.UnicodeScript.HAN)){
                String word=normalize(root);chinese.computeIfAbsent(word,k->new ArrayList<>()).add(condition.id);maxChinese=Math.max(maxChinese,word.length());
            }
        }
        var result=new HashMap<String,BitSet>();conditions.forEach(c->result.put(c.id,new BitSet()));
        if(owners.isEmpty())return result;
        for(int index=0;index<facts.size();index++){
            var fact=facts.get(index);rootText(fact.name,owners,result,index);rootText(fact.id.substring(fact.id.indexOf(':')+1),owners,result,index);
            for(String tag:fact.tags){String path=tag.substring(tag.lastIndexOf(':')+1);if(searchableTagPath(path))rootText(path,owners,result,index);}
            String name=normalize(fact.name);
            for(int start=0;start<name.length();start++)for(int end=start+1;end<=Math.min(name.length(),start+maxChinese);end++){
                var ids=chinese.get(name.substring(start,end));if(ids!=null)for(String id:ids)result.get(id).set(index);
            }
        }
        return result;
    }
    private static void rootText(String text,Map<String,List<String>> owners,Map<String,BitSet> result,int index){
        var words=SearchRootLexicon.pieces(text);
        for(int start=0;start<words.size();start++){
            var phrase=new StringBuilder();
            for(int end=start;end<Math.min(words.size(),start+8);end++){
                if(end>start)phrase.append('_');phrase.append(words.get(end));
                var ids=owners.get(phrase.toString());if(ids!=null)for(String id:ids)result.get(id).set(index);
            }
        }
    }
    /** Mining requirements and world-generation protection tags describe behavior, not material. */
    private static boolean materialTagPath(String tag,String root){
        String path=normalize(tag.substring(tag.lastIndexOf(':')+1));
        return searchableTagPath(path)&&path.contains(root);
    }
    private static boolean searchableTagPath(String raw){
        String path=normalize(raw);
        if(path.startsWith("mineable/")||path.startsWith("needs_")||path.startsWith("incorrect_for_")
            ||path.startsWith("lava_pool_")||path.startsWith("worldgen/")||path.startsWith("features/")
            ||path.startsWith("valid_features/")||path.startsWith("can_")||path.startsWith("cannot_")
            ||path.contains("_cannot_")||path.contains("_can_replace")||path.contains("_replaceable")
            ||path.contains("_spawning_")||path.endsWith("_immune")||path.endsWith("_resistant"))return false;
        return true;
    }
    public static boolean property(String predicate,Fact f){
        if(predicate.startsWith("mod:"))return namespace(f.id).equals(predicate.substring(4));
        if(SearchResourceTypes.isResourceKind(predicate))return f.resourceKind.equals(predicate);
        if(!f.resourceKind.equals("item"))return false;
        return switch(predicate){case "food"->f.food;case "tool"->f.tool||f.tags.contains("minecraft:item|c:tools");case "stackable"->f.maxStack>1;case "block"->f.block;default->false;};
    }
    public List<Fact> facts(){return facts;}
    public List<Condition> conditions(){return conditions;}
    public Condition condition(String id){return byCondition.get(id);}
    public boolean hasCompletion(String word){if(attribute(word)!=null||ATTRIBUTE_EXAMPLES.stream().anyMatch(w->w.startsWith(word))||conditions.stream().anyMatch(c->c.suggests(word)))return true;
        var member=nameMask(word);return conditions.stream().anyMatch(c->!c.tags.isEmpty()&&masks.get(c.id).intersects(member));}
    public boolean hasExact(String word){return attribute(word)!=null||exactWords.contains(normalize(word));}
    public static boolean enhanced(String text){return text!=null&&(text.startsWith("！")||text.startsWith("!"));}
    public static String normalize(String s){return s.toLowerCase(Locale.ROOT);}
    private static boolean roman(String text){String q=normalize(text);return !q.isEmpty()&&q.chars().allMatch(ch->ch>='a'&&ch<='z'||ch=='ü');}
    /** Retained for binary compatibility; inventory is display-only. */
    public static boolean usesStock(String text){return false;}
    public void stockQuantities(long[] quantities){ }
    private Condition attribute(String word){return null;}
    private record Lex(String text,int start,int end) {}
    private static List<Lex> lex(String text){
        var out=new ArrayList<Lex>();var m=WORD.matcher(text.substring(1));
        while(m.find()){
            String w=m.group();int start=m.start()+1;
            if(w.startsWith("@")){out.add(new Lex("@",start,start+1));if(w.length()>1)out.add(new Lex(w.substring(1),start+1,start+w.length()));}
            else if(w.startsWith("模组：")||w.startsWith("模组:")){
                out.add(new Lex(w.substring(0,3),start,start+3));
                if(w.length()>3)out.add(new Lex(w.substring(3),start+3,start+w.length()));
            }else out.add(new Lex(w,start,start+w.length()));
        }return out;
    }
    private static String operator(String value){return switch(value.toUpperCase(Locale.ROOT)){case "AND","同时满足"->"AND";case "OR","任选其一"->"OR";case "NOT","排除"->"NOT";default->"";};}
    public record OperatorSpan(int start,int end,String operator){}
    public static List<OperatorSpan> operators(String text){
        if(!enhanced(text))return List.of();return lex(text).stream().filter(t->!operator(t.text).isEmpty()).map(t->new OperatorSpan(t.start,t.end,operator(t.text))).toList();
    }
    /** NOT > AND (including spaces) > OR. Parentheses explicitly group alternatives. */
    public Query parse(String text,int cursor,boolean completeLast,Map<String,String> bindings){
        if(!enhanced(text))return new Query(false,List.of(),null);
        return new Parser(text,Math.clamp(cursor,1,text.length()),completeLast,bindings).query();
    }
    private final class Parser {
        final String text;final int cursor;final boolean complete;final Map<String,String> bindings;final List<Lex> words;
        final List<Term> terms=new ArrayList<>();final Map<String,Integer> occurrences=new HashMap<>();int at;Token editing;String error="";
        Parser(String text,int cursor,boolean complete,Map<String,String> bindings){this.text=text;this.cursor=cursor;this.complete=complete;this.bindings=bindings;var tokens=lex(text);if(tokens.size()>256){words=List.of();error="查询最多 256 个词项";}else words=tokens;
            for(var token:words)if(!operator(token.text).isEmpty()&&cursor>=token.start&&cursor<=token.end)editing=new Token(token.start,token.end,token.text,"operator:"+token.start);}
        Query query(){Expression e=or();if(at<words.size())error="括号或连接词的位置不正确";
            if(editing==null){editing=new Token(cursor,cursor,"","");
                if(error.isEmpty()&&cursor==text.length()&&!words.isEmpty()&&Character.isWhitespace(text.charAt(text.length()-1))&&!containsEmpty(e))
                    e=join("AND",e,new Leaf(new Term(editing,null,false),false));}
            return new Query(true,List.copyOf(terms),editing,e,error);}
        boolean peek(String op){return at<words.size()&&operator(words.get(at).text).equals(op);}
        Expression or(){Expression e=and();while(peek("OR")){at++;e=join("OR",e,and());}return e;}
        Expression and(){Expression e=unary();while(at<words.size()&&!peek("OR")&&!words.get(at).text.equals(")")){
            if(peek("AND"))at++;e=join("AND",e,unary());}return e;}
        Expression unary(){
            if(at>=words.size()){if(complete&&!words.isEmpty())error="连接词后需要条件";return placeholder(false,-1);}
            Lex w=words.get(at);
            if(peek("NOT")){at++;return new Negation(unary());}
            if(w.text.equals("(")){at++;Expression e=or();if(at<words.size()&&words.get(at).text.equals(")"))at++;else error="缺少右括号 )";return e;}
            if(w.text.equals(")")||!operator(w.text).isEmpty()){at++;error="连接词缺少条件";return null;}
            at++;boolean mod=Set.of("@","模组","模组：","模组:").contains(w.text);int selector=w.start;
            if(mod){if(at>=words.size())return placeholder(true,selector);
                w=words.get(at);if(!operator(w.text).isEmpty()||w.text.equals("(")||w.text.equals(")")){error="模组后需要模组名";return null;}
                int endAt=at,best=-1;String phrase="",bestPhrase="";
                while(endAt<words.size()){
                    var part=words.get(endAt);if(!operator(part.text).isEmpty()||part.text.equals("(")||part.text.equals(")")||Set.of("@","模组","模组:","模组：").contains(part.text))break;
                    phrase+=(phrase.isEmpty()?"":" ")+part.text;String candidate=phrase;
                    if(exactConditions.getOrDefault(normalize(candidate),List.of()).stream().anyMatch(c->c.id.startsWith("mod:"))){best=endAt;bestPhrase=phrase;}endAt++;
                }
                if(best>=0){w=new Lex(bestPhrase,w.start,words.get(best).end);at=best+1;}
                else{w=new Lex(phrase,w.start,words.get(endAt-1).end);at=endAt;}}
            String key=w.text+"\u0000"+occurrences.merge(w.text,1,Integer::sum);Token token=new Token(w.start,w.end,w.text,key,mod,mod?selector:w.start);
            boolean atCursor=cursor>=token.start&&cursor<=token.end;if(atCursor)editing=token;
            boolean committed=(token.end<text.length()&&!atCursor)||complete||bindings.containsKey(key);
            String bound=bindings.get(key);boolean name=bound!=null&&bound.startsWith("name:"),fixed=bound!=null&&!name&&!bound.startsWith("pending:");
            var matches=new ArrayList<Condition>();var property=mod?null:attribute(w.text);if(property!=null)matches.add(property);
            if(!mod&&property==null&&ATTRIBUTE.matcher(w.text).matches())error="已移除库存和数值属性筛选";
            for(var c:exactConditions.getOrDefault(normalize(w.text),List.of()))if(!mod||c.id.startsWith("mod:"))matches.add(c);
            Condition chosen=bound==null?null:byCondition.get(bound);if(chosen==null&&!name&&!fixed&&matches.size()==1)chosen=matches.getFirst();
            boolean liveMod=mod&&!fixed&&!w.text.isEmpty()&&conditions.stream().anyMatch(c->c.id.startsWith("mod:")&&c.rank(token.text)>=0&&c.rank(token.text)<5);
            boolean ambiguous=chosen==null&&!name&&(fixed||!mod&&matches.size()>1||mod&&!liveMod);
            Term term=new Term(token,chosen,ambiguous);if(committed)terms.add(term);return new Leaf(term,committed);
        }
        Expression placeholder(boolean mod,int selector){
            Token token=new Token(cursor,cursor,"","",mod,selector<0?cursor:selector);editing=token;return new Leaf(new Term(token,null,false),false);
        }
    }
    private static Expression join(String op,Expression a,Expression b){return a==null?b:b==null?a:new Join(op,a,b);}
    private static boolean containsEmpty(Expression e){return e instanceof Leaf l&&l.term.token.text.isEmpty()||e instanceof Join j&&(containsEmpty(j.left)||containsEmpty(j.right))||e instanceof Negation n&&containsEmpty(n.child);}
    private static boolean containsToken(Expression e,Token token){
        if(e instanceof Leaf l)return l.term.token.start==token.start&&l.term.token.end==token.end;
        if(e instanceof Negation n)return containsToken(n.child,token);
        if(e instanceof Join j)return containsToken(j.left,token)||containsToken(j.right,token);return false;
    }
    private BitSet evaluate(Expression e,String skip,Token replacement,Condition candidate){
        return evaluate(e,skip,replacement,candidate,false);
    }
    private BitSet evaluate(Expression e,String skip,Token replacement,Condition candidate,boolean preview){
        if(e==null)return null;
        if(e instanceof Leaf l){var t=l.term;var token=t.token;
            if(skip!=null&&token.bindingKey.equals(skip))return null;
            if(replacement!=null&&token.start==replacement.start&&token.end==replacement.end)return mask(candidate);
            if(!l.committed){
                if(preview&&token.mod&&!token.text.isEmpty())return t.condition==null?modMask(token.text):mask(t.condition);
                return preview&&previewable(l)?nameMask(token.text):null;
            }
            if(t.ambiguous)return new BitSet();return t.condition==null?(token.mod?modMask(token.text):nameMask(token.text)):mask(t.condition);}
        if(e instanceof Negation n){BitSet b=evaluate(n.child,skip,replacement,candidate,preview);if(b!=null)b.flip(0,facts.size());return b;}
        Join j=(Join)e;BitSet a=evaluate(j.left,skip,replacement,candidate,preview),b=evaluate(j.right,skip,replacement,candidate,preview);
        if(a==null)return b;if(b==null)return a;if(j.operator.equals("OR"))a.or(b);else a.and(b);return a;
    }
    private BitSet mask(Condition c){return (BitSet)masks.getOrDefault(c.id,new BitSet()).clone();}
    public BitSet results(Query query,boolean excludeEditing){
        if(!query.error.isEmpty()||query.terms.stream().anyMatch(t->t.ambiguous&&(!excludeEditing||t.token.start!=query.editing.start)))return new BitSet();
        BitSet b=evaluate(query.expression,excludeEditing&&query.editing!=null?query.editing.bindingKey:null,null,null,!excludeEditing);return b==null?(BitSet)all.clone():b;
    }
    private BitSet nameMask(String word){return (BitSet)names.computeIfAbsent(normalize(word),q->{var b=new BitSet();boolean pinyin=roman(q);
        for(int i=0;i<facts.size();i++){var fact=facts.get(i);String name=fact.name;
            boolean matched;
            if(q.contains("*")){
                if(q.startsWith("#"))matched=fact.tags.stream().anyMatch(t->wildcard(t.substring(t.lastIndexOf('|')+1),q.substring(1)));
                else matched=wildcard(name,q)||wildcard(PinyinSearch.fullPinyin(name),q)||wildcard(fact.id,q)||wildcard(fact.id.substring(fact.id.indexOf(':')+1),q);
            }else matched=normalize(name).contains(q)||pinyin&&PinyinSearch.matches(name,"",q);
            if(matched)b.set(i);
        }return b;}).clone();}
    /** Literal glob matching. Only * is special; no regular expression is executed. */
    public static boolean wildcard(String text,String pattern){
        String value=normalize(text),glob=normalize(pattern);int i=0,j=0,star=-1,retry=0;
        while(i<value.length()){
            if(j<glob.length()&&glob.charAt(j)!='*'&&glob.charAt(j)==value.charAt(i)){i++;j++;}
            else if(j<glob.length()&&glob.charAt(j)=='*'){star=j++;retry=i;}
            else if(star>=0){j=star+1;i=++retry;}
            else return false;
        }
        while(j<glob.length()&&glob.charAt(j)=='*')j++;
        return j==glob.length();
    }
    private BitSet modMask(String word){return (BitSet)modNames.computeIfAbsent(normalize(word),q->{
        var b=new BitSet();if(q.isEmpty())return b;
        for(var c:conditions)if(c.id.startsWith("mod:")&&c.rank(q)>=0&&c.rank(q)<5)b.or(masks.get(c.id));
        return b;}).clone();}
    private static boolean previewable(Leaf leaf){var t=leaf.term;return !leaf.committed&&!t.ambiguous&&(t.token.mod&&!t.token.text.isEmpty()||t.condition==null&&(roman(t.token.text)||t.token.text.contains("*")));}
    private static Term preview(Expression e){
        if(e instanceof Leaf l)return previewable(l)?l.term:null;
        if(e instanceof Negation n)return preview(n.child);
        if(e instanceof Join j){var a=preview(j.left);return a==null?preview(j.right):a;}return null;
    }
    public List<Suggestion> suggest(Query query){
        countContext=query;countConstants.clear();
        if(!query.enhanced)return List.of();String word=query.editing.text;var result=new ArrayList<Suggestion>();
        if(!query.editing.mod&&(word.isEmpty()||"模组".contains(word)||word.equals("@")||normalize(word).equals("mz")))
            result.add(new Suggestion(new Condition("selector:mod","@","入口","后面输入模组名称或 ID；支持拼音联想",List.of(),Set.of(),Set.of(),false,"注册物品的命名空间"),-1,List.of()));
        if(query.error.isEmpty()&&query.previewLabel().isEmpty()&&results(query,false).isEmpty()&&!query.terms.isEmpty()&&query.terms.stream().noneMatch(Term::ambiguous))for(var t:query.terms){
            result.add(new Suggestion(new Condition("relax:"+t.token.bindingKey,"去掉"+t.token.text,"放宽建议","由你选择删除这个条件",List.of(),Set.of(),Set.of(),false,"不会自动忽略任何条件"),-1,List.of(),t,"",true));}
        if(!query.editing.mod&&(!query.terms.isEmpty()&&word.isEmpty()||!word.isEmpty()&&List.of("AND","OR","NOT").stream().anyMatch(op->op.startsWith(word.toUpperCase(Locale.ROOT)))))
            for(String op:List.of("AND","OR","NOT"))if(word.isEmpty()||op.startsWith(word.toUpperCase(Locale.ROOT)))result.add(new Suggestion(new Condition("operator:"+op,op,"连接词",switch(op){case "AND"->"同时满足两边条件";case "OR"->"任选其一；可用括号组成一组";default->"排除后面的条件或括号组";},List.of(),Set.of(),Set.of(),false,"优先级：NOT > AND > OR"),-1,List.of()));
        if(query.editing.bindingKey.startsWith("operator:"))return List.copyOf(result);
        if(!query.editing.mod&&word.isEmpty())for(String bracket:List.of("(",")"))
            result.add(new Suggestion(new Condition("operator:"+bracket,bracket,"分组",bracket.equals("(")?"开始逻辑条件组":"结束逻辑条件组",List.of(),Set.of(),Set.of(),false,"括号内条件先计算"),-1,List.of()));
        List<Candidate> candidates;
        if(word.isEmpty())candidates=query.editing.mod?emptyModCandidates:emptyCandidates;
        else {
        var selected=new ArrayList<Candidate>();var property=query.editing.mod?null:attribute(word);if(property!=null)selected.add(candidate(property,0,false,word));
        if(!query.editing.mod&&property==null)for(String template:ATTRIBUTE_EXAMPLES)if(template.startsWith(word))selected.add(candidate(attribute(template),1,false,word));
        BitSet members=word.isEmpty()||query.editing.mod?new BitSet():nameMask(word);
        String normalizedWord=normalize(word);boolean romanWord=roman(normalizedWord);String pinyinQuery=romanWord?PinyinSearch.prepareQuery(normalizedWord):"";
        for(var c:conditions){if(query.editing.mod&&!c.id.startsWith("mod:"))continue;
            int rank=c.rank(normalizedWord,romanWord,pinyinQuery);if(query.editing.mod&&rank>=5)continue;boolean member=(rank<0||rank>4)&&!c.tags.isEmpty()&&masks.get(c.id).intersects(members);
            if(member)rank=4;if(rank>=0)selected.add(candidate(c,rank,member,word));}
        selected.sort(CANDIDATE_ORDER);candidates=selected;
        }
        boolean countAvailable=query.error.isEmpty()&&query.terms.stream().noneMatch(t->t.ambiguous&&t.token.start!=query.editing.start);
        for(var candidate:candidates){var c=candidate.condition;
            String source=word.isEmpty()?"":candidate.member?"成员名称匹配 · 不代表标签正式含义":switch(candidate.rank){case 0->"名称 / 别名精确匹配";case 1->"名称 / 别名前缀或部分匹配";case 2->"拼音匹配";case 3->"标签路径 / 稳定 ID 匹配";default->"类别匹配";};
            result.add(new Suggestion(c,-1,List.of(),null,source,countAvailable));}return List.copyOf(result);
    }
    private static Candidate candidate(Condition c,int rank,boolean member,String word){return new Candidate(c,rank,member,c.suggestionPriority(),rank==2&&c.exactPinyin(word));}
    public Suggestion countSuggestion(Query query,Suggestion suggestion){
        if(!suggestion.pending)return suggestion;
        if(countContext!=query){countContext=query;countConstants.clear();}
        if(suggestion.removal!=null){
            BitSet value=evaluate(query.expression,suggestion.removal.token.bindingKey,null,null);if(value==null)value=(BitSet)all.clone();
            return new Suggestion(suggestion.condition,value.cardinality(),value.stream().limit(3).boxed().toList(),suggestion.removal,suggestion.matchSource,false);
        }
        BitSet result=evaluateCount(query.expression,query.editing,suggestion.condition);
        if(result==null)result=mask(suggestion.condition);
        else if(!containsToken(query.expression,query.editing))result.and(mask(suggestion.condition));
        BitSet examples=(BitSet)result.clone();
        if(suggestion.matchSource.startsWith("成员名称匹配"))examples.and(nameMask(query.editing.text));
        return new Suggestion(suggestion.condition,result.cardinality(),examples.stream().limit(3).boxed().toList(),suggestion.removal,suggestion.matchSource,false);
    }
    private BitSet evaluateCount(Expression expression,Token editing,Condition candidate){
        if(expression==null)return null;
        if(!containsToken(expression,editing)){
            if(!countConstants.containsKey(expression))countConstants.put(expression,evaluate(expression,null,null,null));
            BitSet value=countConstants.get(expression);return value==null?null:(BitSet)value.clone();
        }
        if(expression instanceof Leaf)return mask(candidate);
        if(expression instanceof Negation n){BitSet value=evaluateCount(n.child,editing,candidate);if(value!=null)value.flip(0,facts.size());return value;}
        Join joined=(Join)expression;BitSet left=evaluateCount(joined.left,editing,candidate),right=evaluateCount(joined.right,editing,candidate);
        if(left==null)return right;if(right==null)return left;if(joined.operator.equals("OR"))left.or(right);else left.and(right);return left;
    }
    private static String relationOf(Expression e,String key,boolean excluded,boolean alternative){
        if(e instanceof Leaf l)return l.term.token.bindingKey.equals(key)?excluded?"NOT · 排除 ":alternative?"OR · 任选其一 ":"AND · 同时满足 ":"";
        if(e instanceof Negation n)return relationOf(n.child,key,!excluded,alternative);
        if(e instanceof Join j){String a=relationOf(j.left,key,excluded,alternative||j.operator.equals("OR"));return a.isEmpty()?relationOf(j.right,key,excluded,alternative||j.operator.equals("OR")):a;}return "";
    }
    private static Expression prune(Expression e,String skip){
        if(e instanceof Leaf l)return l.term.token.bindingKey.equals(skip)?null:e;
        if(e instanceof Negation n){var c=prune(n.child,skip);return c==null?null:new Negation(c);}
        if(e instanceof Join j)return join(j.operator,prune(j.left,skip),prune(j.right,skip));return e;
    }
    private static void collect(Expression e,List<Term> values){
        if(e instanceof Leaf l&&!l.term.token.text.isEmpty())values.add(l.term);
        else if(e instanceof Negation n)collect(n.child,values);
        else if(e instanceof Join j){collect(j.left,values);collect(j.right,values);}
    }
    private static String render(Expression e,String skip,boolean labels){
        if(skip!=null)e=prune(e,skip);
        if(e instanceof Leaf l){if(labels&&!l.committed)return "";return labels?l.term.label():(l.term.token.mod?"@":"")+l.term.token.text;}
        if(e instanceof Negation n){String child=render(n.child,null,labels);return child.isEmpty()?"":"NOT ("+child+")";}
        if(e instanceof Join j){String a=render(j.left,null,labels),b=render(j.right,null,labels);if(a.isEmpty())return b;if(b.isEmpty())return a;
            if(j.left instanceof Join left&&!left.operator.equals(j.operator))a="("+a+")";
            if(j.right instanceof Join right&&!right.operator.equals(j.operator))b="("+b+")";return a+" "+j.operator+" "+b;}return "";
    }
    public static String removeExpression(String text,Query query,Term term){
        String body=render(query.expression,term.token.bindingKey,false);
        String prefix=text.startsWith("@")?(body.startsWith("@")?"":"！"):text.substring(0,1);
        return prefix+body+" ";
    }
    public static String replace(String text,Token token,String replacement){String suffix=text.substring(token.end);return text.substring(0,token.start)+replacement+(suffix.startsWith(" ")?suffix:" "+suffix);}
    public static String remove(String text,Token token){int end=token.end;while(end<text.length()&&Character.isWhitespace(text.charAt(end)))end++;return text.substring(0,token.start)+text.substring(end);}
}
