package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.network.MimeticToolPayloads;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid=RecursiveCraftMod.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.GAME)
public final class MimeticToolInput {
    private MimeticToolInput() { }
    private static boolean configurationPress;
    /** Own both halves of the gesture, before container/pick hotkeys see it. */
    public static boolean configurationMouse(int button, int action) {
        if(button!=GLFW.GLFW_MOUSE_BUTTON_MIDDLE)return false;
        if(action==GLFW.GLFW_RELEASE && configurationPress) {
            configurationPress=false;return true;
        }
        Minecraft mc=Minecraft.getInstance();
        if(action!=GLFW.GLFW_PRESS || mc.screen!=null || mc.player==null
                || !Screen.hasShiftDown() || !mc.player.getMainHandItem().is(ModContent.MIMETIC_TOOL.get()))return false;
        configurationPress=true;
        mc.options.keyPickItem.setDown(false);
        while(mc.options.keyPickItem.consumeClick()) { }
        PacketDistributor.sendToServer(new MimeticToolPayloads.Open(true));
        return true;
    }
    @SubscribeEvent(priority = EventPriority.HIGHEST) public static void mouse(InputEvent.MouseButton.Pre event) {
        Minecraft mc=Minecraft.getInstance();
        if(event.getButton()==GLFW.GLFW_MOUSE_BUTTON_LEFT&&event.getAction()==GLFW.GLFW_PRESS
                &&mc.screen==null&&mc.player!=null&&mc.player.getMainHandItem().is(ModContent.MIMETIC_TOOL.get())) {
            boolean selected = mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult hit
                    ? dev.recursivecraft.runtime.MimeticToolRuntime.selectBlock(mc.player,hit.getBlockPos())
                    : dev.recursivecraft.runtime.MimeticToolRuntime.select(mc.player,null);
            if(!selected)event.setCanceled(true);
        }
        if(configurationMouse(event.getButton(),event.getAction()))event.setCanceled(true);
    }
    public static void receive(MimeticToolPayloads.State state) {
        Minecraft mc=Minecraft.getInstance();
        if(mc.screen instanceof MimeticToolScreen screen&&screen.matches(state)) screen.update(state);
    }
}
