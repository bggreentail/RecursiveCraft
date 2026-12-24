package dev.recursivecraft.runtime;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Owned by a MachineWait: actual withdrawn stock, never another request to the ME network. */
public final class MachineSupplyBatch {
    public static final int MAX_OPERATIONS = Integer.MAX_VALUE;
    private static final int TRANSFERS_PER_PASS = 32;
    UUID bindingId;
    final String recipe;
    final List<Transfer> transfers;
    final Map<CraftResource, Long> adopted;
    final Map<CraftResource, Long> manualReturns = new LinkedHashMap<>();
    final Map<CraftResource, Long> nativeDebits = new LinkedHashMap<>();
    boolean returning;
    boolean uncertain;
    String message = "";
    long nextAttempt;
    int delay = 5;
    int cursor;

    public MachineSupplyBatch(UUID bindingId, String recipe, List<Transfer> transfers, Map<CraftResource, Long> adopted) {
        this.bindingId = bindingId;
        this.recipe = recipe;
        this.transfers = new ArrayList<>(transfers);
        this.adopted = new LinkedHashMap<>(adopted);
    }

    public static final class Transfer {
        final CraftResource resource;
        final String address;
        final int slot, slots;
        long total;
        long remaining;
        long returned;
        Transfer(CraftResource resource, String address, int slot, int slots, long amount) {
            this.resource = resource; this.address = address; this.slot = slot; this.slots = slots;
            this.total = amount; this.remaining = amount;
            if (amount <= 0) throw new IllegalArgumentException("Non-positive supply transfer");
        }
        long delivered() { return total - remaining - returned; }
    }

    void append(MachineSupplyBatch next) {
        if(pending() || returning || uncertain || !bindingId.equals(next.bindingId) || !recipe.equals(next.recipe))
            throw new IllegalStateException("Incompatible replenishment");
        for(var added:next.transfers) {
            var existing=transfers.stream().filter(t->t.resource.equals(added.resource)&&t.address.equals(added.address)
                    &&t.slot==added.slot&&t.slots==added.slots).findFirst().orElse(null);
            if(existing==null)transfers.add(added);
            else {existing.total=Math.addExact(existing.total,added.total);existing.remaining=Math.addExact(existing.remaining,added.remaining);existing.returned=Math.addExact(existing.returned,added.returned);}
        }
        next.adopted.forEach((key,amount)->adopted.merge(key,amount,Math::addExact));
        next.nativeDebits.forEach((key,amount)->nativeDebits.merge(key,amount,Math::addExact));
        uncertain=next.uncertain;message=next.message;nextAttempt=next.nextAttempt;delay=next.delay;
    }

    public boolean pending() { return transfers.stream().anyMatch(t -> t.remaining > 0); }
    public boolean returning() { return returning; }
    public String message() { return message; }
    boolean matches(MachineBinding binding) { return binding != null && bindingId.equals(binding.id()); }

    /** Detect old under-counted alloy orders without treating planned amounts as real stock. */
    boolean coversNativeInputs(dev.recursivecraft.planner.RecipeSpec<CraftResource> spec, long operations) {
        if (operations < 1) return false;
        var amounts = new LinkedHashMap<CraftResource, Long>(adopted);
        for (var transfer : transfers) amounts.merge(transfer.resource, transfer.total, Math::addExact);
        for (var input : spec.ingredients()) {
            if (input.amount() > Long.MAX_VALUE / operations) return false;
            long needed = input.amount() * operations;
            for (var choice : input.alternatives()) {
                long used = Math.min(needed, amounts.getOrDefault(choice, 0L));
                needed -= used;
                amounts.computeIfPresent(choice, (key, value) -> value - used);
                if (needed == 0) break;
            }
            if (needed > 0) return false;
        }
        return true;
    }

