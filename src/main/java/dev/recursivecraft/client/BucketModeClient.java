package dev.recursivecraft.client;

import dev.recursivecraft.network.BucketModePayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class BucketModeClient {
    private static boolean active,placing,used;private static String fluid="";
    public static boolean active(){return active;}
    static void receive(BucketModePayloads.State state){active=state.active();placing=state.placing();fluid=state.fluid();if(!active)used=false;}
    static void begin(){
        if(RegionClientState.isDemagnetSelecting()||RegionClientState.isAccelSelecting()||RegionClientState.isMiningSelecting()||!RegionClientState.managingFeature().isEmpty())TerminalFeaturesClient.exitRegionMode();
        send("begin");
    }
    private static void send(String action){PacketDistributor.sendToServer(new BucketModePayloads.Action(action));}
    private static void exit(){active=false;used=false;send("exit");RegionSounds.close();}
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut e){active=false;used=false;fluid="";}
    private static net.minecraft.client.gui.screens.Screen lastTerminal;
    @SubscribeEvent public static void tick(ClientTickEvent.Post e){
        var mc=Minecraft.getInstance();if(!mc.options.keyUse.isDown())used=false;
        if(!active || !(mc.screen instanceof appeng.client.gui.me.common.MEStorageScreen<?>)) {lastTerminal=null;return;}
        if(mc.screen!=lastTerminal) {lastTerminal=mc.screen;NetworkLinkerUpgradeClient.open("fluid");}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void interact(InputEvent.InteractionKeyMappingTriggered e){
        if(MossBusLinkClient.capturing()||e.isUseItem()&&MossBusLinkClient.claimsUse())return;
        var mc=Minecraft.getInstance();if(!active||mc.player==null||mc.screen!=null||!e.isUseItem())return;
        e.setCanceled(true);e.setSwingHand(false);
        if(e.getHand()==InteractionHand.MAIN_HAND&&!used){used=true;send("use");}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void scroll(InputEvent.MouseScrollingEvent e){
        if(MossBusLinkClient.blocksOtherInput())return;
        var mc=Minecraft.getInstance();if(!active||mc.player==null||mc.screen!=null||!mc.player.isShiftKeyDown()||e.getScrollDeltaY()==0)return;
        e.setCanceled(true);send(placing?"absorb":"place");UpgradeClickSound.play();
    }
    @SubscribeEvent public static void key(InputEvent.Key e){
        if(MossBusLinkClient.blocksOtherInput())return;
        var mc=Minecraft.getInstance();if(active&&mc.screen==null&&e.getAction()==GLFW.GLFW_PRESS&&e.getKey()==GLFW.GLFW_KEY_ESCAPE){
            RegionSounds.open();mc.setScreen(new RegionExitScreen(Component.literal("退出桶模式"),Component.literal("是否结束当前桶操作？"),Component.literal("继续操作"),BucketModeClient::exit));
        }
    }
    @SubscribeEvent public static void opening(ScreenEvent.Opening e){
        if(MossBusLinkClient.blocksOtherInput())return;if(active&&e.getNewScreen() instanceof PauseScreen)e.setCanceled(true);}
    @SubscribeEvent public static void hud(RenderGuiEvent.Post e){
        if(MossBusLinkClient.blocksOtherInput())return;
        var mc=Minecraft.getInstance();if(!active||mc.player==null||mc.options.hideGui||mc.screen!=null)return;
        var g=e.getGuiGraphics();int width=Math.min(410,g.guiWidth()-16),x=(g.guiWidth()-width)/2,y=g.guiHeight()-83;
        AeUi.hintPanel(g,x,y,width,34,AeUi.ACCENT);
        String name=fluid.isBlank()?"未选择流体":CraftlineTerminalScreen.resourceName(fluid).getString();
        JoinedUpgradeSidecar.drawText(g,mc.font.plainSubstrByWidth("桶模式 · "+(placing?"放置液体":"吸收液体")+" · "+name,width-16),x+8,y+5,AeUi.TEXT);
        JoinedUpgradeSidecar.drawText(g,mc.font.plainSubstrByWidth("右键操作 · Shift+滚轮切换 · Shift+右键注入 1000 mB · ESC 退出",width-16),x+8,y+20,AeUi.MUTED);
    }
}
