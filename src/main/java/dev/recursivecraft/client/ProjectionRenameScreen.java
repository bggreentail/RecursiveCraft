package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Small shared naming dialog for blueprints and scanned structures. */
final class ProjectionRenameScreen extends ProjectionPage {
    private final Screen parent;
    private final boolean structure;
    private final String oldName;
    private EditBox nameBox;
    private int boxX;
    private int boxY;

    ProjectionRenameScreen(Screen parent, boolean structure, String oldName) {
        super(Component.literal(structure ? "重命名结构" : "重命名蓝图"));
        this.parent = parent;
        this.structure = structure;
        this.oldName = oldName;
    }

    @Override
    protected void init() {
        fit(300,106);
        boxX = 0;
        boxY = 0;
        nameBox = ProjectionUi.edit( boxX + 16, boxY + 40, 268, 20, title);
        nameBox.setMaxLength(64);
        String file = oldName.replace('\\', '/');
        file = file.substring(file.lastIndexOf('/') + 1);
        int extension = file.lastIndexOf('.');
        nameBox.setValue(extension > 0 ? file.substring(0, extension) : file);
        addRenderableWidget(nameBox);
        addRenderableWidget(ProjectionUi.create(boxX + 16, boxY + 76, ProjectionUi.buttonWidth("确认重命名"), 18,
                Component.literal("确认重命名"), ignored -> rename()));
        addRenderableWidget(ProjectionUi.create(boxX + 16 + ProjectionUi.buttonWidth("确认重命名") + 6, boxY + 76, ProjectionUi.buttonWidth("取消"), 18,
                Component.literal("取消"), ignored -> Minecraft.getInstance().setScreen(parent)));
        setInitialFocus(nameBox);
    }

    private void rename() {
        String next = nameBox.getValue().trim();
        if (next.isBlank()) return;
        PacketDistributor.sendToServer(new ProjectionPayloads.ManageFile(
                structure, "rename", oldName, next));
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    protected void renderPage(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ProjectionUi.frame(graphics,0,0,300,106,title.getString());
        super.renderPage(graphics, mouseX, mouseY, partialTick);
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) {
            rename();
            return true;
        }
        if(keyCode==256){Minecraft.getInstance().setScreen(parent);return true;}
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