    /** Prepare every withdrawal before inserting anything; failed acquisition refunds closed containers. */
    static MachineExecutor.FeedResult acquire(ServerPlayer player, IGrid grid, MachineBinding binding,
            String recipe, List<Transfer> transfers, Map<CraftResource, Long> adopted,
            long expected, long baseline, long operations) {
        var required = new LinkedHashMap<CraftResource, Long>();
        for (var transfer : transfers) required.merge(transfer.resource, transfer.total, Math::addExact);
        var withdrawals = new ArrayList<MachineInputResources.Withdrawal>();
        for (var entry : required.entrySet()) {
            var withdrawal = MachineInputResources.withdraw(grid, entry.getKey(), entry.getValue(), player);
            withdrawals.add(withdrawal);
            if (!withdrawal.success()) {
                MachineInputResources.rollbackWithdrawals(grid, player, binding.networkAnchor(), withdrawals);
                return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            }
        }
        var batch = new MachineSupplyBatch(binding.id(), recipe, transfers, adopted);
        // The buffer now owns the actual fluid. Open buckets once and retain their remainder separately.
        for (var withdrawal : withdrawals)
            MachineInputResources.returnContainerRemainder(player, grid, binding.networkAnchor(), withdrawal);
        batch.send(player.server.getLevel(binding.dimension()), binding.position(), player.serverLevel().getGameTime());
        if (net.neoforged.fml.ModList.get().isLoaded("enderio"))
            EnderIoMachineAccess.started(player.server.getLevel(binding.dimension()), binding.position());
        return new MachineExecutor.FeedResult(true, false, "", expected, baseline, operations, batch);
    }

    /** Bounded per machine, including when another machine in the order is blocked. */
    boolean send(ServerLevel level, BlockPos pos, long now) {
        if (level == null || !level.isLoaded(pos)) return false;
        return send(now, t -> {
            long moved=transfer(level,pos,t);
            if(moved>0){
                var binding=dev.recursivecraft.data.CraftlineSavedData.get(level.getServer()).binding(bindingId);
                if(binding!=null)dev.recursivecraft.mycelium.MycelialService.pulse(level,pos,binding.networkAnchor(),false);
            }
            return moved;
        });
    }
    boolean send(long now, java.util.function.ToLongFunction<Transfer> deliver) {
        if (returning || uncertain || !pending() || now < nextAttempt) return false;
        boolean moved = false;
        int count = Math.min(TRANSFERS_PER_PASS, transfers.size());
        for (int i = 0; i < count; i++) {
            var transfer = transfers.get(cursor++ % transfers.size());
            if (cursor >= transfers.size()) cursor = 0;
            if (transfer.remaining <= 0) continue;
            try {
                long sent = deliver.applyAsLong(transfer);
                if (sent < 0 || sent > transfer.remaining) throw new IllegalStateException("Invalid machine transfer result");
                transfer.remaining -= sent;
                moved |= sent > 0;
            } catch (RuntimeException failure) {
                // A handler throwing after a mutation has an unknown outcome. Never blindly resend or refund it.
                uncertain = true;
                message = "order.recursivecraft.supply_uncertain";
                return true;
            }
        }
        delay = moved ? 5 : Math.min(40, delay * 2);
        nextAttempt = now + delay;
        message = pending() ? "order.recursivecraft.supply_blocked" : "";
        return true;
    }

