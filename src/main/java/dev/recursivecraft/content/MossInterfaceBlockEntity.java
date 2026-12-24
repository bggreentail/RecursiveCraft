package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.networking.*;
import appeng.api.networking.storage.IStorageWatcherNode;
import appeng.api.stacks.*;
import appeng.api.storage.*;
import appeng.api.util.AECableType;
import appeng.me.helpers.*;
import dev.recursivecraft.runtime.MossInterfaceStocks;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.items.IItemHandler;

/** ME consumer with a revocable virtual output; never mounts its own view into ME storage. */
// Legacy virtual container: unregistered since the block interface replacement (2026-10-09).
// Saved data is retained under mossLegacyVirtual by MossIOInterfaceBlockEntity.
public final class MossInterfaceBlockEntity extends BlockEntity implements IGridConnectedBlockEntity,IStorageWatcherNode {
    public static final MEStorage BLOCKED_STORAGE=new MEStorage(){@Override public Component getDescription(){return Component.literal("苔晶接口：虚拟库存禁止再次挂载");}};
    private final IManagedGridNode node=GridHelper.createManagedNode(this,new IGridNodeListener<MossInterfaceBlockEntity>(){
        @Override public void onSaveChanges(MossInterfaceBlockEntity be,IGridNode node){be.setChanged();}
        @Override public void onGridChanged(MossInterfaceBlockEntity be,IGridNode node){be.detach();}
        @Override public void onStateChanged(MossInterfaceBlockEntity be,IGridNode node,State state){if(!node.isActive())be.revoke();}
    }).setInWorldNode(true).setFlags(GridFlags.REQUIRE_CHANNEL).setIdlePowerUsage(1.0).setTagName("node");
    private final Map<AEItemKey,Long> reserves=new HashMap<>();
    private final Map<AEItemKey,Integer> maintained=new HashMap<>();
    private List<Rule> rules=List.of();
    private final LinkedHashSet<AEItemKey> samples=new LinkedHashSet<>();
    private MossInterfaceView<AEItemKey> view=new MossInterfaceView<>(List.of());
    private MossInterfaceItemHandler handler;
    private MossInterfaceBudget budget;
    private IGrid joined;
    private long epoch,catalogGeneration=Long.MIN_VALUE;
    private Set<String> allowed=Set.of();
    private boolean enabled=true,dirty=true,seeded,nested,unloaded,neighborUpdatePending;
    private String error="";
    private String warning="",ruleToken="";
    private final MossInterfaceRuleApproval ruleApproval=new MossInterfaceRuleApproval();
    private UUID owner;
    private static final int RATE=1_000_000;
    private int defaultMaintain=64;
    private long defaultReserve;
    private Direction exposedRear;
    public MossInterfaceBlockEntity(BlockPos pos,BlockState state){super(MossInterfaceContent.ENTITY.get(),pos,state);node.setVisualRepresentation(MossInterfaceContent.ITEM.get());node.addService(IStorageWatcherNode.class,this);}
    @Override public IManagedGridNode getMainNode(){return node;}
    @Override public void saveChanges(){setChanged();}
    @Override public AECableType getCableConnectionType(Direction side){return AECableType.SMART;}
    @Override public void setBlockState(BlockState state){
        var previous=getBlockState();super.setBlockState(state);
        if(previous.hasProperty(BlockStateProperties.HORIZONTAL_FACING)&&state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
            &&previous.getValue(BlockStateProperties.HORIZONTAL_FACING)!=state.getValue(BlockStateProperties.HORIZONTAL_FACING))configurationChanged();
    }
    public Direction front(){return getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING);}
    public Direction side(int relative){return switch(relative){case 0->front();case 1->front().getCounterClockWise();case 2->front().getClockWise();case 3->Direction.UP;case 4->Direction.DOWN;default->front().getOpposite();};}
    @Override public void setOwner(Player player){if(owner==null){owner=player.getUUID();node.setOwningPlayer(player);setChanged();}}
    public boolean canUse(Player player){return owner==null||owner.equals(player.getUUID())||player.hasPermissions(2);}
    public List<Rule> rules(){return rules;}
    public List<AEItemKey> samples(){return List.copyOf(samples);}
    public boolean enabled(){return enabled;}
    /** Legacy GUI compatibility; physical item access is now open on all six faces. */
    public int sides(){return 63;}
    public int rate(){return RATE;}
    public int defaultMaintain(){return defaultMaintain;}
    public int maintain(AEItemKey key){return maintained.getOrDefault(key,defaultMaintain);}
    public boolean customMaintain(AEItemKey key){return maintained.containsKey(key);}
    public long defaultReserve(){return defaultReserve;}
    public long reserve(AEItemKey key){return reserves.getOrDefault(key,defaultReserve);}
    public boolean customReserve(AEItemKey key){return reserves.containsKey(key);}
    public long now(){return level instanceof ServerLevel server?server.getServer().getTickCount():0;}
    public int quota(){return budget==null?0:budget.remaining(now(),RATE);}
    public AEItemKey binding(int slot){return view.key(slot);}
    public long amount(int slot){return view.amount(slot);}
    public int kinds(){return view.kinds();}
    public long epoch(){return epoch;}
    public String warning(){return warning;}
    public String ruleToken(){return ruleToken;}
    public boolean rulesAccepted(){return !dirty&&error.isEmpty()&&catalogGeneration==MossBusFilterCatalog.generation()&&(warning.isEmpty()||ruleApproval.accepts(ruleToken));}
    public void confirmRules(String expected,boolean accept){
        if(!accept){ruleApproval.revoke();revoke();setChanged();return;}
        if(dirty||!error.isEmpty()||warning.isEmpty()||catalogGeneration!=MossBusFilterCatalog.generation()||!ruleApproval.confirm(expected,ruleToken))throw new IllegalArgumentException("规则或匹配范围已变化，请查看预览后重新确认");
        revoke();publishHandler();setChanged();
    }
    public boolean ready(){return eligible(joined,epoch);}
    public boolean matches(AEItemKey key){return samples.contains(key)||allowed.contains(key.getId().toString());}
    private Comparator<AEItemKey> order(){return Comparator.comparing((AEItemKey key)->key.getId().toString()).thenComparing(key->key.toTagGeneric(level.registryAccess()).toString());}
    public String status(){
        if(!error.isEmpty())return error;if(nested)return "嵌套访问已阻断，请重新启用";
        if(!enabled)return "已暂停";if(node.getGrid()==null)return "AE 网络未连接";
        if(!node.isActive())return "网络未就绪／缺电／缺频道";
        if(!warning.isEmpty()&&!rulesAccepted())return "模糊规则待确认";
        if(rules.isEmpty()&&samples.isEmpty())return "未设置暴露规则";
        if(!seeded)return "准备视图";
        return switch(view.state()){case TOO_MANY->"现货种类超限："+view.kinds()+" / 54";case TABLE_FULL->"正在更新槽位";case READY->"运行："+view.kinds()+" / 54 种";};
    }
    public void setRules(List<Rule> next){MossBusRules.combined(next);if(next.size()+samples.size()>63)throw new IllegalArgumentException("过滤配置超过 63 条");if(MossBusRules.encode(next).length()>24000)throw new IllegalArgumentException("规则书本数据过大");rules=List.copyOf(next);ruleApproval.revoke();configurationChanged();}
    public void addSample(AEItemKey key){
        if(samples.contains(key))return;if(samples.size()+rules.size()>=63||key.toTagGeneric(level.registryAccess()).toString().length()>8192)throw new IllegalArgumentException("样本超限");
        samples.add(key);ruleApproval.revoke();configurationChanged();
    }
    public void removeSample(int index){if(index>=0&&index<samples.size()){samples.remove(samples().get(index));ruleApproval.revoke();configurationChanged();}}
    public void enabled(boolean next){if(enabled!=next){enabled=next;configurationChanged();}}
    public void settings(long reserve,int maintain){if(reserve<0||maintain<0||maintain>1_000_000)throw new IllegalArgumentException("数值超出范围");defaultReserve=reserve;defaultMaintain=maintain;configurationChanged();}
    public void settings(AEItemKey key,Long reserve,Integer maintain){
        if(reserve!=null&&reserve<0||maintain!=null&&(maintain<0||maintain>1_000_000))throw new IllegalArgumentException("数值超出范围");
        if(reserve!=null&&reserves.size()>=63&&!reserves.containsKey(key)||maintain!=null&&maintained.size()>=63&&!maintained.containsKey(key))throw new IllegalArgumentException("单物品覆盖已满");
        if(reserve==null)reserves.remove(key);else reserves.put(key,reserve);
        if(maintain==null)maintained.remove(key);else maintained.put(key,maintain);configurationChanged();
    }
    /** Old side popup is no longer reachable; all faces remain open even for a stale action. */
    @Deprecated public void toggleSide(int relative){}
    public void reserve(AEItemKey key,Long amount){if(amount!=null&&amount<0)throw new IllegalArgumentException("保留量不得为负");if(amount==null)reserves.remove(key);else{if(reserves.size()>=63&&!reserves.containsKey(key))throw new IllegalArgumentException("保留覆盖已满");reserves.put(key,amount);}configurationChanged();}
    private void configurationChanged(){dirty=true;seeded=false;nested=false;revoke();setChanged();}
    public void rebuild(){view=new MossInterfaceView<>(List.of());configurationChanged();}
    public void revoke(){epoch++;if(handler!=null){handler.revoke();handler=null;}if(level!=null&&!level.isClientSide)refreshItemCapability();}
    private void refreshItemCapability(){invalidateCapabilities();neighborUpdatePending=true;}
    private void notifyItemNeighbors(){
        if(!neighborUpdatePending)return;neighborUpdatePending=false;
        // Capability invalidation alone does not wake a Lithium hopper that slept while this face was unavailable.
        // Defer and coalesce ordinary neighbor updates until outside synchronous ME access/watcher callbacks.
        if(!unloaded&&!isRemoved()&&level instanceof ServerLevel server&&server.hasChunkAt(worldPosition)&&server.getBlockEntity(worldPosition)==this)
            server.updateNeighborsAt(worldPosition,getBlockState().getBlock());
    }
    private void detach(){revoke();if(joined!=null)MossInterfaceStocks.leave(joined,this);joined=null;seeded=false;}
    public void nestedAccess(){if(!nested){nested=true;revoke();}}
    public boolean eligible(IGrid grid,long generation){
        return !unloaded&&!isRemoved()&&level instanceof ServerLevel server&&server.getServer().isSameThread()
            &&server.hasChunkAt(worldPosition)&&server.getBlockEntity(worldPosition)==this&&grid!=null&&node.getGrid()==grid
            &&generation==epoch&&exposedRear==front().getOpposite()&&node.isActive()&&enabled&&!dirty&&error.isEmpty()&&!nested&&seeded
            &&catalogGeneration==MossBusFilterCatalog.generation()&&rulesAccepted()&&view.state()==MossInterfaceView.State.READY;
    }
    public IItemHandler items(Direction face){
        if(handler==null||!eligible(joined,epoch))return null;return handler;
    }
    public ItemStack extract(IGrid grid,long generation,AEItemKey key,int amount,boolean simulate){
        if(!eligible(grid,generation)||!matches(key)||maintain(key)==0)return ItemStack.EMPTY;
        try(var guard=MossInterfaceAccessGuard.enter(grid)){
            if(!guard.entered()){nestedAccess();return ItemStack.EMPTY;}
            var inventory=grid.getStorageService().getInventory();var source=new MachineSource(this);
            int actual=MossInterfaceTransfer.extract(true,Math.min(amount,maintain(key)),key.getMaxStackSize(),reserve(key),now(),RATE,budget,simulate,new MossInterfaceTransfer.Backend(){
                public long available(){return inventory.extract(key,Long.MAX_VALUE,Actionable.SIMULATE,source);}
                public long powered(int count,boolean test){return eligible(grid,generation)&&matches(key)?StorageHelper.poweredExtraction(grid.getEnergyService(),inventory,key,count,source,test?Actionable.SIMULATE:Actionable.MODULATE):0;}
            });
            return actual==0?ItemStack.EMPTY:key.toStack(actual);
        }
    }
    @Override public void updateWatcher(IStackWatcher watcher){watcher.setWatchAll(true);}
    @Override public void onStackChange(AEKey key,long amount){if(key instanceof AEItemKey item&&node.getGrid()!=null)MossInterfaceStocks.change(node.getGrid(),item,amount,now());}
    public void seedStock(Map<AEKey,Long> stock){
        if(dirty||!error.isEmpty()||joined!=node.getGrid())return;
        var filtered=new HashMap<AEItemKey,Long>();stock.forEach((key,amount)->{if(key instanceof AEItemKey item&&matches(item)&&amount>0)filtered.put(item,amount);});
        view.seed(filtered,order());seeded=true;publishHandler();
    }
    public void stockChanged(AEItemKey key,long amount){
        if(!seeded||dirty)return;if(!matches(key))return;
        var before=view.state();boolean added=view.update(key,amount,order());
        if(before!=view.state()){revoke();publishHandler();}else if(added)setChanged();
    }
    private void publishHandler(){
        if(seeded&&!dirty&&view.state()==MossInterfaceView.State.TABLE_FULL){revoke();view=view.rebuilt(order());}
        if(handler==null&&eligible(joined,epoch)){handler=new MossInterfaceItemHandler(this,joined,epoch,view);refreshItemCapability();setChanged();}
    }
    public void tick(){
        if(!(level instanceof ServerLevel))return;
        try{
        if(budget==null)budget=new MossInterfaceBudget(now());
        Direction rear=front().getOpposite();if(rear!=exposedRear){detach();node.setExposedOnSides(EnumSet.of(rear));exposedRear=rear;dirty=true;}
        if(node.getGrid()!=joined){detach();joined=node.getGrid();dirty=true;}
        if(!node.isActive()||joined==null){if(handler!=null)revoke();return;}
        if(catalogGeneration!=MossBusFilterCatalog.generation()){dirty=true;seeded=false;revoke();}
        if(dirty){
            var combined=MossBusRules.combined(rules);var compiled=combined.text().isBlank()?MossBusFilterCatalog.EMPTY:
                MossBusFilterCatalog.get(((ServerLevel)level).getServer()).compileAutomation(combined.text(),combined.bindings(),63-samples.size());
            error=compiled.error();warning=compiled.warning();allowed=compiled.items();catalogGeneration=MossBusFilterCatalog.generation();dirty=false;
            var configuration=new StringBuilder(MossBusRules.encode(rules));for(var sample:samples)configuration.append('\n').append(sample.toTagGeneric(level.registryAccess()));
            ruleToken=compiled.valid()?MossInterfaceRuleApproval.fingerprint(configuration.toString(),allowed,warning):"";
            String previousApproval=ruleApproval.saved();ruleApproval.reconcile(ruleToken);if(!previousApproval.equals(ruleApproval.saved()))setChanged();
            var old=view.bindings();var kept=new ArrayList<AEItemKey>();for(var key:old)kept.add(key!=null&&matches(key)?key:null);view=new MossInterfaceView<>(kept);
            MossInterfaceStocks.join(joined,this);MossInterfaceStocks.refresh(joined,this);
        }else{MossInterfaceStocks.join(joined,this);if(!seeded)MossInterfaceStocks.refresh(joined,this);}
        publishHandler();
        }finally{notifyItemNeighbors();}
    }
    @Override public void clearRemoved(){super.clearRemoved();unloaded=false;GridHelper.onFirstTick(this,be->{be.exposedRear=be.front().getOpposite();be.node.setExposedOnSides(EnumSet.of(be.exposedRear));be.node.create(be.getLevel(),be.getBlockPos());});}
    @Override public void onChunkUnloaded(){unloaded=true;detach();super.onChunkUnloaded();}
    @Override public void setRemoved(){unloaded=true;detach();node.destroy();super.setRemoved();}
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.saveAdditional(tag,registries);var n=new CompoundTag();node.saveToNBT(n);tag.put("node",n);
        if(owner!=null)tag.putUUID("owner",owner);tag.putBoolean("enabled",enabled);tag.putInt("sides",63);tag.putInt("maintain",defaultMaintain);tag.putLong("reserve",defaultReserve);tag.putString("rules",MossBusRules.encode(rules));
        tag.putString("ruleApproval",ruleApproval.saved());
        var exact=new ListTag();for(var key:samples)exact.add(key.toTagGeneric(registries));tag.put("samples",exact);
        var binding=new ListTag();for(int i=0;i<54;i++){var key=view.key(i);if(key!=null){var entry=new CompoundTag();entry.putInt("slot",i);entry.put("key",key.toTagGeneric(registries));binding.add(entry);}}tag.put("bindings",binding);
        var overrides=new ListTag();reserves.forEach((key,amount)->{var entry=new CompoundTag();entry.put("key",key.toTagGeneric(registries));entry.putLong("amount",amount);overrides.add(entry);});tag.put("reserves",overrides);
        var caps=new ListTag();maintained.forEach((key,amount)->{var entry=new CompoundTag();entry.put("key",key.toTagGeneric(registries));entry.putInt("amount",amount);caps.add(entry);});tag.put("maintained",caps);
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries){
        super.loadAdditional(tag,registries);revoke();if(tag.contains("node"))node.loadFromNBT(tag.getCompound("node"));owner=tag.hasUUID("owner")?tag.getUUID("owner"):null;
        enabled=!tag.contains("enabled")||tag.getBoolean("enabled");defaultMaintain=tag.contains("maintain")?Math.clamp(tag.getInt("maintain"),0,1_000_000):64;defaultReserve=Math.max(0,tag.getLong("reserve"));
        ruleApproval.restore(tag.getString("ruleApproval"));warning="";ruleToken="";
        try{String savedRules=tag.getString("rules");if(savedRules.length()>24000)throw new IllegalArgumentException();rules=MossBusRules.decode(savedRules);}catch(RuntimeException invalid){rules=List.of();enabled=false;error="规则存档损坏";}
        samples.clear();for(var raw:tag.getList("samples",Tag.TAG_COMPOUND))if(samples.size()<63&&AEKey.fromTagGeneric(registries,(CompoundTag)raw) instanceof AEItemKey key)samples.add(key);
        if(samples.size()+rules.size()>63){rules=List.of();enabled=false;error="过滤存档超过 63 条";}
        var saved=new ArrayList<AEItemKey>(Collections.nCopies(54,null));for(var raw:tag.getList("bindings",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;int slot=entry.getInt("slot");if(slot>=0&&slot<54&&AEKey.fromTagGeneric(registries,entry.getCompound("key")) instanceof AEItemKey key)saved.set(slot,key);}view=new MossInterfaceView<>(saved);
        reserves.clear();for(var raw:tag.getList("reserves",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(reserves.size()<63&&AEKey.fromTagGeneric(registries,entry.getCompound("key")) instanceof AEItemKey key)reserves.put(key,Math.max(0,entry.getLong("amount")));}
        maintained.clear();for(var raw:tag.getList("maintained",Tag.TAG_COMPOUND)){var entry=(CompoundTag)raw;if(maintained.size()<63&&AEKey.fromTagGeneric(registries,entry.getCompound("key")) instanceof AEItemKey key)maintained.put(key,Math.clamp(entry.getInt("amount"),0,1_000_000));}
        dirty=true;seeded=false;budget=null;
    }
}
