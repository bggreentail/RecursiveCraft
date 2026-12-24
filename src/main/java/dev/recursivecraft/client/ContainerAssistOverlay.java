package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.CraftlinePayloads;
import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keyboard-driven merchant restocking and bulk container transfer UI. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class ContainerAssistOverlay {
    private static final int GREEN = 0xFF67D68B;
    private static final int RED = 0xFFFF6770;
    private static final int TEXT = 0xFFE6EEF1;
    private static Field merchantSelection;
    private static Component feedback = Component.empty();
    private static int feedbackColor = TEXT;
    private static long feedbackUntil;

    private ContainerAssistOverlay() {
    }

    static void receive(CraftlinePayloads.ContainerAssistFeedback state) {
        Minecraft.getInstance().execute(() -> {
            String key = "message.recursivecraft.container_assist." + state.kind() + "." + state.status();
            feedback = state.kind().equals("restock")
                    ? Component.translatable(key, state.first(), state.second(), state.remaining(), state.trades())
                    : Component.translatable(key, state.first(), state.second());
            feedbackColor = state.status().equals("complete") ? GREEN
                    : state.status().equals("partial") ? 0xFFFFC45E : RED;
            feedbackUntil = System.currentTimeMillis() + 5_000L;
        });
    }

    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || screen.getFocused() instanceof EditBox) return;

        if (screen instanceof MerchantScreen merchant
                && RecursiveCraftClient.RESTOCK_KEY.matches(event.getKeyCode(), event.getScanCode())) {
            int selected = selectedOffer(merchant);
            if (selected >= 0) {
                PacketDistributor.sendToServer(new CraftlinePayloads.AutoRestockTrade(
                        merchant.getMenu().containerId, selected));
                event.setCanceled(true);
            }
            return;
        }
        if (RecursiveCraftClient.TRANSFER_KEY.matches(event.getKeyCode(), event.getScanCode())) {
            PacketDistributor.sendToServer(new CraftlinePayloads.BulkContainerTransfer(
                    screen.getMenu().containerId));
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || screen.getFocused() instanceof EditBox) return;

        if (screen instanceof MerchantScreen merchant
                && RecursiveCraftClient.RESTOCK_KEY.matchesMouse(event.getButton())) {
            int selected = selectedOffer(merchant);
            if (selected >= 0) {
                PacketDistributor.sendToServer(new CraftlinePayloads.AutoRestockTrade(
                        merchant.getMenu().containerId, selected));
                event.setCanceled(true);
            }
            return;
        }
        if (RecursiveCraftClient.TRANSFER_KEY.matchesMouse(event.getButton())) {
            PacketDistributor.sendToServer(new CraftlinePayloads.BulkContainerTransfer(
                    screen.getMenu().containerId));
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        GuiGraphics graphics = event.getGuiGraphics();
        Minecraft minecraft = Minecraft.getInstance();
        if (System.currentTimeMillis() >= feedbackUntil || feedback.getString().isEmpty()) return;
        int width = Math.min(screen.width - 32, minecraft.font.width(feedback) + 20);
        int x = (screen.width - width) / 2;
        int y = 28;
        graphics.fill(x, y, x + width, y + 22, 0xE6101920);
        graphics.fill(x, y, x + 3, y + 22, feedbackColor);
        graphics.drawCenteredString(minecraft.font, feedback, screen.width / 2, y + 7, feedbackColor);
    }

    private static int selectedOffer(MerchantScreen screen) {
        try {
            if (merchantSelection == null) {
                merchantSelection = MerchantScreen.class.getDeclaredField("shopItem");
                merchantSelection.setAccessible(true);
            }
            return merchantSelection.getInt(screen);
        } catch (ReflectiveOperationException ignored) {
            return -1;
        }
    }
}