    private static long transfer(ServerLevel level, BlockPos pos, Transfer t) {
        if (t.address.startsWith("brewing/")) return BrewingExecutor.deliver(level, pos, t);
        if (t.address.startsWith("manual/")) return ManualPatternExecutor.send(level, pos, t);
        if (t.address.equals("pnc:chamber")) return PneumaticCraftMachineAccess.deliver(level,pos,t.resource,t.remaining);
        if (t.address.equals("mek")) return MekanismMachineAccess.insert(level, pos, t.resource, t.remaining, false);
        if (t.address.equals("fluid")) return CapabilityMachineAccess.insertStandard(level, pos, t.resource, t.remaining, false);
        if (t.address.startsWith("generic:")) {
            var inventory = AeGenericMachineAccess.inventoryAt(level, pos, t.address);
            var key = AeStorageAccess.key(t.resource, level.registryAccess());
            if (inventory == null || inventory.size() != t.slots || t.slot < 0 || t.slot >= inventory.size()
                    || key == null || !inventory.canInsert() || !inventory.isSupportedType(key)
                    || !inventory.isAllowedIn(t.slot, key)) return 0;
            return inventory.insert(t.slot, key, t.remaining, Actionable.MODULATE);
        }
        var handler = MachineAccess.handlerAt(level, pos, t.address);
        if (handler == null || handler.getSlots() != t.slots || t.slot < 0 || t.slot >= handler.getSlots()) return 0;
        var stack = t.resource.itemStack(level.registryAccess());
        if (stack.isEmpty()) return 0;
        int amount = (int) Math.min(t.remaining, Math.max(0, handler.getSlotLimit(t.slot)));
        if (amount == 0) return 0;
        return amount - handler.insertItem(t.slot, stack.copyWithCount(amount), false).getCount();
    }

    /** Stop feeding before refunding. Network-full leaves owned stock in this same persisted batch. */
    boolean refund(ServerPlayer player, IGrid grid) {
        return refund(t -> {
            var key = AeStorageAccess.key(t.resource, player.registryAccess());
            return key == null ? 0 : AeStorageAccess.insert(grid, key, t.remaining, false, player);
        });
    }
    boolean refund(java.util.function.ToLongFunction<Transfer> returnStock) {
        returning = true;
        if (uncertain) return false;
        int count = Math.min(TRANSFERS_PER_PASS, transfers.size());
        for (int i = 0; i < count; i++) {
            var t = transfers.get(cursor++ % transfers.size());
            if (cursor >= transfers.size()) cursor = 0;
            if (t.remaining <= 0) continue;
            long inserted;
            try {
                inserted = returnStock.applyAsLong(t);
                if (inserted < 0 || inserted > t.remaining) throw new IllegalStateException("Invalid refund result");
            } catch (RuntimeException failure) {
                uncertain = true; message = "order.recursivecraft.supply_uncertain"; return false;
            }
            t.remaining -= inserted;
            t.returned += inserted;
        }
        message = pending() ? "order.recursivecraft.supply_refund_blocked" : "";
        return !pending();
    }

    public String describe(net.minecraft.core.HolderLookup.Provider registries) {
        var sums = new LinkedHashMap<CraftResource, long[]>();
        for (var t : transfers) {
            var numbers = sums.computeIfAbsent(t.resource, ignored -> new long[4]);
            numbers[0] += t.delivered(); numbers[1] += t.remaining; numbers[3] += t.returned;
        }
        adopted.forEach((key, amount) -> sums.computeIfAbsent(key, ignored -> new long[4])[2] += amount);
        var result = new StringBuilder(returning ? "返还中" : pending() ? "投料中" : "加工中");
        if (!message.isEmpty()) result.append(" · ").append(net.minecraft.network.chat.Component.translatable(message).getString());
        int shown = 0;
        for (var e : sums.entrySet()) {
            if (shown++ >= 12) { result.append("\n…"); break; }
            var key = AeStorageAccess.key(e.getKey(), registries);
            String name = key == null ? e.getKey().id().toString() : key.getDisplayName().getString();
            String unit = e.getKey().kind() == CraftResource.Kind.FLUID ? " mB" : e.getKey().kind() == CraftResource.Kind.CHEMICAL ? " 化学品单位" : " 个";
            long[] n = e.getValue();
            result.append("\n").append(name).append("：已投 ").append(n[0]).append("，待投 ").append(n[1])
                    .append("，接管 ").append(n[2]).append("，已退 ").append(n[3]).append(unit);
        }
        return result.toString();
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putUUID("binding", bindingId); tag.putString("recipe", recipe);
        tag.putBoolean("returning", returning); tag.putBoolean("uncertain", uncertain);
        tag.putLong("next", nextAttempt); tag.putInt("delay", delay); tag.putInt("cursor", cursor);
        tag.putString("message", message);
        var list = new ListTag();
        for (var t : transfers) {
            var entry = new CompoundTag();
            entry.putString("resource", t.resource.wire()); entry.putString("address", t.address);
            entry.putInt("slot", t.slot); entry.putInt("slots", t.slots);
            entry.putLong("total", t.total); entry.putLong("remaining", t.remaining); entry.putLong("returned", t.returned);
            list.add(entry);
        }
        tag.put("transfers", list);
        var old = new ListTag();
        adopted.forEach((key, amount) -> { var e = new CompoundTag(); e.putString("resource", key.wire()); e.putLong("amount", amount); old.add(e); });
        tag.put("adopted", old);
        var receipts = new ListTag();
        manualReturns.forEach((key, amount) -> { var e = new CompoundTag(); e.putString("resource", key.wire()); e.putLong("amount", amount); receipts.add(e); });
        tag.put("manual_returns", receipts);
        var payments = new ListTag();
        nativeDebits.forEach((key, amount) -> { var e = new CompoundTag(); e.putString("resource", key.wire()); e.putLong("amount", amount); payments.add(e); });
        tag.put("native_debits", payments);
        return tag;
    }

