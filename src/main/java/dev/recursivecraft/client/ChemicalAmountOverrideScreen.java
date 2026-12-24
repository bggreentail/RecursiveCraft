package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.PacketDistributor;

/** Numeric editor opened by middle-clicking a chemical node in the recipe tree. */
final class ChemicalAmountOverrideScreen extends Screen {
    private static final int WIDTH = 330;
    private static final int HEIGHT = 142;
    private final Screen parent;
    private final String recipe;
    private final String resource;
    private final boolean output;
    private final long currentAmount;
    private EditBox amountBox;

    ChemicalAmountOverrideScreen(
            Screen parent, String recipe, String resource, boolean output, long currentAmount) {
        super(Component.translatable("gui.recursivecraft.amount_override.title"));
        this.parent = parent;
        this.recipe = recipe;
        this.resource = resource;
        this.output = output;
        this.currentAmount = Math.max(1, currentAmount);
    }

    @Override
    protected void init() {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        amountBox = new EditBox(font, x + 18, y + 67, WIDTH - 36, 20,
                Component.translatable("gui.recursivecraft.amount_override.amount"));
        amountBox.setMaxLength(10);
        amountBox.setFilter(value -> value.isEmpty() || value.chars().allMatch(Character::isDigit));
        amountBox.setValue(Long.toString(currentAmount));
        addRenderableWidget(amountBox);
        addRenderableWidget(AeStyleButton.create(x + 18, y + 104, 138, 20,
                Component.translatable("gui.recursivecraft.amount_override.apply"), button -> apply()));
        addRenderableWidget(AeStyleButton.create(x + 174, y + 104, 138, 20,
                Component.translatable("gui.recursivecraft.amount_override.cancel"), button -> onClose()));
        setInitialFocus(amountBox);
    }

    private void apply() {
        try {
            long amount = Long.parseLong(amountBox.getValue());
            if (amount < 1 || amount > 1_000_000_000L) return;
            if (minecraft != null) minecraft.setScreen(parent);
            PacketDistributor.sendToServer(new CraftlinePayloads.UpdateRecipeAmount(
                    recipe, resource, output, amount), new CustomPacketPayload[0]);
        } catch (NumberFormatException ignored) {
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA8000000);
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        aePanel(graphics, x, y, WIDTH, HEIGHT);
        graphics.drawString(font, title, x + 18, y + 15, 0xFF66C9E8, false);
        graphics.drawString(font, Component.translatable(
                        output ? "gui.recursivecraft.amount_override.output"
                                : "gui.recursivecraft.amount_override.input"),
                x + 18, y + 34, 0xFFFFFFFF, false);
        graphics.drawString(font, Component.translatable("gui.recursivecraft.amount_override.unit"),
                x + 18, y + 50, 0xFF9EABB3, false);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
    }

    private static void aePanel(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, 0xFF11171C);
        graphics.fill(x + 2, y + 2, x + width - 2, y + height - 2, 0xFF242D34);
        graphics.fill(x + 2, y + 2, x + width - 2, y + 4, 0xFF7E909B);
        graphics.fill(x + 2, y + 2, x + 4, y + height - 2, 0xFF7E909B);
        graphics.fill(x + 2, y + height - 4, x + width - 2, y + height - 2, 0xFF070B0E);
        graphics.fill(x + width - 4, y + 2, x + width - 2, y + height - 2, 0xFF070B0E);
        graphics.fill(x + 4, y + 31, x + width - 4, y + 33, 0xFF9B59D0);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override public boolean isPauseScreen() { return false; }
}
