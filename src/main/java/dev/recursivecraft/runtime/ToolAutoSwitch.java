package dev.recursivecraft.runtime;

import dev.recursivecraft.content.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.*;
import net.minecraft.world.level.block.state.BlockState;

/** Automatic switching uses the unified tool store, preserving manual wheel loans. */
public final class ToolAutoSwitch {
    private ToolAutoSwitch(){}
    private record Candidate(ToolManagementData.Entry entry,ItemStack stack){}
    public static boolean select(ServerPlayer p,BlockState block) {
        ItemStack hand=p.getMainHandItem();
        var h=ToolManagementService.handle(p,"");if(h==null)return true;
        var d=ToolManagementData.load(h.stack(),p.registryAccess());
        boolean forced=block!=null&&d.silkOnly.contains(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(block.getBlock().asItem()).toString());
        if(!d.auto)return !forced||silkSafe(candidate(p,d,null,hand,block));
        if(ToolBagItem.fixedSlot(hand)<0&&!forced)return true;
        String loan=ToolManagementData.loan(hand);ToolManagementData.Entry old=null;
        for(var e:d.entries)if(d.token(e).equals(loan)){if(!e.defaults&&e.marked)return !forced||silkSafe(candidate(p,d,e,hand,block));old=e;break;}
        if(!loan.isEmpty()&&old==null)return !forced||silkSafe(candidate(p,d,null,hand,block));
        var candidates=new java.util.ArrayList<ToolSelection.Candidate<Candidate>>();
        candidates.add(candidate(p,d,old,hand,block,old==null?Integer.MAX_VALUE:d.entries.indexOf(old)));
        for(int index=0;index<d.entries.size();index++) {
            var e=d.entries.get(index);if(e.borrowed())continue;
            candidates.add(candidate(p,d,e,e.stack,block,index));
        }
        var chosen=block==null?ToolSelection.choose(candidates,true,d.combatOrder):ToolSelection.harvest(candidates,d.miningOrder,forced);
        Candidate best=chosen==null?null:chosen.value();
        if(best==null)return !forced && (block==null || candidates.stream().noneMatch(c->c.applicable()&&!c.safe()));
        if(best.entry()==old||best.entry()==null||best.stack()==hand)return true;
        if(old==null&&d.entries.size()>=ToolManagementData.MAX_ENTRIES)return !forced;
        // Preflight is complete. Return the old default, then lend the chosen default.
        if(old==null){if(!hand.isEmpty())d.add(hand,true,false); }
        else {ToolManagementData.setLoan(hand,"");old.stack=hand;old.preview=hand.copy();}
        var next=best.entry();ItemStack tool=next.stack;next.stack=ItemStack.EMPTY;
        ToolManagementData.setLoan(tool,d.token(next));p.getInventory().setItem(p.getInventory().selected,tool);
        d.revision++;d.save(h.stack(),p.registryAccess());h.changed();p.getInventory().setChanged();p.containerMenu.broadcastChanges();return true;
    }
    private static ToolSelection.Candidate<Candidate> candidate(ServerPlayer p,ToolManagementData d,ToolManagementData.Entry e,ItemStack stack,BlockState block) {
        return candidate(p,d,e,stack,block,e==null?Integer.MAX_VALUE:d.entries.indexOf(e));
    }
    private static ToolSelection.Candidate<Candidate> candidate(ServerPlayer p,ToolManagementData d,ToolManagementData.Entry e,ItemStack stack,BlockState block,int storageIndex) {
        int cost=block==null?MimeticToolSafety.attackCost(stack):MimeticToolSafety.miningCost(stack);
        boolean safe=!stack.isEmpty()&&(!d.protect||!stack.isDamageableItem()
                || ToolDurabilityBudget.safe(stack.getMaxDamage(),stack.getDamageValue(),cost,d.durabilityPercent));
        boolean marked=e!=null&&e.marked;
        boolean sword=stack.is(ItemTags.SWORDS);
        boolean shears=stack.getItem() instanceof net.minecraft.world.item.ShearsItem;
        boolean web=block!=null&&block.is(net.minecraft.world.level.block.Blocks.COBWEB);
        boolean shearable=block!=null&&(web||block.is(net.minecraft.tags.BlockTags.LEAVES)||block.getBlock() instanceof net.neoforged.neoforge.common.IShearable);
        float speed=block==null?0:stack.getDestroySpeed(block);
        boolean applicable=block==null?sword||stack.is(ItemTags.AXES):speed>1&&(!block.requiresCorrectToolForDrops()||stack.isCorrectToolForDrops(block)||shears&&shearable);
        return new ToolSelection.Candidate<>(new Candidate(e,stack),applicable,safe,sword,marked,web&&sword?1000:enchantment(stack,Enchantments.FORTUNE),shears&&shearable?Math.max(1000,enchantment(stack,Enchantments.SILK_TOUCH)):enchantment(stack,Enchantments.SILK_TOUCH),web&&sword?1000:enchantment(stack,Enchantments.EFFICIENCY),block==null?damage(p,stack):0,speed,storageIndex);
    }
    private static boolean silkSafe(ToolSelection.Candidate<?> c){return c.silk()>0&&c.safe()&&c.applicable();}
    private static int enchantment(ItemStack stack,ResourceKey<Enchantment> key){
        var ench=stack.getOrDefault(DataComponents.ENCHANTMENTS,ItemEnchantments.EMPTY);
        for(var e:ench.entrySet())if(e.getKey().is(key))return e.getIntValue();return 0;
    }
    private static double damage(ServerPlayer p,ItemStack stack) {
        double base=p.getAttributeBaseValue(Attributes.ATTACK_DAMAGE),add=0,multiplyBase=0,multiplyTotal=1;
        for(var e:stack.getAttributeModifiers().modifiers())if(e.attribute().equals(Attributes.ATTACK_DAMAGE)&&e.slot().test(EquipmentSlot.MAINHAND)) {
            var m=e.modifier();switch(m.operation()){case ADD_VALUE->add+=m.amount();case ADD_MULTIPLIED_BASE->multiplyBase+=m.amount();case ADD_MULTIPLIED_TOTAL->multiplyTotal*=1+m.amount();}
        }
        return (base+add)*(1+multiplyBase)*multiplyTotal;
    }
}
