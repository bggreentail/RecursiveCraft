package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** Compares complete modifier groups, while enchantments always belong to the active tool. */
public final class MimeticAttributeSynthesis {
    private MimeticAttributeSynthesis() { }
    public enum Direction { MAX, MIN, UNKNOWN }
    public record Applied(Holder<Attribute> kind, AttributeModifier modifier) { }

    public static Direction direction(Holder<Attribute> kind) {
        // Attribute exposes its sentiment through the style used for a positive change.
        ChatFormatting style = kind.value().getStyle(true);
        return style == ChatFormatting.RED ? Direction.MIN
                : style == ChatFormatting.BLUE ? Direction.MAX : Direction.UNKNOWN;
    }
    public static List<Applied> modifiers(ItemStack stack) {
        List<Applied> result = new ArrayList<>();
        stack.forEachModifier(EquipmentSlot.MAINHAND, (kind, modifier) -> result.add(new Applied(kind, modifier)));
        return List.copyOf(result);
    }
    public static double value(Player player, ItemStack donor, ItemStack active,
                               Holder<Attribute> kind, List<Applied> previous) {
        var instance = player.getAttribute(kind);
        if (instance == null) return Double.NaN;
        var modifiers = new LinkedHashMap<ResourceLocation, AttributeModifier>();
        for (var modifier : instance.getModifiers()) modifiers.put(modifier.id(), modifier);
        for (var entry : previous) if (entry.kind().equals(kind)) modifiers.remove(entry.modifier().id());
        donor.getAttributeModifiers().forEach(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(kind)) modifiers.put(modifier.id(), modifier);
        });
        // Borrowing a donor's enchantment here would rank a value which the host never receives.
        EnchantmentHelper.forEachModifier(active, EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (attribute.equals(kind)) modifiers.put(modifier.id(), modifier);
        });
        double value = instance.getBaseValue();
        for (var modifier : modifiers.values()) if (modifier.operation() == AttributeModifier.Operation.ADD_VALUE)
            value += modifier.amount();
        double withAdditions = value;
        for (var modifier : modifiers.values()) if (modifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_BASE)
            value += withAdditions * modifier.amount();
        for (var modifier : modifiers.values()) if (modifier.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL)
            value *= 1 + modifier.amount();
        return Double.isFinite(value) ? kind.value().sanitizeValue(value) : Double.NaN;
    }
    public static boolean better(double candidate, double current, Direction direction) {
        return Double.isFinite(candidate) && (!Double.isFinite(current)
                || direction == Direction.MAX && candidate > current
                || direction == Direction.MIN && candidate < current);
    }
}
