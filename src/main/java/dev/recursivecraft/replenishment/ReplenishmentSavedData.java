package dev.recursivecraft.replenishment;

import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

/** Terminal stacks only carry references. Real demand state and paid escrow belong to the world. */
public final class ReplenishmentSavedData extends SavedData {
    public final List<Network> networks = new ArrayList<>();
    public final List<Rule> rules = new ArrayList<>();
    public final List<SupplyRule> supplies = new ArrayList<>();
    public final List<CompoundTag> unresolvedSupplies = new ArrayList<>();
    public final LinkedHashMap<UUID, UUID> receipts = new LinkedHashMap<>();
    public final Set<UUID> frozen = new HashSet<>();
    public final List<CompoundTag> unresolved = new ArrayList<>();
    public UUID checkpoint;
    public record Network(UUID id, GlobalPos anchor) {}
    public static final class Rule {
        public UUID id = UUID.randomUUID(), owner, network, nonce;
        public int slot, destination = -1;
        public ItemStack sample = ItemStack.EMPTY, escrow = ItemStack.EMPTY;
        public final ReplenishmentDemand demand = new ReplenishmentDemand();
        public long escrowRevision, updated;
        public UUID transfer;
        public boolean attached = true, retiring;
        public int current, uncovered;
        public long stock;
        public boolean crafting;
        public ResourceLocation recipe;
        public long retryAt;
    }
    public static ReplenishmentSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(ReplenishmentSavedData::new, ReplenishmentSavedData::load), "recursivecraft_replenishment");
    }
    public List<Rule> forNetwork(UUID owner, UUID network) {
        return rules.stream().filter(r -> owner.equals(r.owner) && network.equals(r.network)).toList();
    }
    public Rule accepted(UUID owner,UUID nonce) {
        var id=receipts.get(nonce);if(id==null)return null;
        var rule=rules.stream().filter(r->r.id.equals(id)).findFirst().orElseThrow(()->new IllegalStateException("Receipt requires reconciliation"));
        if(!rule.owner.equals(owner))throw new IllegalArgumentException("Operation belongs to another player");return rule;
    }
    public void remember(Rule rule) {
        if(rule.nonce==null || receipts.containsKey(rule.nonce) || receipts.size()>=8192 || rules.size()>=4096)throw new IllegalArgumentException("Invalid or full request receipt ledger");
        rules.add(rule);receipts.put(rule.nonce,rule.id);setDirty();
    }
    public Rule maintenance(UUID owner,UUID network,ItemStack sample) {
        return forNetwork(owner,network).stream().filter(r->!r.demand.once && !r.retiring && ItemStack.isSameItemSameComponents(r.sample,sample)).findFirst().orElse(null);
    }
    public static ReplenishmentSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new ReplenishmentSavedData();
        if(tag.hasUUID("checkpoint"))data.checkpoint=tag.getUUID("checkpoint");
        for (Tag entry : tag.getList("networks", Tag.TAG_COMPOUND)) {
            var n = (CompoundTag) entry;
            var dim = ResourceLocation.tryParse(n.getString("dimension"));
            if (dim != null && n.hasUUID("id")) data.networks.add(new Network(n.getUUID("id"), GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dim), net.minecraft.core.BlockPos.of(n.getLong("position")))));
        }
        for (Tag entry : tag.getList("rules", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag) entry;
            if (!t.hasUUID("id") || !t.hasUUID("owner") || !t.hasUUID("network")) continue;
            var r = new Rule(); r.id=t.getUUID("id"); r.owner=t.getUUID("owner"); r.network=t.getUUID("network");
            r.sample=ItemStack.parseOptional(registries,t.getCompound("sample"));
            if (r.sample.isEmpty()) {data.unresolved.add(t.copy());data.frozen.add(r.owner);continue;}
            r.sample.setCount(1); r.escrow=ItemStack.parseOptional(registries,t.getCompound("escrow"));
            if(t.contains("escrow",Tag.TAG_COMPOUND) && r.escrow.isEmpty()){data.unresolved.add(t.copy());data.frozen.add(r.owner);continue;}
            if(!r.escrow.isEmpty() && t.contains("escrow_count")){
                int count=t.getInt("escrow_count");if(count<1 || count>ReplenishmentDemand.MAX_AMOUNT){data.unresolved.add(t.copy());data.frozen.add(r.owner);continue;}r.escrow.setCount(count);
            }
            r.slot=t.getInt("slot"); r.destination=t.getInt("destination");
            if (r.destination < -1 || r.destination > 35) r.destination=-1;
            r.demand.once=t.getBoolean("once"); r.demand.low=Math.max(0,t.getInt("low"));
            r.demand.target=Math.max(1,Math.min(ReplenishmentDemand.MAX_AMOUNT,t.getInt("target")));
            r.demand.low=Math.min(r.demand.low,r.demand.target);
            r.demand.delivered=Math.max(0,Math.min(r.demand.target,t.getInt("delivered")));
            r.demand.enabled=t.getBoolean("enabled"); r.demand.armed=t.getBoolean("armed");
            r.demand.checkNow=t.getBoolean("check_now"); r.demand.revision=Math.max(1,t.getLong("revision"));
            r.escrowRevision=t.getLong("escrow_revision"); r.attached=t.getBoolean("attached");
            r.retiring=t.getBoolean("retiring");
            r.crafting=t.getBoolean("crafting");
            r.recipe=t.getString("recipe").isBlank()?null:ResourceLocation.tryParse(t.getString("recipe"));
            // Inventory delivery settings never silently become network crafting settings.
            if(!r.crafting)r.demand.enabled=false;
            if(t.hasUUID("nonce"))r.nonce=t.getUUID("nonce");
            if(t.hasUUID("transfer"))r.transfer=t.getUUID("transfer");
            // Presence of a paid escrow is meaningful, never recreate it from a predicted count.
            data.rules.add(r);
        }
        for(Tag entry:tag.getList("receipts",Tag.TAG_COMPOUND)) {
            var t=(CompoundTag)entry;
            if(t.hasUUID("nonce") && t.hasUUID("rule"))data.receipts.put(t.getUUID("nonce"),t.getUUID("rule"));
        }
        for(Tag entry:tag.getList("frozen",Tag.TAG_STRING))try{data.frozen.add(UUID.fromString(entry.getAsString()));}catch(IllegalArgumentException ignored){}
        for(Tag entry:tag.getList("supplies",Tag.TAG_COMPOUND)){
            var t=(CompoundTag)entry;if(!t.hasUUID("id")||!t.hasUUID("owner")||!t.hasUUID("network"))continue;
            var r=new SupplyRule();r.id=t.getUUID("id");r.owner=t.getUUID("owner");r.network=t.getUUID("network");r.slot=t.getInt("slot");r.destination=t.getInt("destination");r.target=t.getInt("target");
            r.sample=ItemStack.parseOptional(registries,t.getCompound("sample"));r.escrow=ItemStack.parseOptional(registries,t.getCompound("escrow"));
            if(r.sample.isEmpty()||r.slot<0||r.slot>=ReplenishmentDemand.RULE_CAPACITY||r.destination < -1||r.destination>=36||r.target<1||r.target>Math.min(64,r.sample.getMaxStackSize())||t.contains("escrow",Tag.TAG_COMPOUND)&&(r.escrow.isEmpty()||!ItemStack.isSameItemSameComponents(r.sample,r.escrow))){data.unresolvedSupplies.add(t.copy());data.frozen.add(r.owner);continue;}
            r.retiring=t.getBoolean("retiring");
            if(!r.escrow.isEmpty()&&r.escrow.getCount()>Math.min(64,r.sample.getMaxStackSize())||data.supplies.stream().anyMatch(other->other.id.equals(r.id)||!r.retiring&&!other.retiring&&other.owner.equals(r.owner)&&other.network.equals(r.network)&&(other.slot==r.slot||r.destination>=0&&other.destination==r.destination))){data.unresolvedSupplies.add(t.copy());data.frozen.add(r.owner);continue;}
            r.sample.setCount(1);r.enabled=t.getBoolean("enabled");r.revision=Math.max(1,t.getLong("revision"));r.escrowRevision=t.getLong("escrow_revision");data.supplies.add(r);
        }
        return data;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema",3);if(checkpoint!=null)tag.putUUID("checkpoint",checkpoint);var ns=new ListTag();
        for(var n:networks){var t=new CompoundTag();t.putUUID("id",n.id());t.putString("dimension",n.anchor().dimension().location().toString());t.putLong("position",n.anchor().pos().asLong());ns.add(t);}
        tag.put("networks",ns);var rs=new ListTag();
        for(var r:rules){var t=new CompoundTag();t.putUUID("id",r.id);t.putUUID("owner",r.owner);t.putUUID("network",r.network);
            t.put("sample",r.sample.save(registries));if(!r.escrow.isEmpty()){t.put("escrow",r.escrow.copyWithCount(1).save(registries));t.putInt("escrow_count",r.escrow.getCount());}
            t.putInt("slot",r.slot);t.putInt("destination",r.destination);t.putBoolean("once",r.demand.once);
            t.putInt("low",r.demand.low);t.putInt("target",r.demand.target);t.putInt("delivered",r.demand.delivered);
            t.putBoolean("enabled",r.demand.enabled);t.putBoolean("armed",r.demand.armed);t.putBoolean("check_now",r.demand.checkNow);
            t.putLong("revision",r.demand.revision);t.putLong("escrow_revision",r.escrowRevision);
            t.putBoolean("attached",r.attached);t.putBoolean("retiring",r.retiring);
            t.putBoolean("crafting",r.crafting);if(r.recipe!=null)t.putString("recipe",r.recipe.toString());
            if(r.nonce!=null)t.putUUID("nonce",r.nonce);if(r.transfer!=null)t.putUUID("transfer",r.transfer);rs.add(t);}
        unresolved.forEach(t->rs.add(t.copy()));tag.put("rules",rs);var receiptsTag=new ListTag();receipts.forEach((nonce,rule)->{var t=new CompoundTag();t.putUUID("nonce",nonce);t.putUUID("rule",rule);receiptsTag.add(t);});tag.put("receipts",receiptsTag);
        var supplyTags=new ListTag();for(var r:supplies){var t=new CompoundTag();t.putUUID("id",r.id);t.putUUID("owner",r.owner);t.putUUID("network",r.network);t.putInt("slot",r.slot);t.putInt("destination",r.destination);t.putInt("target",r.target);t.putBoolean("enabled",r.enabled);t.putBoolean("retiring",r.retiring);t.putLong("revision",r.revision);t.putLong("escrow_revision",r.escrowRevision);t.put("sample",r.sample.save(registries));if(!r.escrow.isEmpty())t.put("escrow",r.escrow.save(registries));supplyTags.add(t);}unresolvedSupplies.forEach(t->supplyTags.add(t.copy()));tag.put("supplies",supplyTags);
        var fs=new ListTag();frozen.forEach(id->fs.add(StringTag.valueOf(id.toString())));tag.put("frozen",fs);return tag;
    }
}
