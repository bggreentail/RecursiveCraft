package dev.recursivecraft.client;

import dev.recursivecraft.network.ToolBagPayloads;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/** AE-style variable-length tool storage. The visible grid scrolls instead of imposing a slot cap. */
public final class ToolBagScreen extends Screen {
    private static final int WIDTH = 390;
    private static final int HEIGHT = 330;
    private static final int BORDER = 0xFF555B70;
    private static final int FACE = 0xFFD2D4DC;
    private static final int PANEL = 0xFFC1C4CE;
    private static final int TEXT = 0xFF343747;
    private static final int MUTED = 0xFF777B90;
    private static final int AMBER = 0xFFFFB51C;
    private static final int GREEN = 0xFF31A66A;
    private static final int EXTRA_COLS = 10;
    private static final int EXTRA_ROWS = 4;
    private ToolBagPayloads.State state;
    private int extraScroll;
    private Button autoButton;
    private Button priorityButton;

    public ToolBagScreen(ToolBagPayloads.State state) {
        super(Component.translatable("gui.recursivecraft.tool_bag.title"));
        this.state = state;
    }

    public UUID id() { return state.id(); }

    public void update(ToolBagPayloads.State state) {
        this.state = state;
        extraScroll = Math.min(extraScroll, maxExtraScroll());
        if (autoButton != null) autoButton.setMessage(autoLabel());
        if (priorityButton != null) priorityButton.setMessage(priorityLabel());
    }

    @Override protected void init() {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        autoButton = addRenderableWidget(AeLightButton.create(x + 14, y + 40, 173, 20,
                autoLabel(), ignored -> send("auto", -1, -1)));
        priorityButton = addRenderableWidget(AeLightButton.create(x + 203, y + 40, 173, 20,
                priorityLabel(), ignored -> send("priority", -1, -1)));
    }

    private Component autoLabel() {
        return Component.translatable(state.autoSwitch()
                ? "gui.recursivecraft.tool_bag.auto_on"
                : "gui.recursivecraft.tool_bag.auto_off");
    }
    private Component priorityLabel() {
        return Component.translatable(switch (state.priority()) {
            case 1 -> "gui.recursivecraft.tool_bag.priority_silk";
            case 2 -> "gui.recursivecraft.tool_bag.priority_fortune";
            default -> "gui.recursivecraft.tool_bag.priority_none";
        });
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA0000000);
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        panel(g, x, y, WIDTH, HEIGHT);
        g.drawString(font, title, x + 14, y + 14, TEXT, false);
        g.fill(x + 4, y + 32, x + WIDTH - 4, y + 35, AMBER);

        g.drawString(font, Component.translatable("gui.recursivecraft.tool_bag.fixed"),
                x + 16, y + 69, TEXT, false);
        int fixedX = x + 143;
        ItemStack[] ghosts = { new ItemStack(Items.WOODEN_SWORD), new ItemStack(Items.WOODEN_PICKAXE),
                new ItemStack(Items.WOODEN_AXE), new ItemStack(Items.WOODEN_HOE),
                new ItemStack(Items.WOODEN_SHOVEL) };
        for (int index = 0; index < 5; index++) {
            int sx = fixedX + index * 22;
            bagSlot(g, sx, y + 64, index == state.selected());
            ItemStack value = index < state.fixed().size() ? state.fixed().get(index) : ItemStack.EMPTY;
            if (value.isEmpty()) {
                g.setColor(0.42F, 0.42F, 0.42F, 0.28F);
                g.renderItem(ghosts[index], sx + 2, y + 66);
                g.setColor(1F, 1F, 1F, 1F);
            } else {
                g.renderItem(value, sx + 2, y + 66);
                g.renderItemDecorations(font, value, sx + 2, y + 66);
            }
        }

        g.drawString(font, Component.translatable(
                "gui.recursivecraft.tool_bag.extra", state.extras().size()),
                x + 16, y + 93, TEXT, false);
        g.drawString(font, Component.translatable("gui.recursivecraft.tool_bag.favorite_hint"),
                x + 190, y + 93, MUTED, false);
        card(g, x + 14, y + 106, 188, 80);
        int start = extraScroll * EXTRA_COLS;
        Set<Integer> favorites = Set.copyOf(state.favorites());
        for (int row = 0; row < EXTRA_ROWS; row++) for (int col = 0; col < EXTRA_COLS; col++) {
            int extra = start + row * EXTRA_COLS + col;
            int sx = x + 18 + col * 18;
            int sy = y + 110 + row * 18;
            bagSlot(g, sx, sy, state.selected() == 5 + extra);
            if (extra >= state.extras().size()) continue;
            ItemStack value = state.extras().get(extra);
            if (!value.isEmpty()) {
                g.renderItem(value, sx + 1, sy + 1);
                g.renderItemDecorations(font, value, sx + 1, sy + 1);
            }
            if (favorites.contains(extra)) g.drawString(font, "★", sx + 10, sy, AMBER, true);
        }
        int totalRows = Math.max(1, (state.extras().size() + EXTRA_COLS - 1) / EXTRA_COLS);
        g.drawString(font, (extraScroll + 1) + "/" + totalRows,
                x + 208, y + 112, MUTED, false);
        g.drawWordWrap(font, Component.translatable("gui.recursivecraft.tool_bag.instructions"),
                x + 218, y + 132, 154, MUTED);

