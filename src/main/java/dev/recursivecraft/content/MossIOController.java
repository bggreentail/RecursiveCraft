package dev.recursivecraft.content;

import appeng.api.behaviors.*;
import appeng.api.config.*;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.parts.*;
import appeng.api.stacks.*;
import appeng.core.definitions.AEItems;
import appeng.items.parts.PartModels;
import appeng.parts.PartModel;
import appeng.parts.automation.ExportBusPart;
import appeng.parts.automation.StackWorldBehaviors;
import appeng.util.ConfigInventory;
import appeng.util.prioritylist.IPartitionList;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.entity.player.Player;
import appeng.util.SettingsFrom;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.MenuType;

/** Shared rules, transfer budgets and sided targets for interfaces and legacy bus parts. */
public final class MossIOController {
    private final ConfigInventory input = ConfigInventory.configTypes(63).supportedTypes(StackWorldBehaviors.withImportStrategy()).changeListener(this::changed).build();
    private boolean inputEnabled = false, outputEnabled = false;
    private String inputQuery = "", outputQuery = "";
    private Map<String,String> inputBindings = Map.of(), outputBindings = Map.of();
    private List<dev.recursivecraft.search.MossBusRuleMerge.Rule> inputBooks=List.of(),outputBooks=List.of();
    private int priority;
    private boolean lastScheduledWork;
    private MossBusFilterCatalog.Catalog catalog;
    private MossBusFilterCatalog.Compiled inputRule, outputRule;
    private String inputError = "", outputError = "";
    private final MossIOHost host;
    private final appeng.api.networking.security.IActionSource source;
    private UUID linkId=UUID.randomUUID();
    private final List<MossBusEndpoint> remote=new ArrayList<>();
    private final Map<MossBusEndpoint,Target> facades=new HashMap<>();
    private int nextTarget;
    record Target(StackImportStrategy input,StackExportStrategy output){}
    private int nextCandidate;
    private MossTransferSettings.Order bookmarkOrder,containerOrder=MossTransferSettings.Order.ROUND_ROBIN;
    private final Map<Integer,Integer> memberCursors=new HashMap<>();
    private Map<String,Integer> bookGroups;
    private final MossTransferSettings.Quota quota=new MossTransferSettings.Quota();
    private boolean customRate;
    private int inputRate=MossTransferSettings.DEFAULT_RATE,outputRate=MossTransferSettings.DEFAULT_RATE;
    private final java.util.function.LongSupplier clock;
    private final Random orderingRandom=new Random();
    public MossIOController(MossIOHost host){this(host,()->host.getBlockEntity().getLevel().getGameTime());}
    MossIOController(MossIOHost host,java.util.function.LongSupplier clock){this.host=host;this.clock=clock;source=new appeng.me.helpers.MachineSource(host);}
    public boolean rateUnlocked(){return TieredUpgradeCards.installedLevel(getUpgrades().toContainer(),TieredUpgradePolicy.Kind.SPEED)>=4;}
    public boolean customRate(){return customRate;}
    private boolean limited(){return customRate&&rateUnlocked();}
    public int rate(boolean input){return input?inputRate:outputRate;}
    public void setRate(boolean input,long value){if(!rateUnlocked())throw new IllegalArgumentException("需要四级加速卡");if(input)inputRate=MossTransferSettings.clamp(value);else outputRate=MossTransferSettings.clamp(value);customRate=true;host.saveIo();getMainNode().ifPresent((g,n)->g.getTickManager().alertDevice(n));}
    public void resetRate(){if(!rateUnlocked())throw new IllegalArgumentException("需要四级加速卡");customRate=false;host.saveIo();}
    private int budget(boolean input){return limited()?quota.remaining(clock.getAsLong(),input,rate(input)):getOperationsPerTick();}
    private void account(boolean input,int before,int after){if(limited())quota.consume(clock.getAsLong(),input,(long)before-after);}
    public MossTransferSettings.Order bookmarkOrder(){if(bookmarkOrder!=null)return bookmarkOrder;return switch(getConfigManager().getSetting(Settings.SCHEDULING_MODE)){case ROUNDROBIN->MossTransferSettings.Order.ROUND_ROBIN;case RANDOM->MossTransferSettings.Order.RANDOM;default->MossTransferSettings.Order.SEQUENTIAL;};}
    public MossTransferSettings.Order containerOrder(){return containerOrder;}
    public void setOrder(boolean books,MossTransferSettings.Order order){if(books&&!order.forBooks())throw new IllegalArgumentException("无效书签顺序");if(books){bookmarkOrder=order;nextCandidate=0;memberCursors.clear();}else{containerOrder=order;nextTarget=0;}host.saveIo();}
    private void saveTransferSettings(CompoundTag tag){tag.putString("mossBookmarkOrder",bookmarkOrder().name());tag.putString("mossContainerOrder",containerOrder.name());tag.putBoolean("mossCustomRate",customRate);tag.putInt("mossInputRate",inputRate);tag.putInt("mossOutputRate",outputRate);}
    private void loadTransferSettings(CompoundTag tag){bookmarkOrder=tag.contains("mossBookmarkOrder")?MossTransferSettings.readOrder(tag.getString("mossBookmarkOrder"),MossTransferSettings.Order.SEQUENTIAL):null;if(bookmarkOrder!=null&&!bookmarkOrder.forBooks())bookmarkOrder=MossTransferSettings.Order.SEQUENTIAL;containerOrder=MossTransferSettings.readOrder(tag.getString("mossContainerOrder"),MossTransferSettings.Order.ROUND_ROBIN);customRate=tag.getBoolean("mossCustomRate");inputRate=tag.contains("mossInputRate")?MossTransferSettings.clamp(tag.getLong("mossInputRate")):MossTransferSettings.DEFAULT_RATE;outputRate=tag.contains("mossOutputRate")?MossTransferSettings.clamp(tag.getLong("mossOutputRate")):MossTransferSettings.DEFAULT_RATE;bookGroups=null;memberCursors.clear();}

