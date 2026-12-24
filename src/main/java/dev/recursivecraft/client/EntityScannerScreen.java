package dev.recursivecraft.client;

import dev.recursivecraft.network.EntityScanPayloads;
import dev.recursivecraft.network.EntityScanPayloads.ScanView;
import dev.recursivecraft.network.EntityScanPayloads.LootTableView;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Compact AE-style inspection screen opened by the handheld entity scanner. */
public final class EntityScannerScreen extends Screen {
    private static final int WIDTH = 286;
    private static final int HEIGHT = 390;
    private static final int TEXT = 0xFF383A50;
    private static final int MUTED = 0xFF6B7085;
    private static final int CYAN = 0xFF20BFD9;
    private static final int BORDER = 0xFF565B74;
    private static final int FACE = 0xFFD0D1D9;
    private final EntityScanPayloads.State state;

    public EntityScannerScreen(EntityScanPayloads.State state) {
        super(Component.translatable("gui.recursivecraft.entity_scanner.title"));
        this.state = state;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0x70000000);
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.fill(x + 3, y + 3, x + WIDTH - 3, y + 29, 0xFFD8D9E0);
        graphics.fill(x + 3, y + 28, x + WIDTH - 3, y + 30, CYAN);
        graphics.drawString(font, title, x + 12, y + 11, TEXT, false);

        ScanView focus = state.lootFocus() ? null : focus();
        LootTableView lootFocus = state.lootFocus() ? focusLoot() : null;
        card(graphics, x + 8, y + 36, WIDTH - 16, 126);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.entity_scanner.target"),
                x + 16, y + 44, TEXT, false);
        if (focus == null && lootFocus == null) {
            graphics.drawCenteredString(font,
                    Component.translatable("gui.recursivecraft.entity_scanner.empty"),
                    x + WIDTH / 2, y + 96, MUTED);
        } else if (lootFocus != null) {
            slot(graphics, x + 19, y + 65, 66, 76);
            graphics.pose().pushPose();
            graphics.pose().translate(x + 35, y + 86, 0);
            graphics.pose().scale(2F, 2F, 1F);
            graphics.renderItem(lootFocus.icon(), 0, 0);
            graphics.pose().popPose();
            detail(graphics, x + 96, y + 64,
                    "gui.recursivecraft.entity_scanner.name", lootFocus.name());
            detail(graphics, x + 96, y + 84,
                    "gui.recursivecraft.entity_scanner.source_block", lootFocus.sourceBlock());
            detail(graphics, x + 96, y + 104,
                    "gui.recursivecraft.entity_scanner.kind",
                    Component.translatable("gui.recursivecraft.entity_scanner.structure_loot").getString());
            detail(graphics, x + 96, y + 124,
                    "gui.recursivecraft.entity_scanner.loot_table", lootFocus.lootTable());
        } else {
            slot(graphics, x + 19, y + 65, 66, 76);
            graphics.pose().pushPose();
            graphics.pose().translate(x + 35, y + 86, 0);
            graphics.pose().scale(2F, 2F, 1F);
            graphics.renderItem(focus.icon(), 0, 0);
            graphics.pose().popPose();
            detail(graphics, x + 96, y + 64, "gui.recursivecraft.entity_scanner.name", focus.name());
            detail(graphics, x + 96, y + 84, "gui.recursivecraft.entity_scanner.id", focus.type());
            detail(graphics, x + 96, y + 104, "gui.recursivecraft.entity_scanner.variant", focus.variant());
            detail(graphics, x + 96, y + 124, "gui.recursivecraft.entity_scanner.loot_table", focus.lootTable());
        }

        card(graphics, x + 8, y + 168, WIDTH - 16, 78);
        graphics.drawString(font, Component.translatable(state.lootFocus()
                        ? "gui.recursivecraft.entity_scanner.loot_library"
                        : "gui.recursivecraft.entity_scanner.same_name"),
                x + 16, y + 176, TEXT, false);
        if (lootFocus != null) {
            List<LootTableView> entries = state.lootTables().stream().limit(3).toList();
            for (int row = 0; row < entries.size(); row++) {
                LootTableView scan = entries.get(row);
                int rowY = y + 192 + row * 17;
                graphics.renderItem(scan.icon(), x + 18, rowY - 4);
                graphics.drawString(font, clipped(scan.name() + " · " + scan.lootTable(), 220),
                        x + 39, rowY, scan.key().equals(lootFocus.key()) ? CYAN : TEXT, false);
            }
        } else if (focus != null) {
            List<ScanView> variants = state.scans().stream()
                    .filter(scan -> scan.name().equals(focus.name())).limit(3).toList();
            for (int row = 0; row < variants.size(); row++) {
                ScanView scan = variants.get(row);
                int rowY = y + 192 + row * 17;
                graphics.renderItem(scan.icon(), x + 18, rowY - 4);
                graphics.drawString(font, clipped(scan.name() + " · " + scan.variant(), 220),
                        x + 39, rowY, scan.key().equals(focus.key()) ? CYAN : TEXT, false);
            }
        }

        card(graphics, x + 8, y + 252, WIDTH - 16, 100);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.loot_preview"),
                x + 16, y + 260, TEXT, false);
        List<EntityScanPayloads.LootView> preview = lootFocus != null
                ? lootFocus.loot() : focus != null ? focus.loot() : List.of();
        if (!preview.isEmpty()) {
            int shown = Math.min(9, preview.size());
            for (int index = 0; index < shown; index++) {
                int column = index % 3;
                int row = index / 3;
                var drop = preview.get(index);
                int cellX = x + 16 + column * 84;
                int cellY = y + 279 + row * 22;
                graphics.renderItem(drop.stack(), cellX, cellY - 4);
                graphics.drawString(font,
                        String.format(Locale.ROOT, "%.1f%%", drop.probabilityPpm() / 10_000F),
                        cellX + 19, cellY + 1, MUTED, false);
            }
        }
        card(graphics, x + 8, y + 358, WIDTH - 16, 23);
        graphics.drawCenteredString(font, Component.translatable(
                        "gui.recursivecraft.entity_scanner.synced_counts",
                        state.scans().size(), state.lootTables().size()),
                x + WIDTH / 2, y + 365, CYAN);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) { }

    private ScanView focus() {
        for (ScanView scan : state.scans()) if (scan.key().equals(state.focus())) return scan;
        return state.scans().isEmpty() ? null : state.scans().get(state.scans().size() - 1);
    }

    private LootTableView focusLoot() {
        for (LootTableView scan : state.lootTables()) {
            if (scan.key().equals(state.focus())) return scan;
        }
        return state.lootTables().isEmpty()
                ? null : state.lootTables().get(state.lootTables().size() - 1);
    }

    private void detail(GuiGraphics graphics, int x, int y, String key, String value) {
        graphics.drawString(font, Component.translatable(key), x, y, MUTED, false);
        graphics.drawString(font, clipped(value, 166), x, y + 9, TEXT, false);
    }

    private String clipped(String value, int width) { return font.plainSubstrByWidth(value, width); }

    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BORDER);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, FACE);
        g.fill(x + 2, y + 2, x + w - 2, y + 4, 0xFFF4F5F8);
    }

    private static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF73778D);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFFC8CAD3);
    }

    private static void slot(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF565B74);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0xFF111722);
        g.fill(x + 2, y + 2, x + w - 2, y + 4, CYAN);
    }
}
