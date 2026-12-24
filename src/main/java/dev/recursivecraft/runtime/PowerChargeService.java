package dev.recursivecraft.runtime;

import appeng.api.networking.security.IActionSource;
import appeng.integration.modules.curios.CuriosIntegration;
import dev.recursivecraft.content.*;
import dev.recursivecraft.integration.ae2.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.energy.IEnergyStorage;

public final class PowerChargeService {
    private interface Receiver { double receive(double amount,boolean simulate); default boolean nativeAe(){return false;} }
    private record Target(net.minecraft.server.level.ServerLevel level,BlockPos pos,BlockCapabilityCache<IEnergyStorage,Direction> cache){}
    private static final Map<ServerPlayer,List<Target>> TARGETS=new WeakHashMap<>();
    private static final Map<ServerPlayer,Integer> CURSORS=new WeakHashMap<>();
    private PowerChargeService(){}
    public static boolean within(double x,double y,double z){return x*x+y*y+z*z<=64;}
    public static void tick(ServerPlayer player){
        var preferred=NetworkLinkerAccess.first(player);
        var handle=preferred!=null&&NetworkLinkerUpgradeRuntime.get(player,preferred.stack()).has(NetworkLinkerUpgradeData.Upgrade.POWER)?preferred:
                NetworkLinkerAccess.all(player).stream().filter(h->NetworkLinkerUpgradeRuntime.get(player,h.stack()).has(NetworkLinkerUpgradeData.Upgrade.POWER)).findFirst().orElse(null);
        if(handle==null){TARGETS.remove(player);return;}
        var data=NetworkLinkerUpgradeRuntime.get(player,handle.stack());var settings=data.power();
        var network=MachineNetworkCache.resolve(player.server,handle.stack()).orElse(null);
        if(network==null||!AeNetworkLink.canAccess(player,network.grid()))return;
        List<Receiver> receivers=new ArrayList<>();Set<ItemStack> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        if(settings.inventory)for(var stack:player.getInventory().items)add(stack,seen,receivers);
        if(settings.armor)for(var stack:player.getInventory().armor)add(stack,seen,receivers);
        if(settings.offhand)for(var stack:player.getInventory().offhand)add(stack,seen,receivers);
        if(settings.curios){var items=player.getCapability(CuriosIntegration.ITEM_HANDLER);if(items!=null)for(int i=0;i<items.getSlots();i++)add(items.getStackInSlot(i),seen,receivers);}
        if(settings.nearby){
            if(!TARGETS.containsKey(player)||TARGETS.get(player).stream().anyMatch(t->t.level()!=player.serverLevel())||(player.tickCount+player.getId())%20==0)TARGETS.put(player,scan(player));
            for(var target:TARGETS.get(player)){
                if(target.level()!=player.serverLevel()||!player.serverLevel().hasChunkAt(target.pos())||!within(target.pos().getX()+.5-player.getX(),target.pos().getY()+.5-player.getY(),target.pos().getZ()+.5-player.getZ()))continue;
                var receiver=target.cache().getCapability();if(receiver!=null)receivers.add(fe(receiver));
            }
        }else TARGETS.remove(player);
        int cursor=CURSORS.getOrDefault(player,0);double budget=settings.speed,before=settings.credit;
        var source=IActionSource.ofPlayer(player);long now=player.server.getTickCount();
        var maintenance=PowerNetworkPolicy.maintain(network.grid(),now,settings.credit,Integer.MAX_VALUE,
                settings.unlimited?Integer.MAX_VALUE:settings.speed,settings.convert,source);
        settings.credit=maintenance.credit();if(!settings.unlimited)budget=Math.max(0,budget-maintenance.supplied());
        for(int i=0;i<receivers.size()&&(settings.unlimited||budget>0);i++){
            var receiver=receivers.get(Math.floorMod(cursor+i,receivers.size()));
            if(receiver.nativeAe()&&!settings.convert&&settings.mode==1)continue;
            double offer=settings.unlimited?Integer.MAX_VALUE:budget;
            double wanted=Math.clamp(receiver.receive(offer,true),0,offer);if(wanted==0||!Double.isFinite(wanted))continue;
            int sourceMode=receiver.nativeAe()&&!settings.convert?0:settings.mode;
            if(settings.credit<wanted)settings.credit+=PowerNetworkPolicy.withdraw(network.grid(),now,(int)Math.min(Integer.MAX_VALUE,Math.ceil(wanted-settings.credit)),sourceMode,settings.convert||receiver.nativeAe(),source).total();
            double offered=Math.min(wanted,settings.credit),actual=receiver.receive(offered,false);if(!Double.isFinite(actual))actual=0;actual=Math.clamp(actual,0,offered);
            settings.credit=Math.max(0,settings.credit-actual);if(!settings.unlimited)budget-=actual;
        }
        CURSORS.put(player,cursor+1);
        // Normal exact transfers leave zero credit and do not churn held-item NBT every tick.
        if(settings.credit!=before)NetworkLinkerUpgradeRuntime.save(player,handle,data);
    }
    private static Receiver fe(IEnergyStorage storage){return (amount,simulate)->storage.canReceive()?storage.receiveEnergy((int)Math.floor(Math.max(0,amount)),simulate):0;}
    private static void add(ItemStack stack,Set<ItemStack> seen,List<Receiver> receivers){
        if(stack.isEmpty()||stack.getItem() instanceof NetworkLinkerItem||!seen.add(stack))return;
        var e=stack.getCapability(Capabilities.EnergyStorage.ITEM);
        if(e!=null&&e.canReceive())receivers.add(fe(e));
        else if(stack.getItem() instanceof appeng.api.implementations.items.IAEItemPowerStorage ae){
            receivers.add(new Receiver(){public boolean nativeAe(){return true;}public double receive(double amount,boolean simulate){
                if(!ae.getPowerFlow(stack).isAllowInsertion())return 0;double offered=Math.min(Math.max(0,amount)/PowerEnergy.ratio(),ae.getChargeRate(stack));
                return (offered-ae.injectAEPower(stack,offered,simulate?appeng.api.config.Actionable.SIMULATE:appeng.api.config.Actionable.MODULATE))*PowerEnergy.ratio();}});
        }
    }
    private static List<Target> scan(ServerPlayer player){
        var level=player.serverLevel();var center=player.blockPosition();var result=new ArrayList<Target>();
        for(int x=(center.getX()-8)>>4;x<=(center.getX()+8)>>4;x++)for(int z=(center.getZ()-8)>>4;z<=(center.getZ()+8)>>4;z++){
            var chunk=level.getChunkSource().getChunkNow(x,z);if(chunk==null)continue;
            for(var be:chunk.getBlockEntities().values()){
                if(be.isRemoved()||be instanceof PowerNodeBlockEntity||!within(be.getBlockPos().getX()+.5-player.getX(),be.getBlockPos().getY()+.5-player.getY(),be.getBlockPos().getZ()+.5-player.getZ()))continue;
                for(Direction side:Direction.values()){
                    var receiver=level.getCapability(Capabilities.EnergyStorage.BLOCK,be.getBlockPos(),side);
                    if(receiver!=null&&receiver.canReceive()){
                        var cache=BlockCapabilityCache.create(Capabilities.EnergyStorage.BLOCK,level,be.getBlockPos(),side,()->!be.isRemoved(),()->{});
                        result.add(new Target(level,be.getBlockPos().immutable(),cache));break;
                    }
                }
            }
        }
        result.sort(Comparator.comparingLong(t->t.pos().asLong()));return result;
    }
}
