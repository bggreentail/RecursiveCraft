package dev.recursivecraft.content;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.*;
/** Recipe component; the upgrade recipe migrates legacy contents. */
public final class ToolBagItem extends Item {
    public ToolBagItem(Properties properties){super(properties.stacksTo(1));}
    @Override public void appendHoverText(ItemStack stack,TooltipContext context,List<Component> tooltip,TooltipFlag flag){tooltip.add(Component.translatable("tooltip.recursivecraft.tool_bag"));}
    public static boolean canStore(ItemStack stack){return !stack.isEmpty()&&!stack.is(ModContent.TOOL_BAG.get())&&!stack.is(ModContent.TOOL_BAG_SHELL.get());}
    public static int fixedSlot(ItemStack stack){
        if(stack.is(ItemTags.SWORDS))return 0;if(stack.is(ItemTags.PICKAXES))return 1;
        if(stack.is(ItemTags.AXES))return 2;if(stack.is(ItemTags.HOES))return 3;if(stack.is(ItemTags.SHOVELS))return 4;if(stack.getItem() instanceof ShearsItem)return 5;return -1;
    }
}
