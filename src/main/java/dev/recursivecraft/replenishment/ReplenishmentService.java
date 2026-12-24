package dev.recursivecraft.replenishment;

import appeng.api.networking.IGrid;
import appeng.api.storage.IStorageProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.StorageHelper;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.runtime.*;
import dev.recursivecraft.data.CraftlineSavedData;
import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import dev.recursivecraft.replenishment.ReplenishmentSavedData.Rule;

/** Network stock targets use the existing paid, durable crafting order lifecycle. */
public final class ReplenishmentService {
    private static final Map<MinecraftServer,ReplenishmentJournal> JOURNALS=new WeakHashMap<>();
    private static final Map<ServerPlayer,Long> ACTIONS=new WeakHashMap<>(), SNAPSHOTS=new WeakHashMap<>();
    private static MinecraftServer cellServer, ticketServer;
    private static int cellTick=-1, cursor;
    private static ReplenishmentCrafting.Ticket ticket;
    private static UUID ticketOwner;
    private record NativeCell(appeng.me.cells.BasicCellInventory cell,appeng.api.storage.MEStorage endpoint,net.minecraft.world.level.block.entity.BlockEntity owner) {}
    private static final Map<IGrid,List<NativeCell>> CELLS=new IdentityHashMap<>();
    private ReplenishmentService() {}
    public static void resetJournal(MinecraftServer server){JOURNALS.remove(server);}
    public static int capacity(){return ReplenishmentDemand.RULE_CAPACITY;}
    public record Context(NetworkLinkerAccess.Handle terminal,AeNetworkLink.ResolvedNetwork network,UUID id) {}
    public static Context context(ServerPlayer player) {
        var handle=NetworkLinkerAccess.first(player);
        if(handle==null || !NetworkLinkerUpgradeRuntime.get(player,handle.stack()).has(NetworkLinkerUpgradeData.Upgrade.REPLENISHMENT))return null;
        var network=AeNetworkLink.resolve(player.server,handle.stack()).orElse(null);
        if(network==null || !AeNetworkLink.canAccess(player,network.grid()))return null;
        var id=networkId(player.server,network);return id==null?null:new Context(handle,network,id);
    }
    private static UUID networkId(MinecraftServer server,AeNetworkLink.ResolvedNetwork network) {
        var data=ReplenishmentSavedData.get(server);
        for(var n:data.networks) {
            if(AeNetworkLink.same(n.anchor(),network.anchor()))return n.id();
            var live=MachineNetworkCache.resolve(server,n.anchor()).orElse(null);
            if(live!=null && live.grid()==network.grid())return n.id();
        }
        if(data.networks.size()>=1024)return null;
        var id=UUID.randomUUID();data.networks.add(new ReplenishmentSavedData.Network(id,network.anchor()));data.setDirty();return id;
    }
    public static AeNetworkLink.ResolvedNetwork availableNetwork(ServerPlayer player,UUID id) {
        for(var handle:NetworkLinkerAccess.all(player))if(NetworkLinkerUpgradeRuntime.get(player,handle.stack()).has(NetworkLinkerUpgradeData.Upgrade.REPLENISHMENT)) {
            var live=AeNetworkLink.resolve(player.server,handle.stack()).orElse(null);
            if(live!=null && AeNetworkLink.canAccess(player,live.grid()) && id.equals(networkId(player.server,live)))return live;
        }
        return null;
    }
    public static void action(ServerPlayer player,CompoundTag intent) {
        long now=player.server.overworld().getGameTime(),receipt=intent.getLong("receipt");String action=intent.getString("action");
        if(action.equals("snapshot")) {if(now-SNAPSHOTS.getOrDefault(player,-100L)<10)return;SNAPSHOTS.put(player,now);}
        else if(action.equals("open")) { /* Read-only entry must not suppress a row edit in this tick. */ }
        else {if(ACTIONS.getOrDefault(player,-1L)==now){
            if(receipt>0){var retry=new CompoundTag();retry.putLong("receipt",receipt);retry.putBoolean("retry",true);reply(player,retry);}return;
        }ACTIONS.put(player,now);}
        var ctx=context(player);
        if(ctx==null){var denied=new CompoundTag();denied.putInt("capacity",capacity());denied.putBoolean("frozen",true);denied.putBoolean("unavailable",true);denied.putLong("receipt",receipt);reply(player,denied);return;}
        if(intent.hasUUID("network") && !intent.getUUID("network").equals(ctx.id())){send(player,ctx,"来源网络已变化，未提交",receipt);return;}
        var data=ReplenishmentSavedData.get(player.server);
        if(action.equals("open")) {
            if(player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu menu)
                menu.getConfigManager().putSetting(appeng.api.config.Settings.VIEW_MODE,appeng.api.config.ViewItems.ALL);
            send(player,ctx,"",receipt);return;
        }
        if(action.equals("snapshot")){send(player,ctx,"",receipt);return;}
        if(data.frozen.contains(player.getUUID())){send(player,ctx,"待核对：请由管理员核对旧转移日志",receipt);return;}
        if(action.equals("supply_save")||action.equals("supply_cancel")){send(player,ctx,SupplyService.action(player,ctx,intent),receipt);return;}
        Rule r=null;
        if(intent.hasUUID("rule"))r=data.forNetwork(player.getUUID(),ctx.id()).stream().filter(v->v.id.equals(intent.getUUID("rule"))).findFirst().orElse(null);
        if(intent.hasUUID("rule") && r==null){send(player,ctx,"目标已变化，请刷新",receipt);return;}
        if(r!=null && (r.retiring || r.demand.once || intent.getLong("revision")!=r.demand.revision)){send(player,ctx,"配置已变化，请刷新后重试",receipt);return;}
        if(action.equals("save") || action.equals("plan")) {
            var sample=ItemStack.parseOptional(player.registryAccess(),intent.getCompound("sample"));
            if(sample.isEmpty() || sample.save(player.registryAccess()).toString().length()>8192)return;
            if(!ReplenishmentCrafting.supports(sample)){send(player,ctx,"安装类虚拟升级不能作为库存补货目标",receipt);return;}
            sample=sample.copyWithCount(1);int target=intent.getInt("target"),slot=intent.getInt("slot");
            if(target<1 || target>ReplenishmentDemand.MAX_AMOUNT || slot<0 || slot>=capacity())return;
            int low=intent.contains("low",Tag.TAG_INT)?intent.getInt("low"):target;
            if(low<0||low>target){send(player,ctx,"最低水位线需为 0–目标量",receipt);return;}
            var duplicate=data.maintenance(player.getUUID(),ctx.id(),sample);
            if(duplicate!=null && duplicate!=r){send(player,ctx,"此网络已有同物品目标，请选中原目标修改",receipt);return;}
            if(r==null) {
                if(data.rules.size()>=4096){send(player,ctx,"补货账本已满",receipt);return;}
                if(data.forNetwork(player.getUUID(),ctx.id()).stream().anyMatch(v->!v.demand.once && !v.retiring && v.slot==slot)){send(player,ctx,"此栏位已有目标，请刷新",receipt);return;}
                r=new Rule();r.owner=player.getUUID();r.network=ctx.id();r.slot=slot;data.rules.add(r);
            } else if(!ItemStack.isSameItemSameComponents(r.sample,sample) && busy(player.server,r)) {
                send(player,ctx,"当前目标仍有合成或回收，结束后再更换",receipt);return;
            }
            if(!ItemStack.isSameItemSameComponents(r.sample,sample) || !r.crafting)r.recipe=null;
            r.sample=sample;r.crafting=true;r.destination=-1;r.demand.configure(low,target,intent.getBoolean("enabled"));r.retryAt=0;
        } else if(r!=null && action.equals("cancel")) {
            r.retiring=true;r.demand.enabled=false;r.demand.revision++;
        } else return; // The historical backpack request/resume actions are deliberately no longer executable.
        if(!r.demand.enabled || r.retiring)cancelOrders(player,r);
        data.setDirty();refresh(player,ctx.network(),r);
        var custom=ctx.terminal().stack().getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
        custom.putUUID("replenishment_network",ctx.id());ctx.terminal().stack().set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(custom));ctx.terminal().changed();
        if(action.equals("plan")) {
            r.recipe=null;r.demand.state="waiting_recipe";data.setDirty();
            ReplenishmentCrafting.open(player,ctx.network().anchor(),r);
        } else send(player,ctx,"",receipt);
    }
    private static void reply(ServerPlayer player,CompoundTag tag){net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new dev.recursivecraft.network.ReplenishmentPayloads.State(tag));}
    private static boolean busy(MinecraftServer server,Rule r) {
        return !CraftlineSavedData.get(server).replenishmentOrders(r.id).isEmpty() || MachineRefunds.replenishmentPending(server,r.id);
    }
    private static void cancelOrders(ServerPlayer player,Rule r) {
        for(var order:CraftlineSavedData.get(player.server).replenishmentOrders(r.id))if(!order.terminal())OrderService.cancelReplenishment(player,order.id());
    }
    private static ReplenishmentCraftingState.Demand refresh(ServerPlayer player,AeNetworkLink.ResolvedNetwork network,Rule r) {
        var orders=CraftlineSavedData.get(player.server).replenishmentOrders(r.id);
        boolean previousReturning=ReplenishmentSavedData.get(player.server).forNetwork(r.owner,r.network).stream()
                .anyMatch(previous->previous!=r && previous.retiring && ItemStack.isSameItemSameComponents(previous.sample,r.sample)
                        && busy(player.server,previous));
        r.stock=AeStorageAccess.storedAmount(network.grid(),CraftResource.item(r.sample),player.registryAccess());
        var demand=ReplenishmentCraftingState.measure(r.demand.target,r.stock,orders,
                MachineRefunds.replenishmentPendingAmount(player.server,r.id,AEItemKey.of(r.sample)),
                previousReturning || MachineRefunds.replenishmentPending(player.server,r.id));
        r.current=demand.current();r.uncovered=demand.missing();
        r.demand.craftingArmed(r.stock,demand.busy());
        if(!r.demand.enabled)r.demand.state="paused";
        else if(r.recipe==null)r.demand.state="waiting_recipe";
        else if(demand.busy())r.demand.state=orders.isEmpty()?"returning":orders.getFirst().message().isEmpty()?"crafting":orders.getFirst().message();
        else if(demand.missing()==0)r.demand.state="monitoring";
        else if(!r.demand.armed)r.demand.state="waiting_low_water";
        else if(Set.of("monitoring","waiting_low_water","crafting","order.recursivecraft.complete").contains(r.demand.state))r.demand.state="waiting_craft";
        return demand;
    }
    public static void onServerTick(ServerTickEvent.Post event) {
        var server=event.getServer();long now=server.overworld().getGameTime();if(now%20!=0)return;
        if(ticket!=null && ticketServer!=server){ReplenishmentCrafting.cancel(ticket);ticket=null;}
        var data=ReplenishmentSavedData.get(server);if(data.rules.isEmpty()&&data.supplies.isEmpty()){if(ticket!=null){ReplenishmentCrafting.cancel(ticket);ticket=null;}return;}
        // Only historical escrow recovery uses the old durable checkpoint. New crafting uses order persistence.
        var journal=JOURNALS.get(server);
        try{if(journal==null){journal=new ReplenishmentJournal(ReplenishmentJournal.path(server));JOURNALS.put(server,journal);data.frozen.addAll(journal.pending());if(!journal.pending().isEmpty())data.setDirty();}}
        catch(Exception failure){for(var r:data.rules)data.frozen.add(r.owner);data.setDirty();return;}
        if(!journal.pending().isEmpty())return;
        SupplyService.tick(server);
        var candidates=new ArrayList<Rule>();var recovery=new ArrayList<Runnable>();var owners=new HashSet<UUID>();
        for(var player:server.getPlayerList().getPlayers()) {
            if(!player.isAlive() || player.isSpectator() || data.frozen.contains(player.getUUID()))continue;
            var available=new HashMap<UUID,AeNetworkLink.ResolvedNetwork>();
            for(var handle:NetworkLinkerAccess.all(player))if(NetworkLinkerUpgradeRuntime.get(player,handle.stack()).has(NetworkLinkerUpgradeData.Upgrade.REPLENISHMENT)) {
                var anchor=AeNetworkLink.read(handle.stack()).orElse(null);if(anchor==null)continue;
                var network=MachineNetworkCache.resolve(server,anchor).orElse(null);
                if(network!=null && AeNetworkLink.canAccess(player,network.grid()))available.put(networkId(server,network),network);
            }
            for(var r:data.rules.stream().filter(v->v.owner.equals(player.getUUID())).toList()) {
                r.updated=now;var network=available.get(r.network);
                if(network==null){r.attached=false;r.demand.state="network_unavailable";cancelOrders(player,r);continue;}
                r.attached=true;
                if(!r.escrow.isEmpty()) {
                    r.demand.state="returning";
                    if(now%100==0 && checkpointSupported(player,network.grid())){owners.add(player.getUUID());recovery.add(()->refund(player,network.grid(),data,r));}
                    continue;
                }
                var demand=refresh(player,network,r);
                if(!r.crafting || r.retiring || !r.demand.enabled){cancelOrders(player,r);continue;}
                if(r.demand.armed && !demand.busy() && demand.missing()>0 && r.recipe!=null && now>=r.retryAt) candidates.add(r);
                if(ticket!=null && ticket.rule().equals(r.id)) {
                    if(ticket.revision()!=r.demand.revision || demand.busy() || demand.missing()!=ticket.count()
                            || MachineNetworkCache.resolve(server,ticket.anchor()).filter(n->n.grid()==network.grid()).isEmpty()) {
                        ReplenishmentCrafting.cancel(ticket);ticket=null;
                    } else if(ticket.result().isDone()) {
                        ReplenishmentCrafting.finish(player,ticket,r);ticket=null;r.retryAt=now+100;data.setDirty();
                        refresh(player,network,r);candidates.remove(r);
                    } else r.demand.state="planning";
                }
            }
        }
        if(ticket!=null) {
            var r=data.rules.stream().filter(v->v.id.equals(ticket.rule())).findFirst().orElse(null);
            var owner=server.getPlayerList().getPlayer(ticketOwner);
            if(r==null || !r.attached || !r.demand.enabled || r.retiring || data.frozen.contains(r.owner)
                    || owner==null || !owner.isAlive() || owner.isSpectator()){ReplenishmentCrafting.cancel(ticket);ticket=null;}
        }
        if(ticket==null && ReplenishmentCrafting.idle() && !candidates.isEmpty()) {
            var r=candidates.get(Math.floorMod(cursor++,candidates.size()));var player=server.getPlayerList().getPlayer(r.owner);
            var ctxNetwork=data.networks.stream().filter(n->n.id().equals(r.network)).map(n->MachineNetworkCache.resolve(server,n.anchor()).orElse(null)).filter(Objects::nonNull).findFirst().orElse(null);
            // Resolve through the carried terminal too when a surviving same-grid alias replaced the canonical anchor.
            if(ctxNetwork==null)for(var handle:NetworkLinkerAccess.all(player)){var live=AeNetworkLink.resolve(server,handle.stack()).orElse(null);if(live!=null && r.network.equals(networkId(server,live))){ctxNetwork=live;break;}}
            if(ctxNetwork!=null && AeNetworkLink.canAccess(player,ctxNetwork.grid())) {
                try {ticket=ReplenishmentCrafting.start(player,ctxNetwork.anchor(),r,r.uncovered);}
                catch(RuntimeException failure){r.demand.state="error.recursivecraft.order_failed";dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Restock planning could not start",failure);}
                ticketServer=server;ticketOwner=r.owner;
                if(ticket!=null)r.demand.state="planning";else r.retryAt=now+100;
            }
        }
        data.rules.removeIf(r->!r.demand.once && r.retiring && r.escrow.isEmpty() && !busy(server,r));data.setDirty();
        if(!recovery.isEmpty())try {
            journal.begin(owners);for(var operation:recovery)operation.run();data.setDirty();
            var sources=Collections.newSetFromMap(new IdentityHashMap<net.minecraft.world.level.block.entity.BlockEntity,Boolean>());
            CELLS.values().forEach(cells->cells.forEach(cell->sources.add(cell.owner())));
            ReplenishmentCheckpoint.saveAndVerify(server,data,owners,sources);journal.complete();
        }catch(Exception failure){data.frozen.addAll(owners);data.setDirty();dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Historical replenishment escrow recovery interrupted",failure);}
    }
    /** The adapter reads native persisted cells directly; foreign providers can coexist but are never extracted. */
    static boolean checkpointSupported(ServerPlayer player,IGrid grid) {
        return !nativeCells(player,grid).isEmpty();
    }
    private static List<NativeCell> nativeCells(ServerPlayer player,IGrid grid) {
        if(cellServer!=player.server || cellTick!=player.server.getTickCount()){cellServer=player.server;cellTick=cellServer.getTickCount();CELLS.clear();}
        var cached=CELLS.get(grid);if(cached!=null)return cached;
        var cells=new ArrayList<NativeCell>();var seen=Collections.newSetFromMap(new IdentityHashMap<appeng.me.cells.BasicCellInventory,Boolean>());
        for(var node:grid.getNodes())if(node.isActive() && node.getService(IStorageProvider.class)!=null) {
            var owner=node.getOwner();
            if(owner instanceof appeng.blockentity.storage.DriveBlockEntity drive) {
                if(!drive.getMainNode().isOnline())continue;
                for(int i=0;i<10;i++){var cell=drive.getOriginalCellInventory(i);var endpoint=drive.getCellInventory(i);if(endpoint!=null && cell!=null && cell.getClass()==appeng.me.cells.BasicCellInventory.class && seen.add((appeng.me.cells.BasicCellInventory)cell))cells.add(new NativeCell((appeng.me.cells.BasicCellInventory)cell,endpoint,drive));}
            } else if(owner instanceof appeng.blockentity.storage.MEChestBlockEntity chest) {
                if(!chest.getMainNode().isOnline())continue;
                var cell=chest.getOriginalCellInventory(0);var endpoint=chest.getCellInventory(0);if(endpoint!=null && cell!=null && cell.getClass()==appeng.me.cells.BasicCellInventory.class && seen.add((appeng.me.cells.BasicCellInventory)cell))cells.add(new NativeCell((appeng.me.cells.BasicCellInventory)cell,endpoint,chest));
            }
        }
        CELLS.put(grid,cells);return cells;
    }
    private static int poweredRefund(ServerPlayer player,IGrid grid,ItemStack paid) {
        int accepted=0;for(var cell:nativeCells(player,grid)){accepted+=(int)StorageHelper.poweredInsert(grid.getEnergyService(),cell.endpoint(),AEItemKey.of(paid),paid.getCount()-accepted,IActionSource.ofPlayer(player),Actionable.MODULATE);if(accepted>=paid.getCount())break;}
        if(accepted>0)grid.getStorageService().invalidateCache();return accepted;
    }
    private static void refund(ServerPlayer player,IGrid grid,ReplenishmentSavedData data,Rule r) {
        ReplenishmentTransfer.refund(r,new ReplenishmentTransfer.Stock(){
            public ItemStack extract(ItemStack sample,int maximum){throw new UnsupportedOperationException("Backpack supply disabled");}
            public int refund(ItemStack paid){return poweredRefund(player,grid,paid);}
            public boolean valid(){return AeNetworkLink.canAccess(player,grid);}
        });data.setDirty();
    }
    public static void send(ServerPlayer player,Context ctx,String notice) {send(player,ctx,notice,0L);}
    private static void send(ServerPlayer player,Context ctx,String notice,long receipt) {
        var data=ReplenishmentSavedData.get(player.server);var snapshot=new CompoundTag();snapshot.putLong("receipt",receipt);snapshot.putUUID("network",ctx.id());snapshot.putString("notice",notice);snapshot.putInt("capacity",capacity());
        snapshot.putLong("time",player.server.overworld().getGameTime());snapshot.putBoolean("frozen",data.frozen.contains(player.getUUID()));var list=new ListTag();
        for(var r:data.forNetwork(player.getUUID(),ctx.id())) {
            if(r.retiring || r.demand.once || !r.crafting)continue;
            var demand=refresh(player,ctx.network(),r);var t=new CompoundTag();t.putUUID("id",r.id);t.putLong("revision",r.demand.revision);t.putInt("slot",r.slot);t.put("sample",r.sample.save(player.registryAccess()));
            t.putInt("low",r.demand.low);t.putBoolean("armed",r.demand.armed);t.putInt("target",r.demand.target);t.putBoolean("enabled",r.demand.enabled);t.putInt("current",demand.current());t.putInt("in_flight",demand.inFlight());t.putInt("uncovered",demand.missing());
            t.putString("recipe",r.recipe==null?"":r.recipe.toString());t.putString("state",data.frozen.contains(r.owner)?"reconcile":!r.escrow.isEmpty()?"returning":r.demand.state);list.add(t);
        }
        snapshot.put("rules",list);snapshot.put("supplies",SupplyService.snapshot(player,ctx));reply(player,snapshot);
    }
}
