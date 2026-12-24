package dev.recursivecraft.client;

import com.google.gson.*;
import dev.recursivecraft.network.RecipeEditorPayloads;
import dev.recursivecraft.recipe.WorldRecipeService;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class RecipeEditorClient {
    private static JsonObject catalog;
    private RecipeEditorClient() { }
    public static void open(String selected) {
        pendingSelection = selected;
        PacketDistributor.sendToServer(new RecipeEditorPayloads.Action("open", "", 0, ""));
    }
    private static String pendingSelection = "";
    public static void receive(RecipeEditorPayloads.State state) {
        catalog = JsonParser.parseString(state.catalog()).getAsJsonObject();
        WorldRecipeService.receiveClient(catalog);
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof RecipeEditorScreen screen) screen.receive(catalog, state.message());
        else if (state.open()) { mc.setScreen(new RecipeEditorScreen(catalog, pendingSelection)); pendingSelection = ""; }
        refreshJei();
        if (!state.message().isEmpty() && mc.player != null) mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(state.message()), true);
    }
    @SubscribeEvent public static void recipesUpdated(net.neoforged.neoforge.client.event.RecipesUpdatedEvent event) {
        refreshJei();
    }
    private static void refreshJei() {
        if (!net.neoforged.fml.ModList.get().isLoaded("jei")) return;
        try { dev.recursivecraft.client.integration.jei.RecipeEditorJeiBridge.refresh(); }
        catch (RuntimeException failure) { dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Recipe editor JEI refresh failed; editor remains usable", failure); }
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        catalog = null; pendingSelection = ""; WorldRecipeService.clearClient();
        if (net.neoforged.fml.ModList.get().isLoaded("jei")) dev.recursivecraft.client.integration.jei.RecipeEditorJeiBridge.clear();
    }
}
