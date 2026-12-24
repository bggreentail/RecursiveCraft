package dev.recursivecraft.client;

import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

/** Atlas/model reloads invalidate baked vertices as well as the usual screen/world lifecycle. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class ProjectionResources {
    private ProjectionResources() {}

    @SubscribeEvent
    public static void register(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new ResourceManagerReloadListener() {
            @Override public void onResourceManagerReload(ResourceManager manager) {
                MinecraftSearchReload.invalidateOnClient();
                net.minecraft.client.Minecraft.getInstance().execute(CraftlineTerminalScreen::invalidateTreeVisuals);
                SchematicGuiPreview.release();
                MycelialRenderer.releaseMeshes();
                ProjectionGhostRenderer.release();
            }
        });
    }
}
