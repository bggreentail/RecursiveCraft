package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.ToolBagPayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class ToolBagKeyHandler {
    private static final PressEdge PRESS=new PressEdge();
    static boolean down(){return down(RecursiveCraftClient.TOOL_BAG_KEY);}
    static boolean down(net.minecraft.client.KeyMapping mapping){
        var mc=Minecraft.getInstance();var key=mapping.getKey();long window=mc.getWindow().getWindow();
        if(key.getType()==com.mojang.blaze3d.platform.InputConstants.Type.MOUSE)
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(window,key.getValue())==org.lwjgl.glfw.GLFW.GLFW_PRESS;
        return key.getValue()>=0&&com.mojang.blaze3d.platform.InputConstants.isKeyDown(window,key.getValue());
    }
    private ToolBagKeyHandler() { }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean clicked=false;while(RecursiveCraftClient.TOOL_BAG_KEY.consumeClick())clicked=true;
        boolean open=PRESS.update(down(),clicked);
        if(minecraft.player==null){ToolUpgradeClient.clear();return;}
        if (minecraft.screen != null || minecraft.player == null) return;
        if (open) {
            ToolUpgradeClient.wheelPending=true;
            TerminalFeaturesClient.send("tools","wheel","",0);
        }
    }
}
