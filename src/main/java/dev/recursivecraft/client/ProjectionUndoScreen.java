package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionPayloads;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Selectable, persistent history of completed projection builds. */
public final class ProjectionUndoScreen extends ProjectionPage {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());
    private List<ProjectionPayloads.HistoryEntry> entries = List.of();
    private int selected = -1;
    private int scroll;
    private int x;
    private int y;
    private int w;
    private int h;
    private Button undoButton;

    public ProjectionUndoScreen() {
        super(Component.literal("撤销"));
    }

    @Override
    protected void init() {
        fit(460,284);
        w = 460;
        h = 284;
        x = 0;
        y = 0;
        backButton(ProjectionActions::back);
        addRenderableWidget(ProjectionUi.create(x + w - 242, y + h - 36, 110, 24,
                Component.literal("撤销最近一次"), ignored -> undo("")));
        undoButton = addRenderableWidget(ProjectionUi.create(x + w - 122, y + h - 36, 108, 24,
                Component.literal("撤销选中"), ignored -> {
                    if (selected >= 0 && selected < entries.size()) undo(entries.get(selected).id());
                }));
        undoButton.active = false;
        PacketDistributor.sendToServer(new ProjectionPayloads.RequestHistory());
    }

    private void undo(String id) {
        PacketDistributor.sendToServer(new ProjectionPayloads.Undo(id));
        Minecraft.getInstance().setScreen(null);
    }

    public void updateHistory(List<ProjectionPayloads.HistoryEntry> history) {
        entries = List.copyOf(history);
        selected = Math.min(selected, entries.size() - 1);
        if (undoButton != null) undoButton.active = selected >= 0;
    }

    @Override
    protected void renderPage(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        ProjectionUi.frame(graphics,0,0,w,h,"撤销");
        graphics.drawString(font, "已记录建筑 " + entries.size() + " 个", x + w - 150, y + 15,
                AeUi.MUTED, false);
        int listX = x + 14;
        int listY = y + 52;
        int listW = w - 28;
        int listH = h - 102;
        graphics.fill(listX, listY, listX + listW, listY + listH, AeUi.SUNK);
        int rows = Math.max(1, (listH - 12) / 46);
        scroll = Math.min(scroll, Math.max(0, entries.size() - rows));
        for (int row = 0; row < rows; row++) {
            int index = scroll + row;
            if (index >= entries.size()) break;
            var entry = entries.get(index);
            int ry = listY + 6 + row * 46;
            boolean chosen = index == selected;
            boolean hovered = inside(mouseX, mouseY, listX + 6, ry, listW - 12, 40);
            graphics.fill(listX + 6, ry, listX + listW - 6, ry + 40,
                    chosen ? AeUi.ACCENT : hovered ? AeUi.FACE : AeUi.PANEL);
            if (chosen) graphics.fill(listX + 6, ry, listX + 10, ry + 40, AeUi.HILITE);
            graphics.drawString(font, font.plainSubstrByWidth(entry.name(), listW - 260),
                    listX + 17, ry + 8, chosen ? AeUi.TEXT : AeUi.TEXT, false);
            BlockPos anchor = BlockPos.of(entry.anchor());
            String detail = entry.dimension() + "  " + anchor.toShortString();
            graphics.drawString(font, font.plainSubstrByWidth(detail, listW - 260),
                    listX + 17, ry + 24, AeUi.MUTED, false);
            String right = entry.changedBlocks() + " 格  ·  " + TIME.format(Instant.ofEpochMilli(entry.createdAt()));
            graphics.drawString(font, right, listX + listW - 18 - font.width(right), ry + 15,
                    AeUi.MUTED, false);
        }
        if (entries.isEmpty()) graphics.drawCenteredString(font, "暂无可撤销的建筑记录",
                x + w / 2, listY + listH / 2, AeUi.MUTED);
        super.renderPage(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected boolean clicked(double mouseX, double mouseY, int button) {
        if (super.clicked(mouseX, mouseY, button)) return true;
        if (button == 0) {
            int listY = y + 52;
            int index = scroll + ((int) mouseY - listY - 6) / 46;
            if (inside(mouseX, mouseY, x + 20, listY + 6, w - 40, h - 114)
                    && index >= 0 && index < entries.size()) {
                selected = index;
                undoButton.active = true;
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean scrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        scroll = Math.max(0, scroll - (int) Math.signum(scrollY));
        return true;
    }

    static boolean inside(double px, double py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    @Override public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }
    @Override public void onClose() { ProjectionActions.back(); }
}
