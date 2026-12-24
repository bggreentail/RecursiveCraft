package dev.recursivecraft.runtime;

import java.lang.reflect.Method;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Optional SoL Carrot adapter: respect its resettable history, including component variants. */
public final class FeedingHistory {
    private static boolean checked;
    private static Method get, eaten;
    private FeedingHistory() { }
    public static boolean hasEaten(ServerPlayer player, ItemStack stack) {
        if (!checked) {
            checked = true;
            if (ModList.get().isLoaded("solcarrot")) try {
                Class<?> type = Class.forName("com.cazsius.solcarrot.tracking.FoodList");
                get = type.getMethod("get", Player.class);
                eaten = type.getMethod("hasEaten", ItemStack.class);
            } catch (ReflectiveOperationException | LinkageError e) { unavailable(e); }
        }
        if (get != null) try {
            return (boolean)eaten.invoke(get.invoke(null, player), stack);
        } catch (ReflectiveOperationException | LinkageError e) { unavailable(e); }
        return player.getStats().getValue(Stats.ITEM_USED.get(stack.getItem())) > 0;
    }
    private static void unavailable(Throwable e) {
        get = null; eaten = null;
        dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("SoL Carrot food history unavailable; using vanilla statistics", e);
    }
}
