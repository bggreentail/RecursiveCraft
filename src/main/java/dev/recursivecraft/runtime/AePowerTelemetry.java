package dev.recursivecraft.runtime;

import appeng.api.config.*;
import appeng.api.networking.*;
import appeng.api.networking.energy.*;
import appeng.api.parts.IPartHost;
import appeng.parts.AEBasePart;
import appeng.me.helpers.IGridConnectedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.core.Direction;
import net.neoforged.neoforge.energy.IEnergyStorage;
import java.util.*;
import static dev.recursivecraft.runtime.GeneratorOutputAdapters.*;

/** AE work is observed at explicit native debit sites, independently of storage charging. */
public final class AePowerTelemetry {
    private static final Map<BlockEntity,Account> ACCOUNTS=new WeakHashMap<>();
    private static final class Account implements PowerTelemetrySource { }
    private static final ThreadLocal<Object> SCOPED_OWNER=new ThreadLocal<>();
    public static <T> T scoped(Object owner,java.util.function.Supplier<T> action) {
        Object previous=SCOPED_OWNER.get();SCOPED_OWNER.set(owner);
        try{return action.get();}finally{if(previous==null)SCOPED_OWNER.remove();else SCOPED_OWNER.set(previous);}
    }
    public static void scopedUsed(double ae){Object owner=SCOPED_OWNER.get();if(owner!=null)used(owner,ae);}
    private AePowerTelemetry() { }
    public static double fePerAe(){return PowerUnit.AE.convertTo(PowerUnit.FE,1);}
    private static Account account(BlockEntity be){return ACCOUNTS.computeIfAbsent(be,k->new Account());}
    public static void clear(){ACCOUNTS.clear();}
    static boolean ownMachine(BlockEntity be) {
        return be instanceof dev.recursivecraft.content.AutoFarmBlockEntity
            ||be instanceof dev.recursivecraft.content.ChunkMinerBlockEntity
            ||be instanceof dev.recursivecraft.content.LootFabricatorBlockEntity
            ||be instanceof dev.recursivecraft.content.MythicSpawnerBlockEntity
            ||be instanceof dev.recursivecraft.content.OmniLootFabricatorBlockEntity
            ||be instanceof dev.recursivecraft.content.SelfIteratingSimChamberBlockEntity;
    }
    static Adapter inspect(BlockEntity be) {
        if(be instanceof dev.recursivecraft.content.MachinePartBlockEntity)return null;
        boolean own=ownMachine(be);
        if(!own && !(be instanceof IInWorldGridNodeHost) && !(be instanceof IPartHost))return null;
        // Energy cells and acceptors are network supplies, not consumers of their own output.
        if(be instanceof IAEPowerStorage storage && storage.isAEPublicPowerStorage())
            return new Adapter(PowerGridMeter.Kind.UNKNOWN,"ae2:storage",()->account(be),
                ()->stored(be,false),()->stored(be,true),()->1,()->Double.NaN);
        return new Adapter(PowerGridMeter.Kind.CONSUMER,own?"recursivecraft:ae":"ae2:node",()->account(be),
            ()->stored(be,false),()->stored(be,true),()->1,()->Double.NaN)
            .consumer(3,()->{
                double idle=idle(be)*PowerMultiplier.CONFIG.multiplier*fePerAe();
                if(own && (be instanceof dev.recursivecraft.content.OmniLootFabricatorBlockEntity
                    ||be instanceof dev.recursivecraft.content.SelfIteratingSimChamberBlockEntity)) {
                    double work=number(call(be,"powerPerTick"));
                    if(work>0) {
                        double fromFe=Math.min(work,Math.max(0,stored(be,false)));
                        return idle+fromFe+PowerMultiplier.CONFIG.multiply(work-fromFe)*fePerAe();
                    }
                }
                return idle>0?idle:Double.NaN;
            },own?"native_ae":"native_idle");
    }
    private static long stored(BlockEntity be,boolean capacity) {
        if(ownMachine(be)) {
            IEnergyStorage e=(IEnergyStorage)field(be,"energy");
            return capacity?e.getMaxEnergyStored():e.getEnergyStored();
        }
        if(be instanceof IAEPowerStorage e) {
            double value=(capacity?e.getAEMaxPower():e.getAECurrentPower())*fePerAe();
            return (long)Math.min(Long.MAX_VALUE,Math.max(0,value));
        }
        // Do not repeat the shared grid's battery contents for every node.
        return -1;
    }
    static Set<IGridNode> nodes(BlockEntity be) {
        Set<IGridNode> nodes=Collections.newSetFromMap(new IdentityHashMap<>());
        if(be instanceof IGridConnectedBlockEntity host)nodes.add(host.getMainNode().getNode());
        else if(be instanceof IPartHost host) {
            for(Direction side:new Direction[]{null,Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
                var part=host.getPart(side);if(part!=null){nodes.add(part.getGridNode());nodes.add(part.getExternalFacingNode());}
            }
        } else if(be instanceof IInWorldGridNodeHost host)for(Direction side:Direction.values())nodes.add(host.getGridNode(side));
        nodes.remove(null);return nodes;
    }
    private static double idle(BlockEntity be){return nodes(be).stream().mapToDouble(IGridNode::getIdlePowerUsage).sum();}
    public static BlockEntity owner(Object owner) {
        if(owner instanceof BlockEntity be)return be;
        if(owner instanceof AEBasePart part && part.getHost()!=null)return part.getHost().getBlockEntity();
        return null;
    }
    public static void used(Object owner,double ae) {
        BlockEntity be=owner(owner);
        if(be==null || be.getLevel()==null || be.getLevel().isClientSide())return;
        Account account=ACCOUNTS.get(be);if(account!=null)PowerGridMeter.record(account,3,ae*fePerAe());
    }
    public static void feUsed(BlockEntity be,double fe){recordFe(be,3,fe);}
    public static void feInput(BlockEntity be,double fe){recordFe(be,1,fe);}
    private static void recordFe(BlockEntity be,int channel,double fe) {
        if(be.getLevel()==null || be.getLevel().isClientSide())return;
        Account account=ACCOUNTS.get(be);if(account!=null)PowerGridMeter.record(account,channel,fe);
    }
    public static double extract(Object owner,IEnergySource source,double amount,Actionable mode,PowerMultiplier multiplier) {
        double extracted=source.extractAEPower(amount,mode,multiplier);
        if(mode==Actionable.MODULATE)used(owner,multiplier.multiply(extracted));
        return extracted;
    }
    /** Attribute only the observed native maintenance withdrawal, proportionally if underpowered.
     * The grid's channel overhead is intentionally not assigned to every attached machine. */
    public static void idleCharged(IGrid grid,double requested,double extracted,PowerMultiplier multiplier) {
        if(ACCOUNTS.isEmpty() || requested<=0 || extracted<=0)return;
        double fraction=Math.min(1,extracted/requested);
        for(var entry:ACCOUNTS.entrySet()) {
            var be=entry.getKey();if(!PowerGridMeter.watching(entry.getValue()))continue;
            for(var node:nodes(be))if(node.getGrid()==grid)used(be,multiplier.multiply(node.getIdlePowerUsage()*fraction));
        }
    }
}
