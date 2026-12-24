package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

public final class PentaclePackageItem extends Item {
    public final ResourceLocation pentacle;
    public PentaclePackageItem(String path) {
        super(new Properties().stacksTo(1));
        pentacle = ResourceLocation.fromNamespaceAndPath("occultism", path);
    }
    @Override public Component getName(ItemStack stack) {
        return Component.translatable("item.recursivecraft.pentacle_package",
                Component.translatable("multiblock.occultism." + pentacle.getPath()));
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.translatable("tooltip.recursivecraft.pentacle_tree"));
        lines.add(Component.translatable("tooltip.recursivecraft.pentacle_tools"));
        lines.add(Component.translatable("tooltip.recursivecraft.pentacle_place"));
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        return dev.recursivecraft.runtime.PentaclePackagePlacement.place(context, pentacle);
    }
    public static void onRightClick(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) {
        var stack=event.getItemStack();
        if(!(stack.getItem() instanceof PentaclePackageItem item)) return;
        var context=new UseOnContext(event.getEntity(),event.getHand(),event.getHitVec());
        var result=event.getLevel().isClientSide() ? InteractionResult.SUCCESS
                : dev.recursivecraft.runtime.PentaclePackagePlacement.place(context,item.pentacle);
        event.setCancellationResult(result);
        event.setCanceled(true);
    }
}
