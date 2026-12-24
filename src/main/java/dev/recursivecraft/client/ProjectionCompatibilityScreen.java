package dev.recursivecraft.client;

import dev.recursivecraft.schematic.SchematicCompatibility;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Non-blocking compatibility details: the selected blueprint can still be placed. */
final class ProjectionCompatibilityScreen extends ProjectionPage {
    private final ProjectionBrowserScreen previous;
    private final SchematicCompatibility.Report report;
    private int scroll;

    ProjectionCompatibilityScreen(ProjectionBrowserScreen previous, SchematicCompatibility.Report report) {
        super(Component.literal("投影兼容性"));
        this.previous = previous;
        this.report = report;
    }

    @Override protected void init() {
        fit(420,250);
        backButton(this::onClose);
        addRenderableWidget(ProjectionUi.create(318,220,ProjectionUi.buttonWidth("返回投影"),18,
                Component.literal("返回投影"),b->onClose()));
    }

    @Override protected void renderPage(GuiGraphics g,int mx,int my,float partial) {
        ProjectionUi.frame(g,0,0,420,250,title.getString());
        text(g,"此文件仍可投影；缺失方块会跳过，不会放置占位方块。",12,32,AeUi.TEXT);
        if(report!=null&&report.crossVersion())
            text(g,"跨版本：数据版本 " + report.sourceDataVersion() + " → " + report.currentDataVersion(),12,52,0xFF995000);
        else text(g,"来源版本：与当前一致或文件未提供版本号",12,52,AeUi.MUTED);
        int missing=report==null?0:report.missingBlocks().size();
        text(g,"缺失模组方块："+missing+" 种",12,72,missing>0?0xFF9A3B22:AeUi.TEXT);
        AeUi.wellFrame(g,10,90,400,120);
        if(missing==0)text(g,"未检测到缺失方块 ID",18,100,AeUi.MUTED);
        else for(int row=0;row<8&&row+scroll<missing;row++)
            text(g,font.plainSubstrByWidth(report.missingBlocks().get(row+scroll),376),18,100+row*13,AeUi.TEXT);
        AeUi.wellScrollbar(g,10,90,400,120,8,scroll,missing);
        super.renderPage(g,mx,my,partial);
    }

    @Override protected boolean scrolled(double x,double y,double dx,double dy) {
        scroll=Math.clamp(scroll-(int)Math.signum(dy),0,Math.max(0,(report==null?0:report.missingBlocks().size())-8));
        return true;
    }

    @Override public void onClose() { Minecraft.getInstance().setScreen(previous); }
}