        g.drawString(font, Component.translatable("container.inventory"), x + 104, y + 199, TEXT, false);
        if (minecraft != null && minecraft.player != null) {
            for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++) {
                int slot = col + row * 9 + 9;
                int sx = x + 104 + col * 18;
                int sy = y + 212 + row * 18;
                bagSlot(g, sx, sy, false);
                ItemStack value = minecraft.player.getInventory().getItem(slot);
                g.renderItem(value, sx + 1, sy + 1);
                g.renderItemDecorations(font, value, sx + 1, sy + 1);
            }
            for (int col = 0; col < 9; col++) {
                int sx = x + 104 + col * 18;
                int sy = y + 273;
                bagSlot(g, sx, sy, false);
                ItemStack value = minecraft.player.getInventory().getItem(col);
                g.renderItem(value, sx + 1, sy + 1);
                g.renderItemDecorations(font, value, sx + 1, sy + 1);
            }
        }
        g.drawCenteredString(font, Component.translatable("gui.recursivecraft.tool_bag.dynamic_slots"),
                x + WIDTH / 2, y + 306, GREEN);
        super.render(g, mouseX, mouseY, partialTick);
        ItemStack hovered = hoveredBag(mouseX, mouseY, x, y);
        if (hovered.isEmpty()) hovered = hoveredInventory(mouseX, mouseY, x, y);
        if (!hovered.isEmpty()) g.renderTooltip(font, hovered, mouseX, mouseY);
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) { }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        int fixed = fixedAt(mouseX, mouseY, x, y);
        if (fixed >= 0) {
            if (button == 0) send("extract", fixed, -1);
            else if (button == 1) send("activate", fixed, -1);
            return true;
        }
        int extra = extraAt(mouseX, mouseY, x, y);
        if (extra >= 0 && extra < state.extras().size()) {
            if (button == 2) send("favorite", extra, -1);
            else if (button == 0) send("extract", 5 + extra, -1);
            else if (button == 1) send("activate", 5 + extra, -1);
            return true;
        }
        if (button == 0) {
            int inventory = inventoryAt(mouseX, mouseY, x, y);
            if (inventory >= 0) {
                send("insert", -1, inventory);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override public boolean mouseScrolled(
            double mouseX, double mouseY, double scrollX, double scrollY) {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        if (mouseX >= x + 14 && mouseX < x + 214 && mouseY >= y + 100 && mouseY < y + 194) {
            extraScroll = net.minecraft.util.Mth.clamp(extraScroll - (int) Math.signum(scrollY),
                    0, maxExtraScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private int maxExtraScroll() {
        return Math.max(0, (state.extras().size() + EXTRA_COLS - 1) / EXTRA_COLS - EXTRA_ROWS);
    }

    private void send(String action, int index, int playerSlot) {
        PacketDistributor.sendToServer(new ToolBagPayloads.Action(
                state.id(), action, index, playerSlot));
    }

    private ItemStack hoveredBag(double mx, double my, int x, int y) {
        int fixed = fixedAt(mx, my, x, y);
        if (fixed >= 0 && fixed < state.fixed().size()) return state.fixed().get(fixed);
        int extra = extraAt(mx, my, x, y);
        return extra >= 0 && extra < state.extras().size() ? state.extras().get(extra) : ItemStack.EMPTY;
    }
    private ItemStack hoveredInventory(double mx, double my, int x, int y) {
        int slot = inventoryAt(mx, my, x, y);
        return slot >= 0 && minecraft != null && minecraft.player != null
                ? minecraft.player.getInventory().getItem(slot) : ItemStack.EMPTY;
    }
    private static int fixedAt(double mx, double my, int x, int y) {
        if (my < y + 64 || my >= y + 84 || mx < x + 143 || mx >= x + 253) return -1;
        int index = ((int) mx - x - 143) / 22;
        return index >= 0 && index < 5 ? index : -1;
    }
    private int extraAt(double mx, double my, int x, int y) {
        if (mx < x + 18 || mx >= x + 198 || my < y + 110 || my >= y + 182) return -1;
        int col = ((int) mx - x - 18) / 18;
        int row = ((int) my - y - 110) / 18;
        return extraScroll * EXTRA_COLS + row * EXTRA_COLS + col;
    }
    private static int inventoryAt(double mx, double my, int x, int y) {
        if (mx < x + 104 || mx >= x + 266) return -1;
        int col = ((int) mx - x - 104) / 18;
        if (my >= y + 212 && my < y + 266) {
            int row = ((int) my - y - 212) / 18;
            return col + row * 9 + 9;
        }
        if (my >= y + 273 && my < y + 291) return col;
        return -1;
    }
    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BORDER);
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, FACE);
    }
    private static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, BORDER);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, PANEL);
    }
    private static void bagSlot(GuiGraphics g, int x, int y, boolean selected) {
        g.fill(x, y, x + 18, y + 18, selected ? GREEN : BORDER);
        g.fill(x + 1, y + 1, x + 17, y + 17, selected ? 0xFFD9F0E3 : 0xFFB8BBC6);
    }
}
