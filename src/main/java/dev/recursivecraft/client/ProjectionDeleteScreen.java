package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** File deletion is explicit and the default focus stays on cancel. */
final class ProjectionDeleteScreen extends ProjectionPage {
    private final Screen parent;private final String file;private final Runnable delete;
    ProjectionDeleteScreen(Screen parent,String file,Runnable delete){super(Component.literal("删除蓝图"));this.parent=parent;this.file=file;this.delete=delete;}
    @Override protected void init(){fit(280,112);backButton(this::onClose);
        var cancel=addRenderableWidget(ProjectionUi.create(8,82,ProjectionUi.buttonWidth("取消"),18,Component.literal("取消"),b->onClose()));setInitialFocus(cancel);
        addRenderableWidget(ProjectionUi.create(218,82,54,18,Component.literal("删除"),b->{delete.run();onClose();}));}
    @Override protected void renderPage(GuiGraphics g,int mx,int my,float p){ProjectionUi.frame(g,0,0,280,112,"删除蓝图");text(g,font.plainSubstrByWidth(file,264),8,42,AeUi.TEXT);text(g,"删除文件后无法恢复",8,60,AeUi.MUTED);super.renderPage(g,mx,my,p);}
    @Override public void onClose(){Minecraft.getInstance().setScreen(parent);}
}
