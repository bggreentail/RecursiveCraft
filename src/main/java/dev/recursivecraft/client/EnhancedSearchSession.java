package dev.recursivecraft.client;

import dev.recursivecraft.search.EnhancedSearchIndex;
import dev.recursivecraft.search.EnhancedSearchIndex.*;
import java.util.*;
import net.minecraft.world.item.ItemStack;

/** One host's immutable candidate snapshot and editing state. All access is on the client thread. */
public final class EnhancedSearchSession {
    private final java.util.function.LongSupplier clock;
    public EnhancedSearchSession(){this(System::currentTimeMillis);}
    EnhancedSearchSession(java.util.function.LongSupplier clock){this.clock=clock;}
    private EnhancedSearchIndex index;
    private java.util.concurrent.CompletableFuture<EnhancedSearchIndex> pendingSnapshot;
    private List<EnhancedSearchResource> pendingResources=List.of();
    private long pendingGeneration=-1;
    private boolean snapshotRefresh;
    private String snapshotError="";
    private List<ItemStack> stacks=List.of();
    private List<EnhancedSearchResource> resources=List.of();
    private final Map<String,String> bindings=new HashMap<>();
    private record Bound(int start,int end,String id){}
    private List<Bound> boundSpans=new ArrayList<>();
    private Bound pendingBinding;
    private List<Bound> pendingSpans;
    private record DeferredBookmark(String text,Map<String,String> bindings){}
    private DeferredBookmark deferredBookmark;
    private String text="";
    private int cursor;
    private long changedAt,revision,generation=-1;
    private boolean complete,completionChecked,dirty=true,waiting=true;
    private Query query=new Query(false,List.of(),null);
    private List<Suggestion> suggestions=List.of();
    private BitSet result=new BitSet();
    public boolean open=true;
    public int selected=-1,scroll,chipScroll;
    private Runnable refresh=()->{};
    public void refreshWith(Runnable value){refresh=value;}
    /** Kept for older callers. Stock is displayed by the bookmark layer, not a search predicate. */
    public void inventoryRefresh(){}
    public void dirty(){dirty=true;pendingSnapshot=null;pendingResources=List.of();snapshotError="";snapshotRefresh=false;revision++;}
    public boolean needsSnapshot(){return dirty||generation!=EnhancedSearchCatalog.generation;}
    public boolean currentGeneration(){return index!=null&&generation==EnhancedSearchCatalog.generation;}
    public void reuseSnapshot(){dirty=false;}
    public void snapshot(List<ItemStack> values){
        resources=List.of();
        stacks=values.stream().map(ItemStack::copy).toList();
        install(new EnhancedSearchIndex(stacks.stream().map(EnhancedSearchCatalog::fact).toList(),EnhancedSearchCatalog.definitions()));
    }
    public void resourceSnapshot(List<EnhancedSearchResource> values){
        var captured=List.copyOf(values);var definitions=EnhancedSearchCatalog.definitions();
        requestSnapshot(captured,EnhancedSearchSnapshots.CACHE.request(EnhancedSearchCatalog.generation,
                captured.stream().map(EnhancedSearchResource::fact).toList(),definitions));
    }
    void requestSnapshot(List<EnhancedSearchResource> values,java.util.concurrent.CompletableFuture<EnhancedSearchIndex> future){
        index=null;
        pendingResources=values;pendingGeneration=EnhancedSearchCatalog.generation;pendingSnapshot=future;
        snapshotError="";snapshotRefresh=false;dirty=true;waiting=true;pollSnapshot();
    }
    public boolean snapshotPending(){return pendingSnapshot!=null&&pendingGeneration==EnhancedSearchCatalog.generation;}
    public String snapshotError(){return snapshotError;}
    public void pollSnapshot(){
        if(!snapshotPending()||!pendingSnapshot.isDone())return;
        if(pendingSnapshot.isCancelled()){pendingSnapshot=null;pendingResources=List.of();return;}
        if(pendingSnapshot.isCompletedExceptionally()){
            if(snapshotError.isEmpty()){
                snapshotError="索引构建失败";
                try{pendingSnapshot.join();}catch(java.util.concurrent.CompletionException error){
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Enhanced search index failed",error.getCause());}
            }
            return;
        }
        var prepared=pendingSnapshot.getNow(null);if(prepared==null)return;
        resources=pendingResources;stacks=List.of();pendingSnapshot=null;pendingResources=List.of();
        install(prepared.fork());snapshotRefresh=true;
    }
    public boolean takeSnapshotRefresh(){boolean value=snapshotRefresh;snapshotRefresh=false;return value;}
    void sharedResourceSnapshot(EnhancedSearchIndex snapshot,List<EnhancedSearchResource> values){
        resources=values;stacks=List.of();install(snapshot);
    }
    public boolean snapshotReady(){return index!=null&&!needsSnapshot();}
    public void stockQuantities(long[] values){}
    void install(EnhancedSearchIndex snapshot){
        pendingSnapshot=null;pendingResources=List.of();snapshotError="";
        index=snapshot;
        generation=EnhancedSearchCatalog.generation;dirty=false;waiting=true;revision++;
        if(deferredBookmark!=null){var saved=deferredBookmark;deferredBookmark=null;restoreBookmark(saved.text,saved.bindings);}
        else {rebuildBindings();parse();}
    }
    public boolean observe(String value,int position){
        if(value.equals(text)&&position==cursor)return false;
        boolean entering=!EnhancedSearchIndex.enhanced(text)&&EnhancedSearchIndex.enhanced(value);
        if(pendingSpans!=null){boundSpans=pendingSpans;pendingSpans=null;}
        else if(!value.equals(text)){
            int prefix=0;while(prefix<text.length()&&prefix<value.length()&&text.charAt(prefix)==value.charAt(prefix))prefix++;
            int oldEnd=text.length(),newEnd=value.length();while(oldEnd>prefix&&newEnd>prefix&&text.charAt(oldEnd-1)==value.charAt(newEnd-1)){oldEnd--;newEnd--;}
            int delta=newEnd-oldEnd;var kept=new ArrayList<Bound>();
            for(var b:boundSpans){if(b.end<=prefix)kept.add(b);else if(b.start>=oldEnd)kept.add(new Bound(b.start+delta,b.end+delta,b.id));}
            boundSpans=kept;
        }
        text=value;cursor=Math.clamp(position,0,text.length());complete=false;changedAt=clock.getAsLong();
        if(pendingBinding!=null){boundSpans.removeIf(b->b.start==pendingBinding.start);boundSpans.add(pendingBinding);pendingBinding=null;}
        rebuildBindings();
        waiting=true;selected=-1;scroll=0;chipScroll=0;revision++;
        if(entering||EnhancedSearchIndex.enhanced(value))open=true;
        if(!EnhancedSearchIndex.enhanced(value)){open=false;bindings.clear();boundSpans.clear();}
        parse();
        // Drop bindings for edited/removed occurrences, preventing an alias from inheriting an old meaning.
        if(index!=null){var live=new HashSet<String>();for(var t:query.terms())live.add(t.token().bindingKey());
            if(query.editing()!=null)live.add(query.editing().bindingKey());bindings.keySet().retainAll(live);}
        return true;
    }
    private void rebuildBindings(){
        if(index==null)return;bindings.clear();
        var q=index.parse(text,cursor,true,Map.of());
        boundSpans.removeIf(b->q.terms().stream().noneMatch(t->b.start==t.token().start()&&b.end==t.token().end()));
        for(var term:q.terms())for(var b:boundSpans)if(b.start==term.token().start()&&b.end==term.token().end())bindings.put(term.token().bindingKey(),b.id);
    }
    private void parse(){completionChecked=false;if(index!=null){query=index.parse(text,cursor,complete,bindings);result=index.results(query,false);
        for(var t:query.terms())if(!(t.token().mod()&&t.condition()==null)&&boundSpans.stream().noneMatch(b->b.start==t.token().start()&&b.end==t.token().end())){
            String id=t.condition()!=null?t.condition().id():t.ambiguous()?"pending:"+t.token().text():"name:"+t.token().text();
            boundSpans.add(new Bound(t.token().start(),t.token().end(),id));bindings.put(t.token().bindingKey(),id);}
    }}
    public void update(){
        if(!snapshotReady()||!EnhancedSearchIndex.enhanced(text))return;
        long elapsed=clock.getAsLong()-changedAt;
        // An exact final term settles after a pause. Partial text stays a completion until explicitly committed.
        // A partial term can remain open indefinitely. Check its settling policy once per
        // parsed query, not once per render; parsing a new snapshot also clears this flag.
        if(!complete&&!completionChecked&&elapsed>=500&&!text.endsWith(" ")&&query.editing()!=null){
            completionChecked=true;
            if(index.hasExact(query.editing().text())||!index.hasCompletion(query.editing().text())){
                complete=true;revision++;waiting=true;parse();refresh.run();
            }
        }
        if(waiting&&elapsed>=EnhancedSearchCatalog.delay){long version=revision;var next=index.suggest(query);
            if(version==revision){suggestions=next;waiting=false;selected=next.isEmpty()?-1:0;}}
    }
    public void finish(){if(complete)return;complete=true;revision++;waiting=true;parse();refresh.run();}
    public Query query(){return query;}
    public String text(){return text;}
    public Map<String,String> bookmarkBindings(){return Map.copyOf(bindings);}
    /** Restore accepted meanings before JEI evaluates the bookmarked text. */
    public void restoreBookmark(String value,Map<String,String> saved){
        if(index==null){deferredBookmark=new DeferredBookmark(value,Map.copyOf(saved));text=value;cursor=value.length();complete=true;
            bindings.clear();bindings.putAll(saved);waiting=true;revision++;return;}
        pendingSpans=new ArrayList<>();
        if(index!=null)for(var term:index.parse(value,value.length(),true,Map.of()).terms()){
            String id=saved.get(term.token().bindingKey());
            if(id!=null)pendingSpans.add(new Bound(term.token().start(),term.token().end(),id));
        }
        if(!observe(value,value.length())){boundSpans=pendingSpans;pendingSpans=null;rebuildBindings();}
        complete=true;parse();refresh.run();
    }
    public boolean waiting(){return waiting||index==null||needsSnapshot();}
    public List<Suggestion> suggestions(){return waiting()?List.of():suggestions;}
    /** Visible rows plus two rows ahead; results remain cached until this query changes. */
    public void countWindow(int visibleRows){
        if(waiting()||visibleRows<=0)return;
        int first=Math.max(0,scroll-1),last=Math.min(suggestions.size(),scroll+visibleRows+2);
        boolean pending=false;for(int i=first;i<last;i++)if(suggestions.get(i).pending()){pending=true;break;}
        if(!pending)return;
        long version=revision;var next=new ArrayList<>(suggestions);boolean changed=false;
        for(int i=first;i<last;i++)if(next.get(i).pending()){
            next.set(i,index.countSuggestion(query,next.get(i)));changed=true;
        }
        if(changed&&version==revision){
            String selectedId=selected>=0&&selected<suggestions.size()?suggestions.get(selected).condition().id():null;
            int removedBefore=0;for(int i=0;i<Math.min(scroll,next.size());i++)if(next.get(i).removal()!=null&&!next.get(i).pending()&&next.get(i).count()==0)removedBefore++;
            next.removeIf(suggestion->suggestion.removal()!=null&&!suggestion.pending()&&suggestion.count()==0);
            suggestions=List.copyOf(next);scroll=Math.clamp(scroll-removedBefore,0,Math.max(0,next.size()-visibleRows));
            selected=-1;if(selectedId!=null)for(int i=0;i<next.size();i++)if(next.get(i).condition().id().equals(selectedId)){selected=i;break;}
            if(selected<0&&!next.isEmpty())selected=Math.min(scroll,next.size()-1);
        }
    }
    public record ColorSpan(int start,int end,String category){}
    public List<ColorSpan> conditionColors(String value){
        if(!text.equals(value)||index==null)return List.of();
        var spans=new ArrayList<ColorSpan>();
        for(var bound:boundSpans){var condition=index.condition(bound.id);if(condition!=null)spans.add(new ColorSpan(bound.start,bound.end,condition.category()));}
        return List.copyOf(spans);
    }
    public ItemStack example(int i){return stacks.get(i);}
    public void renderExample(net.minecraft.client.gui.GuiGraphics graphics,int i,int x,int y){
        if(resources.isEmpty())graphics.renderItem(stacks.get(i),x,y);else resources.get(i).render(graphics,x,y);
    }
    public BitSet results(){return snapshotReady()?(BitSet)result.clone():new BitSet();}
    public int resultCount(){return result.cardinality();}
    public boolean matches(int position){return snapshotReady()&&result.get(position);}
    private boolean needsModSpace(Token token){
        if(!token.mod()||token.start()==0)return false;
        char previous=text.charAt(token.start()-1);
        return !Character.isWhitespace(previous)&&previous!='：'&&previous!=':'&&previous!='@';
    }
    public String accept(Suggestion suggestion){
        if(suggestion.removal()!=null)return remove(suggestion.removal());
        Token token=query.editing();String replacement=suggestion.condition().insertion();
        if(needsModSpace(token))replacement=" "+replacement;
        String next=EnhancedSearchIndex.replace(text,token,replacement);
        // Bind the occurrence in the replacement query, including collisions between translated names.
        if(!suggestion.condition().id().startsWith("operator:")&&!suggestion.condition().id().startsWith("selector:")){
            int start=token.start()+(replacement.startsWith(" ")?1:0);
            pendingBinding=new Bound(start,start+suggestion.condition().insertion().length(),suggestion.condition().id());}
        return next;
    }
    public int acceptCursor(Suggestion suggestion){
        if(suggestion.removal()!=null)return 1;
        Token t=query.editing();return t.start()+suggestion.condition().insertion().length()+1+(needsModSpace(t)?1:0);
    }
    public String remove(Term term){
        String next=EnhancedSearchIndex.removeExpression(text,query,term);
        var remaining=query.allTerms().stream().filter(t->!t.token().bindingKey().equals(term.token().bindingKey())).toList();
        var parsed=index.parse(next,next.length(),true,Map.of());var kept=new ArrayList<Bound>();
        for(int i=0;i<Math.min(parsed.terms().size(),remaining.size());i++){
            var before=remaining.get(i);var after=parsed.terms().get(i);
            String id=bindings.get(before.token().bindingKey());if(id!=null)kept.add(new Bound(after.token().start(),after.token().end(),id));}
        pendingSpans=kept;bindings.remove(term.token().bindingKey());return next;
    }
    public void refresh(){refresh.run();}
    public void reset(){index=null;pendingSnapshot=null;pendingResources=List.of();pendingGeneration=-1;snapshotRefresh=false;snapshotError="";stacks=List.of();resources=List.of();bindings.clear();boundSpans.clear();pendingBinding=null;pendingSpans=null;deferredBookmark=null;text="";cursor=0;generation=-1;dirty=true;waiting=true;complete=false;open=false;selected=-1;suggestions=List.of();result.clear();query=new Query(false,List.of(),null);revision++;}
}
