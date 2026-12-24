package dev.recursivecraft.client;

public final class ClientResourceRegistries {
    private ClientResourceRegistries() {}
    public static net.minecraft.core.HolderLookup.Provider get() {
        var client=net.minecraft.client.Minecraft.getInstance();
        return client.level==null?null:client.level.registryAccess();
    }
    /** Physical client also hosts the server: only its own thread uses client holders. */
    public static net.minecraft.core.HolderLookup.Provider currentThread() {
        var client=net.minecraft.client.Minecraft.getInstance();
        return client.isSameThread()?get():null;
    }
}
