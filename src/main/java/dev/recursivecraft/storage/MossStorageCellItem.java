package dev.recursivecraft.storage;

import appeng.api.stacks.GenericStack;
import appeng.items.storage.StorageCellTooltipComponent;
import appeng.util.Platform;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Finite universal AE cell. Its contents travel with the item and sync through vanilla components. */
public final class MossStorageCellItem extends Item {
    private final int kib;
    public MossStorageCellItem(int kib) { super(new Item.Properties().stacksTo(1)); this.kib = kib; }
    public long bytes() { return kib * 1024L; }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        var inventory = new MossCellInventory(stack, null, context.registries());
        tooltip.add(Component.translatable("tooltip.recursivecraft.cell.normal", inventory.normalBytes(), bytes(), inventory.normalTypes()).withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.recursivecraft.cell.buffer", inventory.bufferBytes(), bytes(), inventory.bufferTypes()).withStyle(ChatFormatting.DARK_AQUA));
        if (stack.getCount() != 1) tooltip.add(Component.translatable("tooltip.recursivecraft.cell.split").withStyle(ChatFormatting.YELLOW));
        if (inventory.unknownTypes() > 0) tooltip.add(Component.translatable("tooltip.recursivecraft.cell.unknown", inventory.unknownTypes()).withStyle(ChatFormatting.YELLOW));
    }
    @Override public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        var inventory = new MossCellInventory(stack, null, Platform.getClientRegistryAccess());
        return tooltipImage(inventory, Math.max(1, Math.min(12, appeng.core.AEConfig.instance().getTooltipMaxCellContentShown())));
    }
    public static Optional<TooltipComponent> tooltipImage(MossCellInventory inventory) {
        return tooltipImage(inventory, 8);
    }
    public static Optional<TooltipComponent> tooltipImage(MossCellInventory inventory, int limit) {
        var content = new ArrayList<GenericStack>();
        for (var entry : inventory.getAvailableStacks()) content.add(new GenericStack(entry.getKey(), entry.getLongValue()));
        content.sort(Comparator.comparingLong(GenericStack::amount).reversed());
        // AE's own tooltip renderer supports registered resource keys (not just item icons).
        return content.isEmpty() ? Optional.empty() : Optional.of(new StorageCellTooltipComponent(
                List.of(), List.copyOf(content.subList(0, Math.min(Math.max(1, limit), content.size()))), content.size() > Math.max(1, limit), true));
    }
}
