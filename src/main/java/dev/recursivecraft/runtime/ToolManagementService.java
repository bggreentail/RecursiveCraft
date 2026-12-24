package dev.recursivecraft.runtime;

import dev.recursivecraft.content.*;
import dev.recursivecraft.network.TerminalFeaturePayloads;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** All moves are validated on the server before any slot is changed. */
public final class ToolManagementService {
    private ToolManagementService() {}
    public static NetworkLinkerAccess.Handle handle(ServerPlayer player,String id) {
        var opened=NetworkLinkerAccess.first(player);
        var all=new ArrayList<NetworkLinkerAccess.Handle>();if(opened!=null)all.add(opened);all.addAll(NetworkLinkerAccess.all(player));
        for(var h:all)if(h.stack().is(ModContent.NETWORK_LINKER.get()) && NetworkLinkerUpgradeData.load(h.stack()).has(NetworkLinkerUpgradeData.Upgrade.TOOLS)
                && (id.isEmpty() || ToolManagementData.load(h.stack(),player.registryAccess()).id.toString().equals(id)))return h;
        return null;
    }
    public static void request(ServerPlayer p,String action,String value,int number) {
        String[] parts=value.split("\\|",-1);String host=parts.length>0?parts[0]:"";
        var h=handle(p,host);if(h==null){p.displayClientMessage(Component.literal("请携带已安装工具管理升级的终端"),true);return;}
        var d=ToolManagementData.load(h.stack(),p.registryAccess());
        ToolManagementData.Entry e=null;
        if(parts.length>1&&!action.startsWith("silk_"))try{e=d.find(UUID.fromString(parts[1]));}catch(IllegalArgumentException ignored){return;}
        boolean menu=p.containerMenu instanceof appeng.menu.me.common.MEStorageMenu;
        boolean changed=false;String error="";
        switch(action) {
            case "open", "wheel" -> { }
            case "auto" -> {if(!menu)return;d.auto=!d.auto;changed=true;}
            case "protect" -> {if(!menu)return;d.protect=!d.protect;changed=true;}
            case "combat" -> {if(!menu)return;d.combat=(d.combat+1)%3;changed=true;}
            case "mining" -> {if(!menu)return;d.mining=(d.mining+1)%5;changed=true;}
            case "combat_lock" -> {if(!menu)return;d.combatLock=!d.combatLock;changed=true;}
            case "durability" -> {if(!menu)return;d.durabilityPercent=Math.clamp(number,1,99);changed=true;}
            case "combat_order" -> {if(!menu)return;d.combatOrder=ToolPriorities.decode(number,3);d.combat=d.combatOrder[0];changed=true;}
            case "mining_order" -> {if(!menu)return;d.miningOrder=ToolPriorities.decodeMining(number);d.mining=d.miningOrder[0];changed=true;}
            case "silk_add" -> {
                if(!menu)return;
                var source=number==-1?p.containerMenu.getCarried():ItemStack.EMPTY;
                var id=!source.isEmpty()?net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(source.getItem()):parts.length>1?net.minecraft.resources.ResourceLocation.tryParse(parts[1]):null;
                if(id==null||!net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id)
                        ||!(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id) instanceof net.minecraft.world.item.BlockItem))error="请标记需要精准采集的方块物品";
                else if(!d.silkOnly.contains(id.toString())&&d.silkOnly.size()<128){d.silkOnly.add(id.toString());changed=true;}
            }
            case "silk_remove" -> {if(!menu)return;if(parts.length>1)changed=d.silkOnly.remove(parts[1]);}
            case "mark" -> {if(!menu||e==null)return;e.marked=!e.marked;changed=true;}
            case "insert_default", "insert_extra" -> {
                if(!menu)return;
                ItemStack source=number==-1?p.containerMenu.getCarried():number>=0&&number<36?p.getInventory().getItem(number):ItemStack.EMPTY;
                boolean defaults=false; // Legacy action remains an alias for the unified store.
                if(source.isEmpty() || source.is(ModContent.NETWORK_LINKER.get()) || source.is(ModContent.TOOL_BAG.get()) || source.is(ModContent.TOOL_BAG_SHELL.get()))error="终端和工具包不能存入工具槽";
                else if(!ToolManagementData.loan(source).isEmpty())error="请通过原归还位放回已借出的工具";
                else if(d.entries.size()>=ToolManagementData.MAX_ENTRIES)error="工具存储已满（512 件）";
                else {d.add(source.copyWithCount(1),defaults,false);source.shrink(1);changed=true;}
            }
            case "extract", "take_cursor" -> {
                if(!menu || e==null)return;
                if(e.borrowed())error="工具已取出，请右键原槽位归还";
                else if(action.equals("take_cursor")) {
                    if(!p.containerMenu.getCarried().isEmpty())error="请先放下鼠标上的物品";
                    else{p.containerMenu.setCarried(e.stack);d.entries.remove(e);changed=true;}
                } else {int free=freeSlot(p,-1);if(free<0)error="背包已满，未取出";else{p.getInventory().setItem(free,e.stack);d.entries.remove(e);changed=true;}}
            }
            case "return" -> {
                if(!menu||e==null||!e.borrowed())return;error=putBack(p,d,e);changed=error.isEmpty();
            }
            case "wheel_take", "wheel_return" -> {
                if(e==null||!e.marked)return;
                if(number!=d.revision)error="工具状态已变化，请重新打开圆环";
                else if(action.equals("wheel_take")&&!e.borrowed()) {error=take(p,d,e);changed=error.isEmpty();}
                else if(action.equals("wheel_return")&&e.borrowed()){error=putBack(p,d,e);changed=error.isEmpty();}
            }
            default -> {return;}
        }
        if(changed)d.revision++;
        if(changed||!h.stack().getOrDefault(DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag().contains(ToolManagementData.ROOT)) {
            d.save(h.stack(),p.registryAccess());h.changed();p.getInventory().setChanged();p.containerMenu.broadcastChanges();
        }
        if(!error.isEmpty())p.displayClientMessage(Component.literal(error),true);
        var state=d.write(p.registryAccess());state.putBoolean("wheel",action.equals("wheel"));
        PacketDistributor.sendToPlayer(p,new TerminalFeaturePayloads.Reply("tools",state));
    }
    public static int freeSlot(ServerPlayer p,int excluded){for(int i=0;i<36;i++)if(i!=excluded&&p.getInventory().getItem(i).isEmpty())return i;return -1;}
    public static int locate(ServerPlayer p,String token){for(int i=0;i<p.getInventory().getContainerSize();i++)if(token.equals(ToolManagementData.loan(p.getInventory().getItem(i))))return i;return -1;}
    public static String take(ServerPlayer p,ToolManagementData d,ToolManagementData.Entry e) {
        return ToolLoanTransfers.take(p.getInventory(),p.getInventory().selected,36,d,e);
    }
    public static String putBack(ServerPlayer p,ToolManagementData d,ToolManagementData.Entry e) {
        return ToolLoanTransfers.putBack(p.getInventory(),d,e);
    }
}
