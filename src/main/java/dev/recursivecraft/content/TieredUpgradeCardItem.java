package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** One physical card represents its level. Legacy fortune stacks retain their old effect. */
public final class TieredUpgradeCardItem extends Item {
    public final TieredUpgradePolicy.Kind kind;
    public final int level;
    public TieredUpgradeCardItem(TieredUpgradePolicy.Kind kind,int level) {
        super(new Properties().stacksTo(1));this.kind=kind;this.level=level;
    }
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> lines,TooltipFlag flag) {
        super.appendHoverText(stack,context,lines,flag);
        lines.add(Component.translatable("tooltip.recursivecraft.tiered_upgrade",level,TieredUpgradePolicy.multiplier(level)).withStyle(ChatFormatting.GRAY));
    }
    @Override public void inventoryTick(ItemStack stack,Level world,Entity entity,int slot,boolean selected) {
        super.inventoryTick(stack,world,entity,slot,selected);
        if(!world.isClientSide&&kind==TieredUpgradePolicy.Kind.FORTUNE&&level==1&&stack.getCount()>1&&stack.getCount()<=4
                &&entity instanceof Player player&&slot>=0&&slot<player.getInventory().items.size()
                &&player.getInventory().getItem(slot)==stack) {
            player.getInventory().setItem(slot,TieredUpgradeCards.card(kind,stack.getCount(),stack));
        }
    }
}
