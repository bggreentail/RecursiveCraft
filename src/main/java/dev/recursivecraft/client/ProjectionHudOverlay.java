package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Persistent mode status above the hotbar, including projection installed in a linker. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class ProjectionHudOverlay {
    private ProjectionHudOverlay() { }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void render(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        boolean tool=mc.player.getMainHandItem().is(ModContent.PROJECTION_HELPER.get())||mc.player.getOffhandItem().is(ModContent.PROJECTION_HELPER.get());
        if (!ProjectionInput.mode() && !tool) return;
        String text;
        if (ProjectionClientState.scanning) {
            String mode=ProjectionClientState.preciseScan?"结构本体":"完整范围";
            text=ProjectionClientState.scanBusy ? mode+"扫描中  "+ProjectionClientState.scanCompleted+" / "+ProjectionClientState.scanTotal+"  |  ESC 停止"
                    : mode+"扫描模式  |  右键结构开始扫描  |  ESC 退出";
        } else if (ProjectionClientState.selecting) {
            text = ProjectionClientState.selectionReady ? "蓝色选区" : "框选中";
        } else if (ProjectionClientState.ghostPreparing) {
            text="正在准备投影…  |  ESC 取消";
        } else if (ProjectionClientState.ghostSchematic != null) {
            text = "右键 放置  |  R 旋转  |  Ctrl+鼠标上下左右 平移  |  Ctrl+滚轮 升降  |  Ctrl+Z 撤销 / Ctrl+Y 重建";
            if (!ProjectionClientState.ghostWarning.isEmpty())
                text += "  |  兼容警告：" + ProjectionClientState.ghostWarning + "（可继续放置）";
        } else {
            text = "右键 投影菜单  |  Shift+右键结构 扫描  |  Ctrl+Z 撤销 / Ctrl+Y 重建";
        }
        GuiGraphics graphics = event.getGuiGraphics();
        int boxWidth=Math.min(360,graphics.guiWidth()-16);
        var lines=mc.font.split(net.minecraft.network.chat.Component.literal(text),boxWidth-28);
        int boxHeight=12+lines.size()*11;
        int x=(graphics.guiWidth()-boxWidth)/2,y=graphics.guiHeight()-44-boxHeight;
        if(ProjectionBuildOverlay.active())y-=38;
        // NeoForge stacks vanilla HUD layers (including chat) well above z=2000.
        graphics.flush();graphics.pose().pushPose();graphics.pose().translate(0,0,9000);
        AeUi.hintPanel(graphics,x,y,boxWidth,boxHeight,AeUi.ACCENT);
        for(int i=0;i<lines.size();i++)graphics.drawString(mc.font,lines.get(i),x+16,y+6+i*11,AeUi.TEXT,false);
        graphics.flush();graphics.pose().popPose();
    }
}
