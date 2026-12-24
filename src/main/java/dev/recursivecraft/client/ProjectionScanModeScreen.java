package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Explicit choice preserves the original world-volume scan. */
public final class ProjectionScanModeScreen extends ProjectionPage {
    public ProjectionScanModeScreen() { super(Component.literal("结构扫描")); }
    @Override protected void init() {
        fit(280,146);backButton(ProjectionActions::back);
        addRenderableWidget(ProjectionUi.create(16,42,248,22,Component.literal("完整范围（原模式）"),b->start(false)));
        addRenderableWidget(ProjectionUi.create(16,94,248,22,Component.literal("结构本体（新模式）"),b->start(true)));
    }
    private void start(boolean precise) {
        ProjectionClientState.beginScan(precise);Minecraft.getInstance().setScreen(null);
    }
    @Override protected void renderPage(GuiGraphics g,int mx,int my,float partial) {
        ProjectionUi.frame(g,0,0,280,146,"结构扫描");
        text(g,"包含结构范围内的现有地形",16,71,AeUi.MUTED);
        text(g,"按模板过滤地形，需要支持的结构模板",16,123,AeUi.MUTED);
        super.renderPage(g,mx,my,partial);
    }
    @Override public void onClose() { ProjectionActions.back(); }
}
