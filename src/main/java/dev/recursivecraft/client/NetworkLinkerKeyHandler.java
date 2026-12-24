package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Opens AE2's own wireless crafting terminal through the worn or carried linker. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class NetworkLinkerKeyHandler {
    private static final PressEdge ACCELERATION_PRESS=new PressEdge();
    private NetworkLinkerKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean mine=false;while(RecursiveCraftClient.MINING_KEY.consumeClick())mine=true;
        if(mine&&minecraft.screen==null&&minecraft.player!=null)TerminalFeaturesClient.send("mining_region","hotkey","",-1);
        boolean clicked=false;while(RecursiveCraftClient.ACCELERATE_KEY.consumeClick())clicked=true;
        boolean boost=ACCELERATION_PRESS.update(ToolBagKeyHandler.down(RecursiveCraftClient.ACCELERATE_KEY),clicked);
        if (minecraft.screen != null || minecraft.player == null) {
            while(RecursiveCraftClient.OPEN_LINKER_KEY.consumeClick()) { }
            while(RecursiveCraftClient.MAGNET_KEY.consumeClick()) { }
            return;
        }
        if (RecursiveCraftClient.OPEN_LINKER_KEY.consumeClick()) {
            PacketDistributor.sendToServer(new CraftlinePayloads.OpenAeTerminal());
        }
        if (RecursiveCraftClient.MAGNET_KEY.consumeClick()) {
            PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.ToggleMagnet());
        }
        if (boost && !net.minecraft.client.gui.screens.Screen.hasControlDown()) {
            TerminalFeaturesClient.send("acceleration","boost","",0);
        }
    }
}
