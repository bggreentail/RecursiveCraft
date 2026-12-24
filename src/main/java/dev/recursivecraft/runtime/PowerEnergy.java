package dev.recursivecraft.runtime;

import appeng.api.config.*;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** Optional AppliedFlux integration uses its real FE key, never items or fabricated energy. */
public final class PowerEnergy {
    private PowerEnergy() {}
    public static AEKey feKey() {
        return dev.recursivecraft.integration.ae2.AeFeFuelBridge.key();
    }
    public static double ratio(){return PowerUnit.AE.convertTo(PowerUnit.FE,1);}
    /** One second of operating energy, including configured idle drain and recent native work. */
    public static double smartReserve(double idle,double recent){
        idle=Double.isFinite(idle)?Math.max(0,idle)*Math.max(0,PowerMultiplier.CONFIG.multiplier):0;
        recent=Double.isFinite(recent)?Math.max(0,recent):0;
        return Math.ceil(Math.max(idle,recent)*20);
    }
    /** AE's stored-power meter is an estimate. Simulation observes the providers' real available energy. */
    public static double aeSurplus(IGrid grid,double reserve){
        return aeSurplus(grid,reserve,Integer.MAX_VALUE/ratio());
    }
    public static double availableAe(IGrid grid,double requested){
        if(grid==null||!Double.isFinite(requested)||requested<=0)return 0;
        return Math.clamp(grid.getEnergyService().extractAEPower(requested,Actionable.SIMULATE,PowerMultiplier.ONE),0,requested);
    }
    public static double aeSurplus(IGrid grid,double reserve,double requested){
        reserve=Math.max(0,reserve);requested=Math.max(0,requested);
        return Math.min(requested,Math.max(0,availableAe(grid,reserve+requested)-reserve));
    }
    /** Returns FE-equivalent actually accepted; AE2 routes it to native storage providers. */
    public static double injectFe(IGrid grid,double offered,boolean simulate){
        if(grid==null||!Double.isFinite(offered)||offered<=0)return 0;
        double ae=offered/ratio();
        return Math.clamp(ae-grid.getEnergyService().injectPower(ae,simulate?Actionable.SIMULATE:Actionable.MODULATE),0,ae)*ratio();
    }
    public static long disk(IGrid grid,long amount,boolean insert,boolean simulate,IActionSource source){
        AEKey key=feKey();if(grid==null||key==null||amount<=0)return 0;
        var storage=grid.getStorageService().getInventory();var mode=simulate?Actionable.SIMULATE:Actionable.MODULATE;
        return insert?storage.insert(key,amount,mode,source):storage.extract(key,amount,mode,source);
    }
    public static boolean hasDisk(IGrid grid,IActionSource source){
        return disk(grid,1,true,true,source)>0||disk(grid,1,false,true,source)>0;
    }
    /** Mode 0=AE, 1=FE, 2=FE first; conversion is required for an AE source to power FE receivers. */
    public static double withdraw(IGrid grid,int requested,int mode,boolean convert,double reserve,IActionSource source){
        if(grid==null||requested<=0)return 0;double got=0;
        if(mode!=0)got=disk(grid,requested,false,false,source);
        if(convert&&mode!=1&&got<requested){
            double ratio=ratio();if(!Double.isFinite(ratio)||ratio<=0)return got;
            // Stored power is an estimate; the real extraction result is the accounting authority.
            double want=aeSurplus(grid,reserve,(requested-got)/ratio);
            if(want>0)got+=grid.getEnergyService().extractAEPower(want,Actionable.MODULATE,PowerMultiplier.ONE)*ratio;
        }
        return got;
    }
    /** Terminal supports both source types directly; its native API expresses the operating cost in AE. */
    public static double terminal(IGrid grid,double amount,dev.recursivecraft.content.PowerSettings settings,Actionable action,IActionSource source){
        if(grid==null||!Double.isFinite(amount)||amount<=0)return 0;double ratio=ratio(),required=amount*ratio;
        if(!Double.isFinite(required)||ratio<=0)return 0;
        int sourceMode=settings.mode;
        if(action==Actionable.SIMULATE){double available=settings.credit;
            if(sourceMode>0)available+=disk(grid,(long)Math.ceil(Math.max(0,required-available)),false,true,source);
            if(sourceMode==0||sourceMode==2&&settings.convert)available+=grid.getEnergyService().extractAEPower(Math.max(0,required-available)/ratio,Actionable.SIMULATE,PowerMultiplier.ONE)*ratio;
            return Math.min(amount,available/ratio);
        }
        if(settings.credit<required)settings.credit+=withdraw(grid,(int)Math.min(Integer.MAX_VALUE,Math.ceil(required-settings.credit)),sourceMode,sourceMode==0||settings.convert,0,source);
        double paid=Math.min(required,settings.credit);settings.credit=Math.max(0,settings.credit-paid);return paid/ratio;
    }
    /** A receiver can refuse part of a simulated offer. Only its actual return value spends credit. */
    public static int deliver(IEnergyStorage receiver,int budget,double credit){
        int offer=Math.min(Math.max(0,budget),(int)Math.min(Integer.MAX_VALUE,Math.floor(Math.max(0,credit))));
        if(offer==0||receiver==null||!receiver.canReceive())return 0;
        return Math.clamp(receiver.receiveEnergy(offer,false),0,offer);
    }
}
