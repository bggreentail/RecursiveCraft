package dev.recursivecraft.client;

import appeng.api.config.ViewItems;
import appeng.api.stacks.AEKey;
import appeng.client.gui.me.common.Repo;
import appeng.client.gui.widgets.ISortSource;
import appeng.util.prioritylist.IPartitionList;
import dev.recursivecraft.search.EnhancedSearchIndex;
import java.util.*;

/** Host scope preserves view cells, key types and stored/craftable view mode. Counts are kinds. */
public final class EnhancedAeSearch {
    private static final Map<Repo,EnhancedAeSearch> hosts=new WeakHashMap<>();
    public final EnhancedSearchSession session=new EnhancedSearchSession();
    private List<AEKey> keys=List.of();
    private Map<AEKey,Integer> positions=Map.of();
    private Object partition;
    private ViewItems mode;
    private Set<?> types=Set.of();
    private boolean inventoryDirty=true;
    public void inventoryChanged(){inventoryDirty=true;session.dirty();}
    private EnhancedAeSearch(Repo repo){var reference=new java.lang.ref.WeakReference<>(repo);session.refreshWith(()->{var r=reference.get();if(r!=null)r.updateView();});}
    public static EnhancedAeSearch of(Repo repo){return hosts.computeIfAbsent(repo,EnhancedAeSearch::new);}
    public static void reset(){hosts.values().forEach(host->host.session.reset());hosts.clear();SearchInventory.reset();}
    public void prepare(Repo repo,IPartitionList partition,ISortSource source){
        session.pollSnapshot();
        var mode=source.getSortDisplay();var types=source.getSortKeyTypes();
        if(this.partition!=partition||this.mode!=mode||!this.types.equals(types)){session.dirty();this.partition=partition;this.mode=mode;this.types=Set.copyOf(types);}
        String text=repo.getSearchString();
        if(inventoryDirty||!SearchInventory.isSource(repo))inventoryDirty=!SearchInventory.refresh(repo);
        if(!EnhancedSearchIndex.enhanced(text))return;
        if(session.needsSnapshot()&&!session.snapshotPending()){
            var nextKeys=repo.getAllEntries().stream()
                .filter(e->partition==null||partition.isListed(e.getWhat()))
                .filter(e->mode!=ViewItems.CRAFTABLE||e.isCraftable()).filter(e->mode!=ViewItems.STORED||e.getStoredAmount()>0)
                .filter(e->types.contains(e.getWhat().getType())).map(e->e.getWhat()).distinct().toList();
            if(session.currentGeneration()&&positions.keySet().equals(new HashSet<>(nextKeys)))session.reuseSnapshot();
            else {keys=nextKeys;var map=new HashMap<AEKey,Integer>();for(int i=0;i<keys.size();i++)map.put(keys.get(i),i);positions=Map.copyOf(map);
                session.resourceSnapshot(keys.stream().map(EnhancedSearchResource::ae).toList());}
        }
        // Cursor-aware state from the EditBox wins; restored/programmatic searches still work before first draw.
        if(!text.equals(session.text()))session.observe(text,EnhancedSearchOverlay.cursorFor(session,text));
    }
    public boolean matches(AEKey key){Integer i=positions.get(key);return i!=null&&session.matches(i);}
}
