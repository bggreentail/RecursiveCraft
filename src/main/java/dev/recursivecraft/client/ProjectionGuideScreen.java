package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

final class ProjectionGuideScreen extends ProjectionPage {
    ProjectionGuideScreen() { super(Component.literal("投影指南")); }
    @Override protected void init() { fit(312,190);backButton(this::onClose); }
    @Override public void onClose() { ProjectionActions.back(); }
    @Override protected void renderPage(GuiGraphics g,int mx,int my,float partial) {
        ProjectionUi.frame(g,0,0,312,190,"投影指南");
        String[] lines={"左键起点，移动准星预览；右键空气也可确定",
                "站在框内：Shift+滚轮调整 1 格，Alt 调整 16 格",
                "Ctrl+C 命名保存；Ctrl+X 保存并回收框内方块",
                "Ctrl+V 将最近复制或剪切内容绑定为手持投影",
                "右键放置，R 旋转；Ctrl+滚轮升降",
                "Ctrl+Z 撤销最近操作；Ctrl+Y 重做",
                "ESC 退出框选或取消预览，保留已保存的蓝图",
                "蓝图保留完整 NBT；AE 设备打包返还玩家"};
        for(int i=0;i<lines.length;i++)text(g,lines[i],10,42+i*17,AeUi.TEXT);
        super.renderPage(g,mx,my,partial);
    }
}
