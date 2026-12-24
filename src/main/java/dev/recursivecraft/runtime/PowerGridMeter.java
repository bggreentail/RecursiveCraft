package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Subscription-scoped native telemetry. No capability replacement, actor guessing or periodic buffer inference. */
@EventBusSubscriber(modid="recursivecraft")
public final class PowerGridMeter {
    public static final int SAMPLE_TICKS=20;
    public enum Kind { GENERATOR, CONSUMER, UNKNOWN }
    private static final Map<ServerLevel,Map<Long,Device>> LEVELS=new IdentityHashMap<>();
    private static final Map<Object,Device> OWNERS=new IdentityHashMap<>();
    private static volatile Thread serverThread;
    private PowerGridMeter() { }
    public static boolean watching(Object container) {
        return Thread.currentThread()==serverThread && OWNERS.containsKey(container);
    }

    /** Called after a native operation completed; amount is the actual accepted/extracted amount. */
    public static void record(Object container,int channel,double amount) {
        if(Thread.currentThread()!=serverThread || OWNERS.isEmpty())return;
        Device d=OWNERS.get(container);
        if(d==null || !d.level.getServer().isSameThread() || !d.valid())return;
        if(channel==4)channel=d.kind()==Kind.GENERATOR?0:1;
        if(d.kind()==Kind.CONSUMER) {
            if(channel==d.adapter.consumptionChannel())channel=3;
            else if(channel==0)return; // Generator-only hook; a base FE receive hook already counts AA input.
            else if(channel==3)return;
        }
        d.window.add(channel,amount*d.adapter.fePerUnit());
    }
    /** On-demand generators convert fuel directly into delivered FE; both quantities are identical. */
    public static void delivered(Object generator,double amount) {
        record(generator,0,amount);record(generator,2,amount);
    }

