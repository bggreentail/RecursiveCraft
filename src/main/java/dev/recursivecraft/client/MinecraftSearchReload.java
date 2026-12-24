package dev.recursivecraft.client;

/** Resource/language reload listeners may run on a preparation thread; registry snapshots may not. */
final class MinecraftSearchReload {
    static void invalidateOnClient(){net.minecraft.client.Minecraft.getInstance().execute(()->{EnhancedSearchCatalog.invalidate();EnhancedSearchCatalog.warmup();});}
}
