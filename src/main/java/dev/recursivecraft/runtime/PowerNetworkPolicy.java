package dev.recursivecraft.runtime;

import appeng.api.config.*;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.content.PowerNodeBlockEntity;
import java.util.Map;
import java.util.WeakHashMap;

/** One protection policy per real AE grid. Only load estimates are cached, never spendable power. */
public final class PowerNetworkPolicy {
    private static final Map<IGrid,State> STATES=new WeakHashMap<>();
    private static final class State {
        long tick=Long.MIN_VALUE;
        double exportAverage,exports,reserve,work;
        boolean recovering,dirty;
    }
    public record Maintenance(double credit,double supplied,double fromDisk) {}
    public record Withdrawal(double fe,double ae) { public double total(){return fe+ae;} }
    private PowerNetworkPolicy(){}
    private static State state(IGrid grid,long tick){
        var state=STATES.computeIfAbsent(grid,g->new State());
        if(state.tick!=tick){
            if(state.tick!=Long.MIN_VALUE&&tick>state.tick)
                state.exportAverage=(state.exportAverage*.975+state.exports/40)*Math.pow(.975,Math.max(0,tick-state.tick-1));
            state.exports=0;state.tick=tick;
            state.dirty=true;
        }
        if(state.dirty){
            state.dirty=false;
            var energy=grid.getEnergyService();
            state.work=Math.max(0,energy.getAvgPowerUsage()-state.exportAverage);
            double automatic=PowerEnergy.smartReserve(energy.getIdlePowerUsage(),state.work),configured=0;
            boolean explicit=false;
            for(var node:grid.getMachines(PowerNodeBlockEntity.class))if(node.enabled&&!node.input()){
                configured=Math.max(configured,node.smartReserve?automatic:node.reserve);explicit=true;
            }
            state.reserve=explicit?configured:automatic;
        }
        return state;
    }
    public static double reserve(IGrid grid,long tick){return grid==null?0:state(grid,tick).reserve;}
    public static double work(IGrid grid,long tick){return grid==null?0:state(grid,tick).work;}
    public static void invalidate(IGrid grid){if(grid!=null){var s=STATES.get(grid);if(s!=null)s.dirty=true;}}
    public static void recordExport(IGrid grid,long tick,double ae){if(grid!=null&&ae>0)state(grid,tick).exports+=ae;}
    private static double recoveryTarget(State s,IGrid grid){
        double high=s.reserve*1.25;
        double available=PowerEnergy.availableAe(grid,high);
        if(available<s.reserve)s.recovering=true;
        if(available>=high||s.reserve==0)s.recovering=false;
        return s.recovering?high:s.reserve;
    }
    /** Low threshold starts recovery; a 25% higher threshold stops it. Credit survives partial rejection. */
    public static Maintenance maintain(IGrid grid,long tick,double credit,double capacity,int budget,boolean convert,IActionSource source){
        if(grid==null||!convert||budget<=0)return new Maintenance(credit,0,0);
        var s=state(grid,tick);double target=recoveryTarget(s,grid);
        if(!s.recovering)return new Maintenance(credit,0,0);
        double wanted=Math.min(budget,Math.max(0,target-PowerEnergy.availableAe(grid,target))*PowerEnergy.ratio());
        // Query native headroom before withdrawing FE. This also handles networks smaller than the reserve.
        wanted=PowerEnergy.injectFe(grid,wanted,true);
        long disk=PowerEnergy.disk(grid,(long)Math.min(Math.max(0,capacity-credit),Math.ceil(Math.max(0,wanted-credit))),false,false,source);
        credit+=disk;
        double actual=PowerEnergy.injectFe(grid,Math.min(wanted,credit),false);
        recoveryTarget(s,grid);
        return new Maintenance(Math.max(0,credit-actual),actual,disk);
    }
    /** Preserve a disk-backed operating reserve when native cells cannot hold the entire reserve. */
    public static long diskAvailable(IGrid grid,long tick,int request,IActionSource source){
        if(grid==null||request<=0)return 0;
        var s=state(grid,tick);double target=recoveryTarget(s,grid);
        long floor=(long)Math.ceil(Math.max(0,target-PowerEnergy.availableAe(grid,target))*PowerEnergy.ratio());
        long query=floor>Long.MAX_VALUE-request?Long.MAX_VALUE:floor+request;
        return Math.min(request,Math.max(0,PowerEnergy.disk(grid,query,false,true,source)-floor));
    }
    public static double available(IGrid grid,long tick,int request,int mode,boolean convert,IActionSource source){
        if(grid==null||request<=0)return 0;
        double disk=mode!=0?diskAvailable(grid,tick,request,source):0;
        var s=state(grid,tick);recoveryTarget(s,grid);
        return disk+(mode!=1&&convert&&!s.recovering?PowerEnergy.aeSurplus(grid,s.reserve,(request-disk)/PowerEnergy.ratio())*PowerEnergy.ratio():0);
    }
    public static Withdrawal withdraw(IGrid grid,long tick,int request,int mode,boolean convert,IActionSource source){
        if(grid==null||request<=0)return new Withdrawal(0,0);
        double fe=mode!=0?PowerEnergy.disk(grid,diskAvailable(grid,tick,request,source),false,false,source):0,ae=0;
        var s=state(grid,tick);recoveryTarget(s,grid);
        if(mode!=1&&convert&&!s.recovering&&fe<request){
            double want=PowerEnergy.aeSurplus(grid,s.reserve,(request-fe)/PowerEnergy.ratio());
            ae=grid.getEnergyService().extractAEPower(want,Actionable.MODULATE,PowerMultiplier.ONE)*PowerEnergy.ratio();
            recordExport(grid,tick,ae/PowerEnergy.ratio());
        }
        return new Withdrawal(fe,ae);
    }
    public static boolean protecting(IGrid grid,long tick){
        if(grid==null)return false;var s=state(grid,tick);recoveryTarget(s,grid);return s.recovering;
    }
    /** Input flush shares one budget: disk first, then all unaccepted remainder to native AE storage. */
    public static Maintenance storeInput(IGrid grid,double credit,int budget,boolean convert,IActionSource source){
        long inserted=PowerEnergy.disk(grid,(long)Math.min(budget,Math.floor(credit)),true,false,source);
        credit-=inserted;
        double ae=convert?PowerEnergy.injectFe(grid,Math.min(Math.max(0,budget-inserted),credit),false):0;
        return new Maintenance(Math.max(0,credit-ae),inserted+ae,0);
    }
}