    public static MachineSupplyBatch load(CompoundTag tag) {
        var transfers = new ArrayList<Transfer>();
        for (var value : tag.getList("transfers", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) value;
            var t = new Transfer(java.util.Objects.requireNonNull(CraftResource.parse(entry.getString("resource"))),
                    entry.getString("address"), entry.getInt("slot"), entry.getInt("slots"), entry.getLong("total"));
            t.remaining = entry.getLong("remaining"); t.returned = entry.getLong("returned");
            if (t.remaining < 0 || t.remaining > t.total || t.returned < 0 || t.returned > t.total - t.remaining)
                throw new IllegalArgumentException("Corrupt supply quantities");
            transfers.add(t);
        }
        var adopted = new LinkedHashMap<CraftResource, Long>();
        for (var value : tag.getList("adopted", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag) value;
            adopted.put(java.util.Objects.requireNonNull(CraftResource.parse(e.getString("resource"))), e.getLong("amount"));
        }
        var batch = new MachineSupplyBatch(tag.getUUID("binding"), tag.getString("recipe"), transfers, adopted);
        for (var value : tag.getList("manual_returns", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag)value;
            var resource = java.util.Objects.requireNonNull(CraftResource.parse(e.getString("resource")));
            if (e.getLong("amount") < 0) throw new IllegalArgumentException("Corrupt return receipt");
            batch.manualReturns.put(resource, e.getLong("amount"));
        }
        batch.returning = tag.getBoolean("returning"); batch.uncertain = tag.getBoolean("uncertain");
        if (tag.contains("native_debits") && !(tag.get("native_debits") instanceof ListTag))
            throw new IllegalArgumentException("Corrupt native payments");
        if (tag.get("native_debits") instanceof ListTag payments && !payments.isEmpty()
                && payments.getElementType() != Tag.TAG_COMPOUND)
            throw new IllegalArgumentException("Corrupt native payments");
        for (var value : tag.getList("native_debits", Tag.TAG_COMPOUND)) {
            var e = (CompoundTag) value;
            var resource = CraftResource.parse(e.getString("resource"));
            if (!e.contains("resource", Tag.TAG_STRING) || !e.contains("amount", Tag.TAG_LONG)
                    || resource == null || resource.kind() != CraftResource.Kind.LIGHTNING || e.getLong("amount") <= 0
                    || batch.nativeDebits.putIfAbsent(resource, e.getLong("amount")) != null)
                throw new IllegalArgumentException("Corrupt native payment");
        }
        batch.message = tag.getString("message"); batch.nextAttempt = tag.getLong("next");
        batch.delay = Math.clamp(tag.getInt("delay"), 5, 40); batch.cursor = Math.max(0, tag.getInt("cursor"));
        return batch;
    }
}
