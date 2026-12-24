package dev.recursivecraft.replenishment;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** New network-to-backpack supply, independently configured beneath the requester. */
public final class SupplyService {
    private SupplyService() {}
    public static String action(ServerPlayer player,ReplenishmentService.Context ctx,CompoundTag intent){
        var data=ReplenishmentSavedData.get(player.server);SupplyRule r=null;
        if(intent.hasUUID("rule"))r=data.supplies.stream().filter(v->v.owner.equals(player.getUUID())&&v.network.equals(ctx.id())&&v.id.equals(intent.getUUID("rule"))).findFirst().orElse(null);
        if(intent.hasUUID("rule")&&(r==null||r.retiring||r.revision!=intent.getLong("revision")))return "供货配置已变化，请刷新";
        if(intent.getString("action").equals("supply_cancel")){
            if(r==null)return "供货条目不存在";r.enabled=false;r.retiring=true;r.revision++;data.setDirty();return "";
        }
        var sample=ItemStack.parseOptional(player.registryAccess(),intent.getCompound("sample"));
        int target=intent.getInt("target"),slot=intent.getInt("slot"),destination=intent.getInt("destination");
        if(sample.isEmpty()||sample.save(player.registryAccess()).toString().length()>8192||slot<0||slot>=ReplenishmentDemand.RULE_CAPACITY||target<1||target>sample.getMaxStackSize()||target>64||destination < -1||destination>=36)return "供货数量或槽位无效";
        if(!dev.recursivecraft.runtime.ReplenishmentCrafting.supports(sample))return "安装类虚拟升级不能供货";
        for(var other:data.supplies)if(other!=r&&!other.retiring&&other.owner.equals(player.getUUID())&&other.network.equals(ctx.id())&&(other.slot==slot||destination>=0&&other.destination==destination))return "此供货栏位或背包槽位已有配置";
        if(r!=null&&!r.escrow.isEmpty()&&(!ItemStack.isSameItemSameComponents(r.sample,sample)||r.destination!=destination))return "供货仍有待归还物品，暂不能更换槽位或物品";
        if(r==null){if(data.supplies.size()>=4096)return "供货账本已满";r=new SupplyRule();r.owner=player.getUUID();r.network=ctx.id();r.slot=slot;data.supplies.add(r);}
        r.sample=sample.copyWithCount(1);r.target=target;r.destination=destination;r.enabled=intent.getBoolean("enabled");r.revision++;r.state=destination<0?"waiting_destination":r.enabled?"monitoring":"paused";data.setDirty();return "";
    }
    public static void tick(MinecraftServer server){
        var data=ReplenishmentSavedData.get(server);
        boolean hadRules=!data.supplies.isEmpty();
        for(var player:server.getPlayerList().getPlayers()){
            if(!player.isAlive()||player.isSpectator()||data.frozen.contains(player.getUUID()))continue;
            var networks=new HashMap<UUID,Optional<AeNetworkLink.ResolvedNetwork>>();boolean changed=false;
            for(var r:data.supplies){
                if(!r.owner.equals(player.getUUID()))continue;
                var live=networks.computeIfAbsent(r.network,id->Optional.ofNullable(ReplenishmentService.availableNetwork(player,id)));
                if(live.isEmpty()){r.state="network_unavailable";continue;}
                var grid=live.get().grid();
                var source=new ReplenishmentTransfer.Stock(){
                    public ItemStack extract(ItemStack sample,int max){int actual=(int)AeStorageAccess.extract(grid,AEItemKey.of(sample),max,false,player);return actual==0?ItemStack.EMPTY:sample.copyWithCount(actual);}
                    public int refund(ItemStack paid){return (int)AeStorageAccess.insert(grid,AEItemKey.of(paid),paid.getCount(),false,player);}
                    public boolean valid(){return AeNetworkLink.canAccess(player,grid);}
                };
                try {if(SupplyTransfer.move(r,player.getInventory().items,source)>0)changed=true;}
                catch(RuntimeException failure){data.frozen.add(r.owner);r.state="reconcile";dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Supply transfer requires reconciliation",failure);break;}
            }
            if(changed){player.getInventory().setChanged();player.containerMenu.broadcastChanges();}
        }
        data.supplies.removeIf(r->r.retiring&&r.escrow.isEmpty());if(hadRules)data.setDirty();
    }
    public static ListTag snapshot(ServerPlayer player,ReplenishmentService.Context ctx){
        var out=new ListTag();for(var r:ReplenishmentSavedData.get(player.server).supplies){
            if(!r.owner.equals(player.getUUID())||!r.network.equals(ctx.id())||r.retiring)continue;
            var t=new CompoundTag();t.putUUID("id",r.id);t.putLong("revision",r.revision);t.putInt("slot",r.slot);t.putInt("destination",r.destination);t.put("sample",r.sample.save(player.registryAccess()));t.putInt("target",r.target);t.putBoolean("enabled",r.enabled);t.putInt("current",SupplyTransfer.current(r,player.getInventory().items));t.putInt("in_flight",r.escrow.getCount());t.putString("state",r.state);out.add(t);
        }return out;
    }
}
