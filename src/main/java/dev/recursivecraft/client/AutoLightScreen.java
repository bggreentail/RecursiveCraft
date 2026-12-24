package dev.recursivecraft.client;

import dev.recursivecraft.content.MeAutoLightItem;
import dev.recursivecraft.network.UtilityItemPayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;

/** Non-consuming marker-slot configuration for the automatic light utility. */
public final class AutoLightScreen extends Screen {
    private static final int WIDTH = 246;
    private static final int HEIGHT = 250;
    private final InteractionHand hand;
    private final ItemStack source;
    private boolean enabled;
    private boolean useAe;
    private ResourceLocation light;
    private Button enabledButton;
    private Button aeButton;

    public AutoLightScreen(InteractionHand hand, ItemStack source) {
        super(Component.translatable("gui.recursivecraft.auto_light.title"));
        this.hand = hand;
        this.source = source;
        enabled = MeAutoLightItem.enabled(source);
        useAe = MeAutoLightItem.useAe(source);
        light = MeAutoLightItem.light(source);
    }

    @Override protected void init() {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        enabledButton = addRenderableWidget(AeLightButton.create(x + 14, y + 62, 104, 20,
                enabledLabel(), ignored -> {
                    enabled = !enabled;
                    enabledButton.setMessage(enabledLabel());
                    sync();
                }));
        aeButton = addRenderableWidget(AeLightButton.create(x + 128, y + 62, 104, 20,
                aeLabel(), ignored -> {
                    useAe = !useAe;
                    aeButton.setMessage(aeLabel());
                    sync();
                }));
    }

    private Component enabledLabel() {
        return Component.translatable(enabled
                ? "gui.recursivecraft.auto_light.enabled"
                : "gui.recursivecraft.auto_light.disabled");
    }
    private Component aeLabel() {
        return Component.translatable(useAe
                ? "gui.recursivecraft.auto_light.ae_on"
                : "gui.recursivecraft.auto_light.ae_off");
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // The dim layer and panel are drawn before Screen renders its widgets.
        // renderBackground is overridden below so Screen cannot blur this content
        // immediately before drawing the (otherwise crisp) buttons.
        g.fill(0, 0, width, height, 0xA0000000);
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        g.fill(x, y, x + WIDTH, y + HEIGHT, 0xFF555B70);
        g.fill(x + 3, y + 3, x + WIDTH - 3, y + HEIGHT - 3, 0xFFD2D4DC);
        g.fill(x + 4, y + 34, x + WIDTH - 4, y + 37, 0xFFFFB51C);
        g.drawString(font, title, x + 14, y + 14, 0xFF343747, false);
        g.drawString(font, Component.translatable("gui.recursivecraft.auto_light.marker"),
                x + 14, y + 93, 0xFF343747, false);
        slot(g, x + 101, y + 88);
        ItemStack marker = BuiltInRegistries.ITEM.getOptional(light)
                .orElse(Items.TORCH).getDefaultInstance();
        g.renderItem(marker, x + 102, y + 89);
        g.drawString(font, Component.translatable("gui.recursivecraft.auto_light.marker_hint"),
                x + 14, y + 115, 0xFF777B90, false);
        g.drawString(font, Component.translatable("container.inventory"),
                x + 42, y + 137, 0xFF343747, false);
        if (minecraft != null && minecraft.player != null) {
            for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++) {
                int sx = x + 42 + col * 18;
                int sy = y + 150 + row * 18;
                slot(g, sx, sy);
                g.renderItem(minecraft.player.getInventory().getItem(col + row * 9 + 9), sx + 1, sy + 1);
            }
            for (int col = 0; col < 9; col++) {
                int sx = x + 42 + col * 18;
                int sy = y + 210;
                slot(g, sx, sy);
                g.renderItem(minecraft.player.getInventory().getItem(col), sx + 1, sy + 1);
            }
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Intentionally empty. Screen.render invokes this from super.render(),
        // which is after our panel/text/items and would blur all of them while
        // leaving only the subsequently rendered widgets sharp.
    }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int x = (width - WIDTH) / 2;
        int y = (height - HEIGHT) / 2;
        if (button == 0 && minecraft != null && minecraft.player != null) {
            int slot = inventorySlot((int) mouseX, (int) mouseY, x, y);
            if (slot >= 0) {
                ItemStack candidate = minecraft.player.getInventory().getItem(slot);
                ResourceLocation id = BuiltInRegistries.ITEM.getKey(candidate.getItem());
                if (candidate.getItem() instanceof BlockItem block
                        && block.getBlock().defaultBlockState().getLightEmission() > 0) {
                    light = id;
                    sync();
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static int inventorySlot(int mouseX, int mouseY, int x, int y) {
        if (mouseX >= x + 42 && mouseX < x + 204) {
            int col = (mouseX - x - 42) / 18;
            if (mouseY >= y + 150 && mouseY < y + 204) {
                int row = (mouseY - y - 150) / 18;
                return col + row * 9 + 9;
            }
            if (mouseY >= y + 210 && mouseY < y + 228) return col;
        }
        return -1;
    }

    private void sync() {
        MeAutoLightItem.configure(source, enabled, useAe, light);
        PacketDistributor.sendToServer(new UtilityItemPayloads.ConfigureAutoLight(
                hand == InteractionHand.OFF_HAND ? 1 : 0, enabled, useAe, light.toString()));
    }

    private static void slot(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 18, y + 18, 0xFF555B70);
        g.fill(x + 1, y + 1, x + 17, y + 17, 0xFFB8BBC6);
    }
}
