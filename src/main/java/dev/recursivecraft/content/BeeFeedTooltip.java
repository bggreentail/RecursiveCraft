package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

public record BeeFeedTooltip(List<ItemStack> items) implements TooltipComponent {
    public BeeFeedTooltip {
        items = items.stream().map(stack -> stack.copyWithCount(Math.max(1, stack.getCount()))).toList();
    }
}
