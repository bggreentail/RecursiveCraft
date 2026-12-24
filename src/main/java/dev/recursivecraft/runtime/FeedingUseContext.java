package dev.recursivecraft.runtime;

import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;

/** Temporary native use state for food callbacks; never replaces either hand or syncs use flags. */
public interface FeedingUseContext {
    <T> T recursivecraft$withFood(ItemStack food, int remaining, Supplier<T> action);
}
