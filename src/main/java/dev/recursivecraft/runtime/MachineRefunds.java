package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable outbox for withdrawn resources rejected during an input transaction.
 * A full/disconnected ME network must never make a rollback delete materials. */
public final class MachineRefunds extends SavedData {
    private final List<CompoundTag> pending = new ArrayList<>();
    private int cursor;
    private long revision;
    private static MachineRefunds get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(MachineRefunds::new, MachineRefunds::load), "recursivecraft_machine_refunds");
    }
    static MachineRefunds load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new MachineRefunds();
        ListTag values = tag.getList("pending", Tag.TAG_COMPOUND);
        for (int i = 0; i < values.size(); i++) data.pending.add(values.getCompound(i).copy());
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag values = new ListTag();
        pending.forEach(value -> values.add(value.copy()));
        tag.put("pending", values);
        return tag;
    }
    static void giveBack(ServerPlayer player, IGrid grid, GlobalPos anchor, AEKey key, long amount) {
        giveBack(player,grid,anchor,key,amount,false);
    }
    static void bucketRemainder(ServerPlayer player, IGrid grid, GlobalPos anchor, AEKey key, long amount) {
        giveBack(player,grid,anchor,key,amount,true);
    }
    /** Projection returns follow the player's bound network, even if the cut dismantled its old anchor. */
    public static void projectionReturn(ServerPlayer player, net.minecraft.world.item.ItemStack stack) {
        if(stack.isEmpty())return;
        AeNetworkLink.ResolvedNetwork network=null;
        try { network=dev.recursivecraft.network.ProjectionPayloads.projectionNetwork(player)
                .filter(n->AeNetworkLink.canAccess(player,n.grid())).orElse(null); }
        catch(RuntimeException unavailable) { /* The durable queue remains available when the binding fails. */ }
        giveBack(player,network==null?null:network.grid(),network==null?GlobalPos.of(player.level().dimension(),player.blockPosition()):network.anchor(),
                appeng.api.stacks.AEItemKey.of(stack),stack.getCount(),false,true);
    }

    /** Offline owners retain their returns until they reconnect to a usable projection network. */
    public static void projectionReturn(MinecraftServer server, java.util.UUID owner, GlobalPos origin,
            net.minecraft.world.item.ItemStack stack) {
        if(stack.isEmpty())return;
        var player=server.getPlayerList().getPlayer(owner);
        if(player!=null) { projectionReturn(player,stack);return; }
        var key=appeng.api.stacks.AEItemKey.of(stack);
        if(key==null)return;
        CompoundTag entry=new CompoundTag();
        entry.putUUID("owner",owner);
        entry.putString("dimension",origin.dimension().location().toString());
        entry.putLong("position",origin.pos().asLong());
        entry.put("key",key.toTagGeneric(server.registryAccess()));
        entry.putLong("amount",stack.getCount());
        entry.putBoolean("projection",true);
        enqueueProjection(get(server),entry);
    }

    private static void enqueueProjection(MachineRefunds data, CompoundTag entry) {
        for(var old:data.pending) {
            if(old.getBoolean("projection") && old.getUUID("owner").equals(entry.getUUID("owner"))
                    &&old.getCompound("key").equals(entry.getCompound("key"))
                    &&old.getLong("amount")<=Long.MAX_VALUE-entry.getLong("amount")) {
                old.putLong("amount",old.getLong("amount")+entry.getLong("amount"));
                data.revision++;data.setDirty();return;
            }
        }
        data.pending.add(entry);data.revision++;data.setDirty();
    }

    private static void giveBack(ServerPlayer player, IGrid grid, GlobalPos anchor, AEKey key, long amount, boolean reusable) {
        giveBack(player,grid,anchor,key,amount,reusable,false);
    }
    private static void giveBack(ServerPlayer player, IGrid grid, GlobalPos anchor, AEKey key, long amount, boolean reusable, boolean projection) {
        giveBack(player, grid, anchor, key, amount, reusable, projection, null, false);
    }
    static void giveBackFromOrder(ServerPlayer player, IGrid grid, CraftOrder order, AEKey key, long amount) {
        if (key == null || amount <= 0) return;
        OrderSandbox.withNetworkAsset(grid, key, () -> {
            giveBack(player, grid, order.networkAnchor(), key, amount, false, false, order.replenishmentRule(), true);
            return null;
        });
    }
    public static boolean replenishmentPending(MinecraftServer server, java.util.UUID rule) {
        return get(server).pending.stream().anyMatch(entry -> entry.hasUUID("replenishment_rule")
                && entry.getUUID("replenishment_rule").equals(rule));
    }
    public static long replenishmentPendingAmount(MinecraftServer server, java.util.UUID rule, AEKey target) {
        long amount=0;
        for(var entry:get(server).pending)if(entry.hasUUID("replenishment_rule")
                && entry.getUUID("replenishment_rule").equals(rule)
                && target.equals(AEKey.fromTagGeneric(server.registryAccess(),entry.getCompound("key")))) {
            long next=entry.getLong("amount");amount=amount>Long.MAX_VALUE-next?Long.MAX_VALUE:amount+next;
        }
        return amount;
    }
    private static void giveBack(ServerPlayer player, IGrid grid, GlobalPos anchor, AEKey key, long amount,
                                 boolean reusable, boolean projection, java.util.UUID rule, boolean craftingReturn) {
        if (key == null || amount <= 0) return;
        long returned = 0;
        try { returned=AeStorageAccess.insert(grid,key,amount,false,player); }
        catch(RuntimeException unavailable) { /* Queue the unreturned amount. */ }
        if (craftingReturn && returned < amount) {
            try {
                returned += dev.recursivecraft.storage.MossCraftBuffer.overflow(grid, key, amount - returned, appeng.api.config.Actionable.MODULATE);
            } catch(RuntimeException unavailable) { /* Preserve the amount already returned normally. */ }
        }
        if (returned >= amount) return;
        CompoundTag entry = new CompoundTag();
        entry.putUUID("owner", player.getUUID());
        entry.putString("dimension", anchor.dimension().location().toString());
        entry.putLong("position", anchor.pos().asLong());
        entry.put("key", key.toTagGeneric(player.registryAccess()));
        entry.putLong("amount", amount - returned);
        entry.putBoolean("reusable_fluid",reusable);
        entry.putBoolean("projection",projection);
        entry.putBoolean("crafting_return",craftingReturn);
        var planner=dev.recursivecraft.content.ContainerPlannerBlockEntity.find(player.server,anchor);
        if(planner!=null&&!projection)entry.putUUID("container_planner_id",planner.identity());
        if(rule != null) entry.putUUID("replenishment_rule", rule);
        var data = get(player.server);
        if(projection) { enqueueProjection(data,entry);return; }
        if(reusable) for(var old:data.pending) {
            if(old.getBoolean("reusable_fluid") && old.getUUID("owner").equals(player.getUUID())
                    && old.getString("dimension").equals(entry.getString("dimension"))
                    && old.getLong("position")==entry.getLong("position") && old.getCompound("key").equals(entry.getCompound("key"))
                    && old.getLong("amount")<=Long.MAX_VALUE-entry.getLong("amount")) {
                old.putLong("amount",old.getLong("amount")+entry.getLong("amount"));
                data.revision++;data.setDirty();return;
            }
        }
        data.pending.add(entry);
        data.revision++;
        data.setDirty();
    }

    public static long projectionPending(ServerPlayer player) {
        return get(player.server).pending.stream().filter(e->e.getBoolean("projection")
                && e.getUUID("owner").equals(player.getUUID())).mapToLong(e->e.getLong("amount")).sum();
    }

    private static boolean belongsTo(MinecraftServer server, CompoundTag entry,IGrid grid) {
        if(!entry.getBoolean("reusable_fluid"))return false;
        var id=ResourceLocation.tryParse(entry.getString("dimension"));
        if(id==null)return false;
        var anchor=GlobalPos.of(ResourceKey.create(Registries.DIMENSION,id),net.minecraft.core.BlockPos.of(entry.getLong("position")));
        var network=AeNetworkLink.resolve(server,anchor).orElse(null);
        return network!=null && network.grid()==grid;
    }

    /** Leftovers remain usable even when this ME network has no fluid storage cell. */
    public static long extractBucketFluid(ServerPlayer player,IGrid grid,AEKey key,long amount,boolean simulate) {
        if(!(key instanceof appeng.api.stacks.AEFluidKey) || amount<=0 || !AeNetworkLink.canAccess(player,grid))return 0;
        var data=get(player.server);long total=0;
        var iterator=data.pending.iterator();
        while(iterator.hasNext() && total<amount) {
            var entry=iterator.next();
            if(!belongsTo(player.server,entry,grid) || !key.equals(AEKey.fromTagGeneric(player.registryAccess(),entry.getCompound("key"))))continue;
            long taken=Math.min(amount-total,entry.getLong("amount"));total+=taken;
            if(!simulate && taken>0) {
                if(taken==entry.getLong("amount"))iterator.remove();else entry.putLong("amount",entry.getLong("amount")-taken);
                data.revision++;data.setDirty();
            }
        }
        return total;
    }

    public record FluidSnapshot(java.util.Map<CraftResource,Long> amounts,long revision) { }
    public static FluidSnapshot bucketFluids(IGrid grid) {
        var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if(server==null || !server.isSameThread())return new FluidSnapshot(java.util.Map.of(),0);
        var data=get(server);var amounts=new java.util.LinkedHashMap<CraftResource,Long>();
        for(var entry:data.pending) {
            if(!belongsTo(server,entry,grid))continue;
            var key=AEKey.fromTagGeneric(server.registryAccess(),entry.getCompound("key"));
            if(key instanceof appeng.api.stacks.AEFluidKey fluid)
                amounts.merge(CraftResource.fluid(fluid.getFluid()),entry.getLong("amount"),(a,b)->a>Long.MAX_VALUE-b?Long.MAX_VALUE:a+b);
        }
        return new FluidSnapshot(java.util.Map.copyOf(amounts),data.revision);
    }
    static void flush(MinecraftServer server, long gameTime) {
        if (gameTime % 20 != 0) return;
        var data = get(server);
        int count = Math.min(16, data.pending.size());
        long deadline = System.nanoTime() + 1_000_000;
        for (int scanned = 0; scanned < count && !data.pending.isEmpty() && System.nanoTime() < deadline; scanned++) {
            data.cursor %= data.pending.size();
            var entry = data.pending.get(data.cursor);
            var player = server.getPlayerList().getPlayer(entry.getUUID("owner"));
            var dimension = ResourceLocation.tryParse(entry.getString("dimension"));
            var key = AEKey.fromTagGeneric(server.registryAccess(), entry.getCompound("key"));
            if (player == null || dimension == null || key == null) { data.cursor++; continue; }
            var anchor = GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                    net.minecraft.core.BlockPos.of(entry.getLong("position")));
            var network = entry.getBoolean("projection")
                    ? dev.recursivecraft.network.ProjectionPayloads.projectionNetwork(player).orElse(null)
                    : AeNetworkLink.resolve(server, anchor).orElse(null);
            if(entry.hasUUID("container_planner_id")) {
                var planner=dev.recursivecraft.content.ContainerPlannerBlockEntity.find(server,anchor);
                if(planner==null||!planner.healthy()||!planner.identity().equals(entry.getUUID("container_planner_id"))){data.cursor++;continue;}
            }
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) { data.cursor++; continue; }
            long amount = entry.getLong("amount");
            long returned = 0;
            try { returned = AeStorageAccess.insert(network.grid(), key, amount, false, player); }
            catch(RuntimeException unavailable) { /* Keep the remainder in the durable queue. */ }
            if (entry.getBoolean("crafting_return") && returned < amount) {
                try {
                    returned += dev.recursivecraft.storage.MossCraftBuffer.overflow(network.grid(), key, amount - returned, appeng.api.config.Actionable.MODULATE);
                } catch(RuntimeException unavailable) { /* Do not undo the accepted normal portion. */ }
            }
            if (returned > 0) {
                if (returned >= amount) data.pending.remove(data.cursor);
                else { entry.putLong("amount", amount - returned); data.cursor++; }
                data.revision++;data.setDirty();
            } else data.cursor++;
        }
    }
}
