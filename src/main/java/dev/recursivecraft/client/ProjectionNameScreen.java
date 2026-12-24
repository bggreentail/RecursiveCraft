package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionClipboardPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Existing blueprint naming dialog, opened by Ctrl+C on the frozen selection. */
public final class ProjectionNameScreen extends ProjectionPage {
    private EditBox nameBox;
    private int boxX;
    private int boxY;

    public ProjectionNameScreen() {
        super(Component.literal("保存蓝图"));
    }

    @Override
    protected void init() {
        fit(300,118);
        boxX = 0;
        boxY = 0;
        nameBox = ProjectionUi.edit( boxX + 16, boxY + 38, 268, 20, Component.literal("蓝图名称"));
        nameBox.setMaxLength(48);
        nameBox.setValue(ProjectionClientState.copyName);
        nameBox.setHint(Component.literal("输入蓝图名称"));
        addRenderableWidget(nameBox);
        addRenderableWidget(ProjectionUi.create(boxX + 16, boxY + 82, ProjectionUi.buttonWidth("保存蓝图"), 18,
                Component.literal("保存蓝图"), button -> save()));
        addRenderableWidget(ProjectionUi.create(boxX + 16 + ProjectionUi.buttonWidth("保存蓝图") + 6, boxY + 82, ProjectionUi.buttonWidth("取消"), 18,
                Component.literal("取消"), button -> cancel()));
        setInitialFocus(nameBox);
    }

    private void save() {
        if (ProjectionClientState.pointA == null || ProjectionClientState.pointB == null) return;
        String name = nameBox.getValue().trim();
        if (name.isBlank()) name = "blueprint";
        ProjectionClientState.copyName = name;
        PacketDistributor.sendToServer(new ProjectionClipboardPayloads.Action(0,
                ProjectionClientState.pointA.asLong(), ProjectionClientState.pointB.asLong(), name));
        Minecraft.getInstance().setScreen(null);
    }

    private void cancel() {
        Minecraft.getInstance().setScreen(null);
    }

    @Override public void onClose() { cancel(); }

    @Override
    protected void renderPage(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ProjectionUi.frame(graphics,0,0,300,118,"保存蓝图");
        super.renderPage(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) {
            save();
            return true;
        }
        if(keyCode==256){cancel();return true;}
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
