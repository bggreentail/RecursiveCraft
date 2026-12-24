package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** Shared item/fluid withdrawals: closed buckets roll back intact, opened ones preserve every mB. */
final class MachineInputResources {
    private MachineInputResources() { }
    static long available(
            IGrid grid, CraftResource resource, long requested, ServerPlayer player) {
        AEKey directKey = AeStorageAccess.key(resource, player.registryAccess());
        long direct = directKey == null ? 0
                : AeStorageAccess.extract(grid, directKey, requested, true, player);
        if (direct >= requested) return requested;
        Item bucket = AeStorageAccess.filledBucket(resource);
        if (bucket == Items.AIR) return direct;
        long containers = AeStorageAccess.extract(grid, AEItemKey.of(bucket.getDefaultInstance()),
                requested / 1_000L + (requested % 1_000L == 0 ? 0 : 1), true, player);
        return Math.min(requested, safeAdd(direct, safeMultiply(containers, 1_000L)));
    }

    static FluidContainerPlan containerPlan(
            IGrid grid, CraftResource resource, long requested, ServerPlayer player) {
        AEKey key=AeStorageAccess.key(resource,player.registryAccess());
        long direct=key==null?0:AeStorageAccess.extract(grid,key,requested,true,player);
        Item bucket=AeStorageAccess.filledBucket(resource);
        long needed=(requested-direct)/1000+((requested-direct)%1000==0?0:1);
        long stored=bucket==Items.AIR?0:AeStorageAccess.extract(grid,AEItemKey.of(bucket.getDefaultInstance()),needed,true,player);
        return FluidContainerPlan.prepare(requested,direct,stored);
    }

    static long containerCount(IGrid grid, CraftResource resource, long requested, ServerPlayer player) {
        var plan=containerPlan(grid,resource,requested,player);
        return plan==null?0:plan.buckets();
    }

    static Withdrawal withdraw(
            IGrid grid, CraftResource resource, long requested, ServerPlayer player) {
        var plan=containerPlan(grid,resource,requested,player);
        Map<AEKey,Long> extracted=new LinkedHashMap<>();
        if(plan==null)return new Withdrawal(false,extracted,0,null,0);
        AEKey directKey=AeStorageAccess.key(resource,player.registryAccess());
        if(plan.direct()>0) {
            long taken=AeStorageAccess.extract(grid,directKey,plan.direct(),false,player);
            if(taken>0)extracted.put(directKey,taken);
            if(taken!=plan.direct())return new Withdrawal(false,extracted,0,null,0);
        }
        if(plan.buckets()>0) {
            AEItemKey bucketKey=AEItemKey.of(AeStorageAccess.filledBucket(resource).getDefaultInstance());
            long taken=AeStorageAccess.extract(grid,bucketKey,plan.buckets(),false,player);
            if(taken>0)extracted.put(bucketKey,taken);
            if(taken!=plan.buckets())return new Withdrawal(false,extracted,0,null,0);
        }
        return new Withdrawal(true,Map.copyOf(extracted),plan.buckets(),directKey,plan.remainder());
    }

    static void returnContainerRemainder(ServerPlayer player,IGrid grid,
            net.minecraft.core.GlobalPos anchor,Withdrawal withdrawal) {
        MachineRefunds.giveBack(player,grid,anchor,AEItemKey.of(Items.BUCKET.getDefaultInstance()),withdrawal.containers());
        MachineRefunds.bucketRemainder(player,grid,anchor,withdrawal.fluidKey(),withdrawal.remainder());
    }

    static void rollbackWithdrawals(
            IGrid grid, ServerPlayer player, net.minecraft.core.GlobalPos anchor, List<Withdrawal> values) {
        values.forEach(value -> rollbackWithdrawal(grid, player, anchor, value));
    }

    static void rollbackWithdrawal(
            IGrid grid, ServerPlayer player, net.minecraft.core.GlobalPos anchor, Withdrawal value) {
        value.extracted().forEach((key,amount) -> {
            if(key instanceof appeng.api.stacks.AEFluidKey)MachineRefunds.bucketRemainder(player,grid,anchor,key,amount);
            else MachineRefunds.giveBack(player,grid,anchor,key,amount);
        });
    }

    private static long safeMultiply(long left, long right) {
        if (left <= 0 || right <= 0) return 0;
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    private static long safeAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    record Withdrawal(boolean success,Map<AEKey,Long> extracted,long containers,AEKey fluidKey,long remainder) { }
}
