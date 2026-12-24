package dev.recursivecraft.content;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsTooltip;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.level.Level;

/** A live, non-placeable AE processing pattern backed by one villager offer. */
final class VillagerTradePattern implements IPatternDetails {
    private final String villagerId;
    private final int offerIndex;
    private final String villagerName;
    private final String signature;
    private final AEItemKey definition;
    private final IInput[] inputs;
    private final List<GenericStack> outputs;

    VillagerTradePattern(
            String villagerId, int offerIndex, String villagerName, MerchantOffer offer) {
        this.villagerId = villagerId;
        this.offerIndex = offerIndex;
        this.villagerName = villagerName;
        this.signature = signatureFor(offer);
        ItemStack definitionStack = new ItemStack(ModContent.VILLAGER_TRADE_PATTERN.get());
        CustomData.update(DataComponents.CUSTOM_DATA, definitionStack, tag -> {
            // Definition identity describes the trade, not the mutable villager
            // item. Trading changes XP/NBT and must not invalidate an active job.
            tag.putString("trade", signature);
            tag.putString("output", offer.getResult().getHoverName().getString());
        });
        this.definition = AEItemKey.of(definitionStack);
        List<IInput> inputList = new ArrayList<>(2);
        inputList.add(new TradeInput(offer.getItemCostA(), offer.getCostA().getCount()));
        offer.getItemCostB().ifPresent(cost ->
                inputList.add(new TradeInput(cost, offer.getCostB().getCount())));
        this.inputs = inputList.toArray(IInput[]::new);
        AEItemKey outputKey = AEItemKey.of(offer.getResult());
        this.outputs = outputKey == null ? List.of()
                : List.of(new GenericStack(outputKey, offer.getResult().getCount()));
    }

    String villagerId() { return villagerId; }
    int offerIndex() { return offerIndex; }
    boolean matches(MerchantOffer offer) { return signature.equals(signatureFor(offer)); }

    @Override public AEItemKey getDefinition() { return definition; }
    @Override public IInput[] getInputs() { return inputs.clone(); }
    @Override public List<GenericStack> getOutputs() { return outputs; }

    @Override
    public PatternDetailsTooltip getTooltip(Level level, TooltipFlag flags) {
        PatternDetailsTooltip tooltip = new PatternDetailsTooltip(
                Component.translatable("gui.recursivecraft.villager_trade.pattern"));
        tooltip.addInputsAndOutputs(this);
        tooltip.addProperty(Component.translatable(
                "gui.recursivecraft.villager_trade.pattern_supplier", villagerName));
        return tooltip;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof VillagerTradePattern pattern
                && signature.equals(pattern.signature);
    }

    @Override
    public int hashCode() { return signature.hashCode(); }

    static String signatureFor(MerchantOffer offer) {
        StringBuilder value = new StringBuilder();
        append(value, offer.getBaseCostA());
        value.append('|');
        offer.getItemCostB().ifPresentOrElse(
                cost -> append(value, cost.itemStack()),
                () -> value.append('-'));
        AEItemKey output = AEItemKey.of(offer.getResult());
        return value.append("->").append(output)
                .append('x').append(offer.getResult().getCount()).toString();
    }

    private static void append(StringBuilder target, ItemStack stack) {
        target.append(AEItemKey.of(stack)).append('x').append(stack.getCount());
    }

    private record TradeInput(ItemCost cost, int count) implements IInput {
        @Override public GenericStack[] getPossibleInputs() {
            AEItemKey key = AEItemKey.of(cost.itemStack());
            return key == null ? new GenericStack[0]
                    : new GenericStack[]{new GenericStack(key, count)};
        }
        @Override public long getMultiplier() { return 1; }
        @Override public boolean isValid(AEKey key, Level level) {
            return key instanceof AEItemKey itemKey && cost.test(itemKey.toStack());
        }
        @Override public AEKey getRemainingKey(AEKey key) { return null; }
    }
}
