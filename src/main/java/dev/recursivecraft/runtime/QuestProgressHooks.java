package dev.recursivecraft.runtime;

import java.util.Objects;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Optional quest progress hook that keeps FTB classes out of the core runtime. */
public final class QuestProgressHooks {
    private static volatile Listener listener = Listener.NONE;

    private QuestProgressHooks() {
    }

    public static void install(Listener next) {
        listener = Objects.requireNonNullElse(next, Listener.NONE);
    }

    public static void recursiveInsertion(
            ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) {
        if (player == null || anchor == null || stack.isEmpty() || amount <= 0) return;
        listener.recursiveInsertion(player, anchor, stack.copyWithCount(1), amount);
    }

    public static void suppressInsertion(
            ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) {
        if (player == null || anchor == null || stack.isEmpty() || amount <= 0) return;
        listener.suppressInsertion(player, anchor, stack.copyWithCount(1), amount);
    }

    public interface Listener {
        Listener NONE = new Listener() {
            @Override public void recursiveInsertion(
                    ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) { }
            @Override public void suppressInsertion(
                    ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount) { }
        };

        void recursiveInsertion(ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount);
        void suppressInsertion(ServerPlayer player, GlobalPos anchor, ItemStack stack, long amount);
    }
}
