package dev.recursivecraft.content;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Unified tool storage; legacy default entries retain identity, contents and loan state. */
public final class ToolManagementData {
    public static final String ROOT = "recursivecraft_tools", LOAN = "recursivecraft_tool_loan";
    public static final int MAX_ENTRIES = 512;
    public UUID id = UUID.randomUUID();
    public int revision, combat, mining = 4;
    public boolean auto, protect = true;
    public boolean combatLock = true;
    public int durabilityPercent = 5;
    public int[] combatOrder = {0,1,2}, miningOrder = {4,0,1,2,3};
    public final List<String> silkOnly = new ArrayList<>();
    public final List<Entry> entries = new ArrayList<>();

    public static final class Entry {
        public final UUID id;
        public final boolean defaults;
        public ItemStack stack, preview;
        public boolean marked;
        public int displacedOrigin = -1;
        public Entry(UUID id, boolean defaults, ItemStack stack, boolean marked) {
            this.id=id; this.defaults=defaults; this.stack=stack.copy();
            this.preview=stack.copy(); this.marked=marked;
        }
        public boolean borrowed() { return stack.isEmpty(); }
    }

    public static ToolManagementData load(ItemStack terminal, HolderLookup.Provider registries) {
        return read(terminal.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound(ROOT),registries);
    }
    public static ToolManagementData read(CompoundTag tag, HolderLookup.Provider registries) {
        var data=new ToolManagementData();
        if(tag.hasUUID("id"))data.id=tag.getUUID("id");
        data.revision=tag.getInt("revision");data.auto=tag.getBoolean("auto");
        data.protect=!tag.contains("protect") || tag.getBoolean("protect");
        data.combat=Math.clamp(tag.getInt("combat"),0,2);data.mining=Math.clamp(tag.getInt("mining"),0,4);
        data.combatLock=!tag.contains("combat_lock")||tag.getBoolean("combat_lock");
        data.durabilityPercent=Math.clamp(tag.contains("durability_percent")?tag.getInt("durability_percent"):5,1,99);
        data.combatOrder=dev.recursivecraft.runtime.ToolPriorities.normalize(tag.getIntArray("combat_order"),3,data.combat);
        data.miningOrder=dev.recursivecraft.runtime.ToolPriorities.miningOrder(tag.getIntArray("mining_order"),data.mining);
        data.mining=data.miningOrder[0];
        for(var value:tag.getList("silk_only",Tag.TAG_STRING)) {
            String id=value.getAsString();if(net.minecraft.resources.ResourceLocation.tryParse(id)!=null&&!data.silkOnly.contains(id)&&data.silkOnly.size()<128)data.silkOnly.add(id);
        }
        var list=tag.getList("entries",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++) {
            var t=list.getCompound(i);if(!t.hasUUID("id"))continue;
            var entry=new Entry(t.getUUID("id"),t.getBoolean("defaults"),ItemStack.parseOptional(registries,t.getCompound("stack")),t.getBoolean("marked"));
            entry.preview=entry.borrowed()?ItemStack.parseOptional(registries,t.getCompound("preview")):entry.stack.copy();
            entry.displacedOrigin=t.contains("origin")?t.getInt("origin"):-1;
            data.entries.add(entry);
        }
        return data;
    }
    public CompoundTag write(HolderLookup.Provider registries) {
        var tag=new CompoundTag();tag.putUUID("id",id);tag.putInt("revision",revision);
        tag.putBoolean("auto",auto);tag.putBoolean("protect",protect);tag.putInt("combat",combat);tag.putInt("mining",mining);
        tag.putBoolean("combat_lock",combatLock);tag.putInt("durability_percent",durabilityPercent);
        tag.putIntArray("combat_order",combatOrder);tag.putIntArray("mining_order",miningOrder);
        var silk=new ListTag();for(String id:silkOnly)silk.add(StringTag.valueOf(id));tag.put("silk_only",silk);
        var list=new ListTag();
        for(var e:entries){var t=new CompoundTag();t.putUUID("id",e.id);t.putBoolean("defaults",e.defaults);t.putBoolean("marked",e.marked);
            t.putInt("origin",e.displacedOrigin);t.put("stack",e.stack.saveOptional(registries));if(e.borrowed())t.put("preview",e.preview.saveOptional(registries));list.add(t);}
        tag.put("entries",list);return tag;
    }
    public void save(ItemStack terminal,HolderLookup.Provider registries) {
        var tag=terminal.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        tag.put(ROOT,write(registries));terminal.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
    }
    public Entry find(UUID entryId){return entries.stream().filter(e->e.id.equals(entryId)).findFirst().orElse(null);}
    public List<Entry> wheel(){return entries.stream().filter(e->e.marked).toList();}
    public List<Entry> defaults(){return List.copyOf(entries);}
    public String token(Entry entry){return id+"/"+entry.id;}
    public static String loan(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getString(LOAN);}
    public static void setLoan(ItemStack stack,String token){
        var tag=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag();
        if(token.isEmpty())tag.remove(LOAN);else tag.putString(LOAN,token);
        if(tag.isEmpty())stack.remove(DataComponents.CUSTOM_DATA);else stack.set(DataComponents.CUSTOM_DATA,CustomData.of(tag));
    }
    public Entry add(ItemStack stack,boolean defaults,boolean marked) {
        var entry=new Entry(UUID.randomUUID(),defaults,stack,marked);entries.add(entry);return entry;
    }
    public static ToolManagementData migrate(ToolBagData old) {
        var data=new ToolManagementData();data.auto=old.autoSwitch();
        data.mining=old.priority()==1?1:0;
        data.miningOrder=dev.recursivecraft.runtime.ToolPriorities.miningOrder(new int[0],data.mining);
        data.mining=data.miningOrder[0];
        for(var stack:old.fixed())if(!stack.isEmpty())data.add(stack,true,true);
        var extras=old.extras();for(int i=0;i<extras.size();i++)if(!extras.get(i).isEmpty())data.add(extras.get(i),false,old.favorites().contains(i));
        return data;
    }
}