    public MossIOHost host(){return host;}
    public UUID linkId(){return linkId;}
    public List<MossBusEndpoint> remote(){return List.copyOf(remote);}
    public boolean link(MossBusEndpoint target,boolean remove){
        if(remove){boolean changed=remote.removeIf(e->e.socket().equals(target.socket()));if(changed){facades.clear();changed();}return changed;}
        if(remote.stream().anyMatch(e->e.socket().equals(target.socket()))||remote.size()>=MossBusEndpoint.LIMIT)return false;
        remote.add(target);changed();return true;
    }
    public void unload(){facades.clear();lastScheduledWork=false;}
    public appeng.api.networking.IManagedGridNode getMainNode(){return host.getMainNode();}
    public net.minecraft.world.level.Level getLevel(){return host.getBlockEntity().getLevel();}
    public appeng.api.upgrades.IUpgradeInventory getUpgrades(){return host.getUpgrades();}
    public appeng.api.util.IConfigManager getConfigManager(){return host.getConfigManager();}
    public ConfigInventory getConfig(){return host.getConfig();}
    public RedstoneMode getRSMode(){return getConfigManager().getSetting(Settings.REDSTONE_CONTROLLED);}
    private boolean isUpgradedWith(net.minecraft.world.level.ItemLike item){return getUpgrades().isInstalled(item);}
    public int getOperationsPerTick(){return MossBusPolicy.operations(getUpgrades().getInstalledUpgrades(AEItems.SPEED_CARD),TieredUpgradeCards.installedLevel(getUpgrades().toContainer(),TieredUpgradePolicy.Kind.SPEED));}
    public ConfigInventory samples(boolean importing) { return importing ? input : getConfig(); }
    public String query(boolean importing) { return importing ? inputQuery : outputQuery; }
    public Map<String,String> bindings(boolean importing) { return importing ? inputBindings : outputBindings; }
    public List<dev.recursivecraft.search.MossBusRuleMerge.Rule> rules(boolean importing){return importing?inputBooks:outputBooks;}
    public int getPriority(){return priority;}
    public void setPriority(int value){priority=value;changed();}
    public String error(boolean importing) { return importing ? inputError : outputError; }
    public boolean enabled(boolean importing) { return importing ? inputEnabled : outputEnabled; }
    public int capacity() { return MossBusPolicy.capacity(getUpgrades().getInstalledUpgrades(AEItems.CAPACITY_CARD)); }
    public void setEnabled(boolean importing, boolean value) {
        if (importing) inputEnabled = value; else outputEnabled = value;
        changed();
    }
    public void setQuery(boolean importing, String text, Map<String,String> bindings) {
        if (text == null || text.length() > 2048 || bindings == null || bindings.size() > 63) return;
        setRules(importing,text.isBlank()?List.of():List.of(new dev.recursivecraft.search.MossBusRuleMerge.Rule(text,bindings)));
    }
    public void setRules(boolean importing,List<dev.recursivecraft.search.MossBusRuleMerge.Rule> values){
        var books=List.copyOf(values);var combined=MossBusRules.combined(books);
        if(importing){inputBooks=books;inputQuery=combined.text();inputBindings=combined.bindings();}
        else{outputBooks=books;outputQuery=combined.text();outputBindings=combined.bindings();}
        changed();
    }
    public void changed() {
        inputRule = outputRule = null;bookGroups=null;
        host.saveIo(); getMainNode().ifPresent((grid,node) -> grid.getTickManager().alertDevice(node));
    }
    public void compile() {
        var next = inputQuery.isBlank()&&outputQuery.isBlank()?null:MossBusFilterCatalog.get(((ServerLevel)getLevel()).getServer());
        compile(next);
    }
    void compile(MossBusFilterCatalog.Catalog next){
        if (next != catalog) { catalog = next; inputRule = outputRule = null;bookGroups=null; }
        if (inputRule == null) inputRule = inputQuery.isBlank()?MossBusFilterCatalog.EMPTY:next.compile(inputQuery, inputBindings, capacity() - samples(true).keySet().size());
        if (outputRule == null) outputRule = outputQuery.isBlank()?MossBusFilterCatalog.EMPTY:next.compile(outputQuery, outputBindings, capacity() - samples(false).keySet().size());
        if(bookGroups==null){var groups=new HashMap<String,Integer>();for(int i=0;i<outputBooks.size();i++){var book=outputBooks.get(i);var compiled=next.compile(book.text(),book.bindings(),capacity());for(var id:compiled.items())groups.putIfAbsent(id,i);}bookGroups=Map.copyOf(groups);}
        inputError = inputRule.error(); outputError = outputRule.error();
        if (input.keySet().size() > capacity()) inputError = "过滤条件超过容量";
        if (getConfig().keySet().size() > capacity()) outputError = "过滤条件超过容量";
    }
    private boolean empty(boolean importing) { return query(importing).isBlank() && samples(importing).keySet().isEmpty(); }
    private boolean rawMatch(boolean importing, AEKey key) {
        var rule = importing ? inputRule : outputRule;
        if (key instanceof AEItemKey && rule.items().contains(key.getId().toString())) return true;
        boolean fuzzy = isUpgradedWith(AEItems.FUZZY_CARD);
        FuzzyMode mode = getConfigManager().getSetting(Settings.FUZZY_MODE);
        for (AEKey sample : samples(importing).keySet()) if (sample.equals(key) || fuzzy && sample.fuzzyEquals(key, mode)) return true;
        return false;
    }
    private boolean acceptsOutput(AEKey key) { return MossBusPolicy.output(outputEnabled, outputError.isEmpty(), empty(false), rawMatch(false, key)); }
    private boolean acceptsInput(AEKey key) {
        return MossBusPolicy.input(inputEnabled, inputError.isEmpty(), empty(true), rawMatch(true,key),
                isUpgradedWith(AEItems.INVERTER_CARD), outputEnabled, acceptsOutput(key));
    }
    public boolean lastWork(){return lastScheduledWork;}
    public void performScheduledWork(IGrid grid){
        lastScheduledWork=false;
        if(!host.readyIo()||getMainNode().getGrid()!=grid||!inputEnabled&&!outputEnabled)return;
        lastScheduledWork=transfer(grid);
    }
    private List<Target> targets(){
        var endpoints=MossTransferSettings.containers(MossBusEndpoint.distinct(host.adjacent(),remote,0),host.getBlockEntity().getBlockPos(),containerOrder,nextTarget,orderingRandom);
        var result=new ArrayList<Target>();var keep=new HashSet<MossBusEndpoint>();
        for(var endpoint:endpoints){
            if(endpoint.pos().equals(host.getBlockEntity().getBlockPos())||!endpoint.available(getLevel())
                    ||!appeng.util.Platform.areBlockEntitiesTicking(getLevel(),endpoint.pos()))continue;
            keep.add(endpoint);result.add(facades.computeIfAbsent(endpoint,e->new Target(
                StackWorldBehaviors.createImportFacade((ServerLevel)getLevel(),e.pos(),e.face(),type->true),
                StackWorldBehaviors.createExportFacade((ServerLevel)getLevel(),e.pos(),e.face()))));
        }
        facades.keySet().retainAll(keep);return result;
    }
    private boolean transfer(IGrid grid){
        var targets=targets();if(containerOrder==MossTransferSettings.Order.ROUND_ROBIN)nextTarget++;return transfer(grid,targets);
    }
    boolean transfer(IGrid grid,List<Target> targets){
        compile();return transferCompiled(grid,targets);
    }
    boolean transferCompiled(IGrid grid,List<Target> targets){
        boolean worked=false;
        if(outputEnabled&&outputError.isEmpty()&&!empty(false))worked=export(grid,targets);
        if(inputEnabled&&inputError.isEmpty()){
            var filter=new IPartitionList(){
                public boolean isListed(AEKey key){return acceptsInput(key);}
                public boolean isEmpty(){return false;}
                public Iterable<AEKey> getItems(){return input.keySet();}
            };
            var context=new Context(grid,budget(true),filter);
            for(var target:targets){if(!context.hasOperationsLeft())break;target.input().transfer(context);}
            account(true,context.initial,context.remaining);worked|=context.hasDoneWork();
        }return worked;
    }
    private boolean export(IGrid grid,List<Target> targets) {
        int allowance=budget(false);if(allowance<=0)return false;
        var cached=grid.getStorageService().getCachedInventory();
        boolean fuzzy=isUpgradedWith(AEItems.FUZZY_CARD);
        boolean craftOnly=isUpgradedWith(AEItems.CRAFTING_CARD)&&getConfigManager().getSetting(Settings.CRAFT_ONLY)==YesNo.YES;
        var groups=new ArrayList<List<AEKey>>();for(int i=0;i<outputBooks.size()+capacity();i++)groups.add(new ArrayList<>());
        var seen=new HashSet<AEKey>();
        if(!craftOnly)for(var entry:cached){var key=entry.getKey();Integer group=key instanceof AEItemKey?bookGroups.get(key.getId().toString()):null;if(group!=null&&seen.add(key))groups.get(group).add(key);}
        for(int slot=0;slot<capacity();slot++){var sample=getConfig().getKey(slot);if(sample==null)continue;var group=groups.get(outputBooks.size()+slot);
            if(!craftOnly&&fuzzy)for(var entry:cached.findFuzzy(sample,getConfigManager().getSetting(Settings.FUZZY_MODE)))if(seen.add(entry.getKey()))group.add(entry.getKey());
            if(seen.add(sample))group.add(sample);
        }
        record Candidate(AEKey key,int group,int member){}
        var indices=new ArrayList<Integer>();for(int i=0;i<groups.size();i++)indices.add(i);
        var keys=new ArrayList<Candidate>();var order=bookmarkOrder();
        for(int groupIndex:MossTransferSettings.order(indices,order,nextCandidate,orderingRandom)){
            var members=groups.get(groupIndex);members.sort(Comparator.comparing((AEKey k)->k.getId().toString()).thenComparingInt(Object::hashCode));
            var memberIndices=new ArrayList<Integer>();for(int i=0;i<members.size();i++)memberIndices.add(i);
            for(int member:MossTransferSettings.order(memberIndices,order,memberCursors.getOrDefault(groupIndex,0),orderingRandom))keys.add(new Candidate(members.get(member),groupIndex,member));
        }
        if(keys.isEmpty())return false;
        var context=new Context(grid,allowance,null);
        for(var target:targets) {
        for (int i = 0; i < keys.size() && context.hasOperationsLeft(); i++) {
            var candidate=keys.get(i);var key=candidate.key();
            long maximum = (long)context.getOperationsRemaining() * key.getAmountPerOperation();
            long moved = craftOnly ? 0 : target.output().transfer(context, key, maximum);
            if (moved > 0) { context.reduceOperationsRemaining(Math.max(1, moved / key.getAmountPerOperation())); nextCandidate=candidate.group()+1;memberCursors.put(candidate.group(),candidate.member()+1); }
            else if (isUpgradedWith(AEItems.CRAFTING_CARD)) {
                // Only an explicit exact sample can select the identity of a crafting request.
                for (int slot = 0; slot < capacity(); slot++) if (key.equals(getConfig().getKey(slot))) {
                    long accepted = target.output().push(key, maximum, Actionable.SIMULATE);
                    if (accepted > 0 && host.requestIoCraft(grid.getCraftingService(), slot, key, accepted)){context.reduceOperationsRemaining(Math.max(1, accepted / key.getAmountPerOperation()));nextCandidate=candidate.group()+1;memberCursors.put(candidate.group(),candidate.member()+1);}
                    break;
                }
            }
        }
        }
        account(false,context.initial,context.remaining);return context.hasDoneWork();
    }
    public long insertCraftedItems(ICraftingLink link,AEKey key,long amount,Actionable mode){
        if(!(getLevel() instanceof ServerLevel)||!host.readyIo())return 0;
        compile();long moved=0,simulatedOperations=0;
        if(acceptsOutput(key))for(var target:targets()){
            long operations=limited()?Math.max(0,(long)budget(false)-(mode==Actionable.SIMULATE?simulatedOperations:0)):0;
            long allowance=limited()?operations*key.getAmountPerOperation():amount;
            if(allowance<=0)break;
            long sent=target.output().push(key,Math.min(amount-moved,allowance),mode);moved+=sent;
            simulatedOperations+=(sent+key.getAmountPerOperation()-1)/key.getAmountPerOperation();
            if(mode==Actionable.MODULATE&&limited())quota.consume(clock.getAsLong(),false,(sent+key.getAmountPerOperation()-1)/key.getAmountPerOperation());
            if(moved>=amount)return moved;
        }
        // Detached/full targets must not trap an accepted craft or drop its result.
        var grid=getMainNode().getGrid();
        return moved+(grid==null?0:grid.getStorageService().getInventory().insert(key,amount-moved,mode,source));
    }
    public void writeToNBT(CompoundTag tag, HolderLookup.Provider registries) {
        saveTransferSettings(tag);input.writeToChildTag(tag,"mossInput",registries);
        tag.putBoolean("mossInputEnabled",inputEnabled); tag.putBoolean("mossOutputEnabled",outputEnabled);
        tag.putString("mossInputQuery",inputQuery); tag.putString("mossOutputQuery",outputQuery);
        tag.putString("mossInputBindings",new Gson().toJson(inputBindings)); tag.putString("mossOutputBindings",new Gson().toJson(outputBindings));
        tag.putInt("mossNextCandidate",nextCandidate);
        tag.putUUID("mossLinkId",linkId);tag.put("mossTargets",MossBusEndpoint.saveAll(remote));
        tag.putInt("mossPriority",priority);tag.putString("mossInputBooks",MossBusRules.encode(inputBooks));tag.putString("mossOutputBooks",MossBusRules.encode(outputBooks));
    }
    public void readFromNBT(CompoundTag tag, HolderLookup.Provider registries) {
        loadTransferSettings(tag);input.readFromChildTag(tag,"mossInput",registries);
        inputEnabled = tag.getBoolean("mossInputEnabled");
        outputEnabled = tag.getBoolean("mossOutputEnabled");
        inputQuery = tag.getString("mossInputQuery"); outputQuery = tag.getString("mossOutputQuery");
        inputBindings = decodeBindings(tag.getString("mossInputBindings")); outputBindings = decodeBindings(tag.getString("mossOutputBindings"));
        if(tag.hasUUID("mossLinkId"))linkId=tag.getUUID("mossLinkId");
        remote.clear();remote.addAll(MossBusEndpoint.loadAll(tag.getList("mossTargets",10)));facades.clear();
        nextCandidate = tag.getInt("mossNextCandidate"); inputRule = outputRule = null;bookGroups=null;
        priority=tag.getInt("mossPriority");inputBooks=MossBusRules.restore(tag.getString("mossInputBooks"),inputQuery,inputBindings);
        outputBooks=MossBusRules.restore(tag.getString("mossOutputBooks"),outputQuery,outputBindings);
    }
    public void exportSettings(SettingsFrom mode,DataComponentMap.Builder builder) {
        if(getLevel()==null)return;
        var tag=new CompoundTag();saveTransferSettings(tag);input.writeToChildTag(tag,"input",getLevel().registryAccess());
        tag.putBoolean("inputEnabled",inputEnabled);tag.putBoolean("outputEnabled",outputEnabled);
        tag.putString("inputQuery",inputQuery);tag.putString("outputQuery",outputQuery);
        tag.putString("inputBindings",new Gson().toJson(inputBindings));tag.putString("outputBindings",new Gson().toJson(outputBindings));
        tag.putInt("priority",priority);tag.putString("inputBooks",MossBusRules.encode(inputBooks));tag.putString("outputBooks",MossBusRules.encode(outputBooks));
        var root=new CompoundTag();root.put("recursivecraft_moss_io",tag);builder.set(DataComponents.CUSTOM_DATA,CustomData.of(root));
    }
    public void importSettings(SettingsFrom mode,DataComponentMap components,Player player) {
        var data=components.get(DataComponents.CUSTOM_DATA);if(data==null||getLevel()==null)return;
        var root=data.copyTag();if(!root.contains("recursivecraft_moss_io"))return;var tag=root.getCompound("recursivecraft_moss_io");loadTransferSettings(tag);
        input.readFromChildTag(tag,"input",getLevel().registryAccess());inputEnabled=tag.getBoolean("inputEnabled");outputEnabled=tag.getBoolean("outputEnabled");
        setRules(true,MossBusRules.restore(tag.getString("inputBooks"),tag.getString("inputQuery"),decodeBindings(tag.getString("inputBindings"))));
        setRules(false,MossBusRules.restore(tag.getString("outputBooks"),tag.getString("outputQuery"),decodeBindings(tag.getString("outputBindings"))));
        setPriority(tag.getInt("priority"));changed();
    }
    public static Map<String,String> decodeBindings(String json) {
        try { var object = JsonParser.parseString(json).getAsJsonObject(); if (object.size() > 63) return Map.of();
            var values = new HashMap<String,String>(); for (var e : object.entrySet()) if (e.getValue().isJsonPrimitive()) values.put(e.getKey(),e.getValue().getAsString()); return Map.copyOf(values);
        } catch (RuntimeException e) { return Map.of(); }
    }
    private final class Context implements StackTransferContext {
        private final IGrid grid; private final int initial; private int remaining; private final IPartitionList filter;
        Context(IGrid grid,int operations,IPartitionList filter) { this.grid=grid; initial=remaining=operations; this.filter=filter; }
        public appeng.api.networking.storage.IStorageService getInternalStorage() { return grid.getStorageService(); }
        public appeng.api.networking.energy.IEnergySource getEnergySource() { return grid.getEnergyService(); }
        public appeng.api.networking.security.IActionSource getActionSource() { return source; }
        public int getOperationsRemaining() { return remaining; }
        public void setOperationsRemaining(int amount) { remaining=amount; }
        public boolean hasOperationsLeft() { return remaining>0; }
        public boolean hasDoneWork() { return remaining<initial; }
        public boolean isKeyTypeEnabled(AEKeyType type) { return true; }
        public boolean isInFilter(AEKey key) { return filter==null || filter.isListed(key); }
        public IPartitionList getFilter() { return filter==null ? appeng.util.prioritylist.DefaultPriorityList.INSTANCE : filter; }
        public void setInverted(boolean inverted) { }
        public boolean isInverted() { return false; }
        public boolean canInsert(AEItemKey key,long amount) { return grid.getStorageService().getInventory().insert(key,amount,Actionable.SIMULATE,source)>0; }
        public void reduceOperationsRemaining(long amount) { remaining-=Math.min(remaining,amount); }
    }
}