    public static List<Device> devices(ServerLevel level,BlockPos center,int radius) {
        if(!level.getServer().isSameThread())throw new IllegalStateException("Power telemetry requires the server thread");
        serverThread=Thread.currentThread();
        Map<Long,Device> table=LEVELS.computeIfAbsent(level,k->new HashMap<>());
        List<Device> result=new ArrayList<>();
        long now=level.getGameTime();
        for(int x=(center.getX()-radius)>>4;x<=(center.getX()+radius)>>4;x++)
            for(int z=(center.getZ()-radius)>>4;z<=(center.getZ()+radius)>>4;z++) {
                var chunk=level.getChunkSource().getChunkNow(x,z);
                if(chunk==null)continue;
                for(var be:chunk.getBlockEntities().values()) {
                    if(be.getBlockPos().distSqr(center)>(long)radius*radius || be.isRemoved())continue;
                    Device d=table.get(be.getBlockPos().asLong());
                    if(d!=null && d.owner!=be){remove(d);table.remove(d.pos().asLong());d=null;}
                    if(d==null) {
                        var adapter=GeneratorOutputAdapters.inspect(be);
                        if(adapter==null || adapter.kind()==Kind.GENERATOR&&!adapter.source().startsWith("appgen:"))continue;
                        d=new Device(level,be,adapter,now);table.put(be.getBlockPos().asLong(),d);
                    }
                    d.expires=now+60;
                    d.refresh();result.add(d);
                }
            }
        // A turbine's casings or a solar network's panels share one native store.
        // Keep the current observer (and its window), even if another part is in range.
        Set<Device> unique=Collections.newSetFromMap(new IdentityHashMap<>());
        List<Device> merged=new ArrayList<>();
        for(Device candidate:result) {
            Device actual=candidate.adapter.shared()?OWNERS.getOrDefault(candidate.container,candidate):candidate;
            actual.expires=now+60;
            if(unique.add(actual))merged.add(actual);
        }
        return merged;
    }
    public static void clear() { serverThread=null;LEVELS.clear();OWNERS.clear();AePowerTelemetry.clear(); }
    private static void remove(Device d) { OWNERS.entrySet().removeIf(e->e.getValue()==d); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if(event.getLevel() instanceof ServerLevel level) {
            var removed=LEVELS.remove(level);if(removed!=null)removed.values().forEach(PowerGridMeter::remove);
        }
    }
    @SubscribeEvent public static void stop(net.neoforged.neoforge.event.server.ServerStoppedEvent event){clear();}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGH) public static void tick(ServerTickEvent.Post event) {
        for(var entry:LEVELS.entrySet()) {
            ServerLevel level=entry.getKey();long now=level.getGameTime();
            var iterator=entry.getValue().values().iterator();
            while(iterator.hasNext()) {
                Device d=iterator.next();
                if(now>d.expires || !d.valid()) {remove(d);iterator.remove();continue;}
                if(now%20==0){d.refresh();d.window.sample(now);}
            }
        }
    }
    public static Totals totals(List<Device> devices) {
        double generation=0,input=0,output=0,prediction=0;long stored=0,capacity=0;int gens=0,consumers=0,unknown=0,predicted=0;
        for(Device d:devices) {
            if(d.kind()==Kind.GENERATOR)gens++;else if(d.kind()==Kind.CONSUMER)consumers++;
            double rate=d.kind()==Kind.GENERATOR?d.generation():d.consumption();
            if(!Double.isFinite(rate))unknown++;
            if(Double.isFinite(d.generation()))generation+=d.generation();
            if(Double.isFinite(d.consumption()))input+=d.consumption();
            double demand=d.prediction();if(Double.isFinite(demand)){prediction+=demand;predicted++;}
            if(d.kind()==Kind.GENERATOR && Double.isFinite(d.rateOut()))output+=d.rateOut();
            stored=safeAdd(stored,Math.max(0,d.stored()));capacity=safeAdd(capacity,Math.max(0,d.capacity()));
        }
        return new Totals(devices.size(),gens,consumers,generation,input,stored,capacity,output,unknown,prediction,predicted);
    }
    private static long safeAdd(long a,long b){return a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b;}
    public record Totals(int machines,int generators,int consumers,double generation,double consumption,
                         long stored,long capacity,double output,int unknown,double prediction,int predicted) { }

    public static final class Device {
        private final ServerLevel level;
        private final BlockEntity owner;
        private GeneratorOutputAdapters.Adapter adapter;
        private PowerWindow window;
        private long expires,stored,capacity;
        private boolean supported;
        private Object container;
        Device(ServerLevel level,BlockEntity owner,GeneratorOutputAdapters.Adapter adapter,long now) {
            this.level=level;this.owner=owner;this.adapter=adapter;window=new PowerWindow(now);expires=now+60;
        }
        boolean valid(){return !owner.isRemoved() && level.hasChunkAt(pos()) && level.getBlockEntity(pos())==owner;}
        void refresh() {
            try {
                Object next=adapter.container();
                if(next!=container || (!supported && kind()!=Kind.UNKNOWN)) {
                    remove(this);container=next;window=new PowerWindow(level.getGameTime());
                    supported=kind()!=Kind.UNKNOWN && next instanceof PowerTelemetrySource;
                    if(supported) {
                        Device previous=OWNERS.get(next);
                        if(previous==null || previous==this || !previous.valid())OWNERS.put(next,this);else supported=false;
                    }
                }
                stored=adapter.stored();capacity=adapter.capacity();
            } catch(RuntimeException failed){supported=false;container=null;stored=capacity=-1;remove(this);}
        }
        public BlockPos pos(){return owner.getBlockPos();}
        public Kind kind(){return adapter.kind();}
        public String source(){return supported?adapter.source():"unsupported";}
        public String unit(){return adapter.source().startsWith("ae2:")||adapter.source().equals("recursivecraft:ae")?"AE":"FE";}
        public double fePerUnit(){return unit().equals("AE")?AePowerTelemetry.fePerAe():1;}
        public double generation(){return kind()==Kind.GENERATOR && supported?window.generation():Double.NaN;}
        public double consumption(){return kind()==Kind.CONSUMER && supported && adapter.consumptionChannel()>=0?window.used():Double.NaN;}
        public double input(){return supported?window.input():Double.NaN;}
        public double prediction(){
            if(kind()!=Kind.CONSUMER)return Double.NaN;
            double nativeDemand=adapter.predicted();
            double observed=supported&&adapter.consumptionChannel()>=0?window.observedDemand():Double.NaN;
            return PowerWindow.forecast(nativeDemand,observed);
        }
        public String predictionBasis(){
            double nativeDemand=adapter.predicted(),predicted=prediction();
            return !Double.isFinite(predicted)?"unknown":Double.isFinite(nativeDemand)&&nativeDemand>=predicted?adapter.demandBasis():"observed";
        }
        // Several consumer buffers use extract for both internal work and transfer. Only the
        // generator adapters promise that this channel represents energy delivered externally.
        public double rateOut(){return supported&&kind()==Kind.GENERATOR?window.output():Double.NaN;}
        public double reportedRate(){return adapter.rated();}
        public long stored(){return stored;}
        public long capacity(){return capacity;}
    }
}
