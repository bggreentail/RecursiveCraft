package dev.recursivecraft.storage;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.*;
import appeng.api.storage.MEStorage;
import java.util.*;
import java.util.function.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** Bounded, shared inventory view. All handler calls stay on the server thread. */
public final class LinkedContainerStorage implements MEStorage {
    public record Port(String id, IItemHandler handler) {}
    public interface Journal {
        void before(Port port, int slot, AEItemKey key, int amount, boolean insert, long confirmed);
        void uncertain(RuntimeException failure);
        void done();
    }
    private record Slot(Port port, int slot) {}
    private record Value(AEItemKey key, long amount) {}
    private final Supplier<List<Port>> ports;
    private final BooleanSupplier available;
    private final LongSupplier clock;
    private final Runnable changed;
    private final Journal journal;
    private List<Port> current = List.of();
    private List<Integer> sizes=List.of();
    private int insertPort,insertSlot;
    private final Map<Slot, Value> values = new LinkedHashMap<>();
    private final Map<AEItemKey, Long> totals = new LinkedHashMap<>();
    private final Map<AEItemKey, LinkedHashSet<Slot>> index = new HashMap<>();
    private long requestedUntil, topologyTick = Long.MIN_VALUE;
    private int portCursor, slotCursor;
    private boolean scanned;
    public LinkedContainerStorage(Supplier<List<Port>> ports, BooleanSupplier available, LongSupplier clock, Runnable changed, Journal journal) {
        this.ports=ports; this.available=available; this.clock=clock; this.changed=changed; this.journal=journal;
    }
    public void touch() { requestedUntil=clock.getAsLong()+40; }
    public boolean needsScan(){return clock.getAsLong()<=requestedUntil;}
    public boolean ready() {
        touch();if(!available.getAsBoolean())return false;
        try{refreshPorts();return scanned;}catch(RuntimeException failure){journal.uncertain(failure);return false;}
    }
    public void invalidate() { topologyTick=Long.MIN_VALUE; scanned=false; touch(); }
    private void refreshPorts() {
        if (topologyTick==clock.getAsLong()) return;
        topologyTick=clock.getAsLong();
        var unique=Collections.newSetFromMap(new IdentityHashMap<IItemHandler,Boolean>());
        List<Port> next=ports.get().stream().filter(p->unique.add(p.handler())).toList();
        var nextSizes=next.stream().map(p->p.handler.getSlots()).toList();
        if (next.equals(current)&&nextSizes.equals(sizes)) return;
        current=next; sizes=nextSizes; values.clear(); totals.clear(); index.clear(); portCursor=slotCursor=insertPort=insertSlot=0; scanned=next.isEmpty(); changed.run();
    }
    /** A complete first pass is required before planning. Later passes update exact slot deltas. */
    public void scan(int budget) {
        if (clock.getAsLong()>requestedUntil || !available.getAsBoolean()) return;
        try {
            refreshPorts();
            int emptyVisits=0;
            while (budget>0 && !current.isEmpty()) {
                Port port=current.get(portCursor);
                if (slotCursor>=port.handler().getSlots()) {
                    slotCursor=0; portCursor++;
                    if(portCursor>=current.size()){portCursor=0;scanned=true;break;}
                    if(++emptyVisits>current.size())break;
                    continue;
                }
                update(new Slot(port,slotCursor++)); budget--;
            }
        } catch(RuntimeException failure) { journal.uncertain(failure); }
    }
    private void update(Slot slot) {
        var stack=slot.port.handler.getStackInSlot(slot.slot);
        Value next=stack.isEmpty()?null:new Value(AEItemKey.of(stack),stack.getCount());
        Value old=values.get(slot);
        if(Objects.equals(old,next))return;
        if(old!=null){
            long left=totals.getOrDefault(old.key,0L)-old.amount;
            if(left<=0)totals.remove(old.key);else totals.put(old.key,left);
            var locations=index.get(old.key);if(locations!=null){locations.remove(slot);if(locations.isEmpty())index.remove(old.key);}
        }
        if(next==null)values.remove(slot);
        else {values.put(slot,next);totals.merge(next.key,next.amount,Math::addExact);index.computeIfAbsent(next.key,k->new LinkedHashSet<>()).add(slot);}
        changed.run();
    }
    @Override public void getAvailableStacks(KeyCounter out) {
        touch(); if(!available.getAsBoolean())return;
        try {refreshPorts();totals.forEach(out::add);}catch(RuntimeException failure){journal.uncertain(failure);}
    }
    @Override public long extract(AEKey key,long amount,Actionable mode,IActionSource source) {return transfer(key,amount,mode,false);}
    @Override public long insert(AEKey key,long amount,Actionable mode,IActionSource source) {return transfer(key,amount,mode,true);}
    private long transfer(AEKey key,long amount,Actionable mode,boolean insert) {
        if(!(key instanceof AEItemKey item)||amount<=0||!available.getAsBoolean())return 0;
        touch(); long confirmed=0; boolean uncertain=false;
        try {
            refreshPorts();
            List<Slot> candidates=new ArrayList<>();
            if(insert){
                // Bounded per request; repeated settlement resumes without dropping the remaining assets.
                int p=insertPort,s=insertSlot,visited=0;
                while(!current.isEmpty()&&visited<current.size()+1&&candidates.size()<4096){
                    var port=current.get(p);
                    if(s>=port.handler.getSlots()){s=0;p=(p+1)%current.size();visited++;if(p==insertPort&&s==insertSlot)break;continue;}
                    candidates.add(new Slot(port,s++));
                    if(p==insertPort&&s==insertSlot)break;
                }
            } else candidates.addAll(index.getOrDefault(item,new LinkedHashSet<>()).stream().limit(4096).toList());
            int calls=0;
            for(var slot:candidates){
                if(confirmed>=amount||calls>=4096||!available.getAsBoolean())break;
                do {
                    int wanted=(int)Math.min(amount-confirmed,insert?Integer.MAX_VALUE:item.getMaxStackSize());
                    if(wanted<=0)break;
                    if(!insert&&!item.matches(slot.port.handler.getStackInSlot(slot.slot))) {update(slot);break;}
                    if(mode==Actionable.MODULATE)journal.before(slot.port,slot.slot,item,wanted,insert,confirmed);
                    long moved;
                    if(insert){
                        var remainder=slot.port.handler.insertItem(slot.slot,item.toStack(wanted),mode==Actionable.SIMULATE);
                        if(!remainder.isEmpty()&&(!item.matches(remainder)||remainder.getCount()>wanted))throw new IllegalStateException("Invalid container insertion result");
                        moved=wanted-remainder.getCount();
                    }else{
                        var extracted=slot.port.handler.extractItem(slot.slot,wanted,mode==Actionable.SIMULATE);
                        if(!extracted.isEmpty()&&(!item.matches(extracted)||extracted.getCount()>wanted))throw new IllegalStateException("Invalid container extraction result");
                        moved=extracted.getCount();
                        // Simulation cannot repeatedly count the same stack. Large handlers expose their quantity.
                        if(mode==Actionable.SIMULATE&&moved==item.getMaxStackSize())moved=Math.min(amount-confirmed,slot.port.handler.getStackInSlot(slot.slot).getCount());
                    }
                    calls++; confirmed+=moved;
                    if(mode==Actionable.MODULATE){journal.done();update(slot);}
                    if(moved==0||mode==Actionable.SIMULATE||insert)break;
                }while(confirmed<amount&&calls<4096);
            }
        } catch(RuntimeException failure){uncertain=true;journal.uncertain(failure);}
        // Only acknowledged movements are returned. The hub freezes on an unknown result, retaining its exact intent.
        if(!uncertain&&mode==Actionable.MODULATE)journal.done();
        if(!uncertain&&insert&&confirmed==0&&!current.isEmpty()){
            // Advance failed probes (including simulations) so very large inventories cannot starve later slots.
            int left=4096;
            for(int visits=0;left>0&&visits<=current.size();visits++){
                int remaining=Math.max(0,sizes.get(insertPort)-insertSlot);
                if(left<remaining){insertSlot+=left;break;}
                left-=remaining;insertSlot=0;insertPort=(insertPort+1)%current.size();
            }
        }
        return confirmed;
    }
    @Override public Component getDescription(){return Component.translatable("block.recursivecraft.container_planner");}
}
