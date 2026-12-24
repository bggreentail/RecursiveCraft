package dev.recursivecraft.runtime;

import dev.recursivecraft.content.MimeticToolData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.Unbreakable;

/** Durability protection never refunds quantities, energy, modes, or replacement items. */
public final class MimeticToolSafety {
    private MimeticToolSafety() { }
    private static final ThreadLocal<Protection> CURRENT = new ThreadLocal<>();
    public static boolean delegating(ItemStack stack) {
        var current=CURRENT.get();return current!=null && current.original==stack;
    }
    public static boolean safeDelegatedMining(ItemStack stack) {
        var current=CURRENT.get();return current==null || current.original!=stack
                || safe(current.data,stack,miningCost(stack));
    }

    public static int miningCost(ItemStack tool) {
        Tool component = tool.get(DataComponents.TOOL);
        return component == null ? 1 : Math.max(1, component.damagePerBlock());
    }
    public static int attackCost(ItemStack tool) { return tool.getItem() instanceof DiggerItem ? 2 : 1; }
    public static boolean safe(MimeticToolData data, ItemStack tool, int cost) {
        return !tool.isEmpty() && (!data.protect || data.active(MimeticToolData.Upgrade.PRESERVATION)
                || !tool.isDamageableItem() || ToolDurabilityBudget.safe(tool.getMaxDamage(),tool.getDamageValue(),cost,0));
    }
    public static Protection protect(MimeticToolData data, ItemStack tool) {
        return new Protection(tool, data);
    }
    public static final class Protection implements AutoCloseable {
        private final ItemStack original;
        private final MimeticToolData data;
        private final Protection previous;
        private final boolean enabled;
        private final int damage;
        private final Unbreakable unbreakable;
        private Protection(ItemStack tool, MimeticToolData data) {
            this.original = tool; this.data=data; this.previous=CURRENT.get();
            this.enabled = data.active(MimeticToolData.Upgrade.PRESERVATION); this.damage = tool.getDamageValue();
            this.unbreakable = tool.get(DataComponents.UNBREAKABLE);
            if (enabled && !tool.isEmpty()) tool.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
            CURRENT.set(this);
        }
        @Override public void close() {
            if (previous==null) CURRENT.remove(); else CURRENT.set(previous);
            if (!enabled) return;
            // Restore only on the actual stack we temporarily protected, even if it was consumed.
            // A consumed FireCharge remains empty and a transformed tool retains its new type.
            if (!original.isEmpty()) original.setDamageValue(damage);
            if (unbreakable == null) original.remove(DataComponents.UNBREAKABLE);
            else original.set(DataComponents.UNBREAKABLE, unbreakable);
        }
        public void finish(ItemStack replacement) {
            if (!enabled || replacement == original || replacement.isEmpty()) return;
            // Transmuted stacks can copy the temporary component; never leak it into storage.
            if (new Unbreakable(false).equals(replacement.get(DataComponents.UNBREAKABLE))) {
                if (unbreakable == null) replacement.remove(DataComponents.UNBREAKABLE);
                else replacement.set(DataComponents.UNBREAKABLE, unbreakable);
            }
        }
    }
}
