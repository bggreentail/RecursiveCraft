package dev.recursivecraft.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.*;
import dev.recursivecraft.content.ModContent;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Native waiting job. Materials and physical processing belong exclusively to the Recursive Craft order. */
public record NativeOrderPlan(GenericStack finalOutput, long bytes) implements ICraftingPlan {
    public static AEItemKey key(CraftOrder order) {
        var stack = new ItemStack(ModContent.NATIVE_ORDER_RECEIPT.get());
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            tag.putUUID("order", order.id()); tag.putUUID("generation", order.nativeGeneration());
        });
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("递归合成 · " + order.target().id() + " · 步骤回执"));
        return AEItemKey.of(stack);
    }
    public static boolean isReceipt(AEKey key) {
        return key instanceof AEItemKey item && item.getItem() == ModContent.NATIVE_ORDER_RECEIPT.get();
    }
    public static UUID orderId(AEKey key) {
        if (!isReceipt(key)) return null;
        var data = ((AEItemKey) key).toStack().get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().hasUUID("order") ? data.copyTag().getUUID("order") : null;
    }
    @Override public boolean simulation() { return false; }
    @Override public boolean multiplePaths() { return false; }
    @Override public KeyCounter usedItems() { return new KeyCounter(); }
    @Override public KeyCounter emittedItems() {
        var result = new KeyCounter(); result.add(finalOutput.what(), finalOutput.amount()); return result;
    }
    @Override public KeyCounter missingItems() { return new KeyCounter(); }
    @Override public Map<IPatternDetails, Long> patternTimes() { return Map.of(); }
}
