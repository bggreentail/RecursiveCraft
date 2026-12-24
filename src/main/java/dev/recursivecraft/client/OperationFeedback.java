package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Draw operation results above screens instead of under their opaque backgrounds. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class OperationFeedback {
    private static final OperationNoticeQueue QUEUE = new OperationNoticeQueue();
    private static OperationNoticeQueue.Notice sounded;
    private static long lastSound;

    public static void show(Component message, boolean failed) {
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) QUEUE.offer(message.getString(), failed, Util.getMillis());
        });
    }

    static void toast(Component title, Component detail) {
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player == null) return;
            net.minecraft.client.gui.components.toasts.SystemToast.addOrUpdate(mc.getToasts(),
                    net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId.PERIODIC_NOTIFICATION,
                    title, detail);
            sound(false, Util.getMillis());
        });
    }

    private static void sound(boolean failed, long now) {
        // Keep duplicate render/snapshot feedback suppressed by the notice
        // identity, while allowing a separate rapid submit to sound.
        if (now - lastSound < 5) return;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
                failed ? SoundEvents.VILLAGER_NO : SoundEvents.EXPERIENCE_ORB_PICKUP,
                failed ? 1.0F : 1.25F, .35F));
        lastSound = now;
    }

    static void notice(String key) {
        if (key == null || key.isBlank()) return;
        show(dev.recursivecraft.runtime.CraftingStorageNotice.component(key), key.startsWith("error."));
    }

    @SubscribeEvent
    public static void chat(ClientChatReceivedEvent.System event) {
        capture(event.getMessage());
    }

    public static void capture(Component message) {
        // Only our own feedback; never add sounds to other mods or player chat.
        if (message.getContents() instanceof TranslatableContents contents
                && (contents.getKey().startsWith("message.recursivecraft.")
                || contents.getKey().startsWith("error.recursivecraft.")
                || contents.getKey().startsWith("gui.recursivecraft.save_defaults_"))) {
            String key = contents.getKey();
            show(message, key.startsWith("error.") || key.endsWith("_failed")
                    || key.endsWith("_unavailable") || key.endsWith("_empty"));
        }
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (Minecraft.getInstance().player == null) {
            QUEUE.clear(); sounded = null; lastSound = 0;
        }
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.screen == null && !mc.options.hideGui) render(event.getGuiGraphics());
    }

    @SubscribeEvent
    public static void screen(ScreenEvent.Render.Post event) { render(event.getGuiGraphics()); }

    private static void render(GuiGraphics graphics) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        long now = Util.getMillis();
        var notice = QUEUE.current(now);
        if (notice == null) { sounded = null; return; }
        if (notice != sounded) {
            sounded = notice;
            sound(notice.failed(), now);
        }
        int width = Math.max(1, Math.min(360, graphics.guiWidth() - 24));
        var lines = mc.font.split(Component.literal(notice.text()), Math.max(1, width - 32));
        int height = 23 + lines.size() * 10;
        int x = (graphics.guiWidth() - width) / 2, y = 8;
        // AE 风格：浅面板 + 状态色块（不再是深面板 + 亮色标题 —— 浅面上亮色标题读不清）
        int accent = notice.failed() ? AeUi.RED : AeUi.GREEN;
        graphics.flush();
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 2000);
        AeUi.hintPanel(graphics, x, y, width, height, accent);
        graphics.drawString(mc.font, notice.failed() ? "操作未完成" : "操作提示",
                x + 16, y + 6, AeUi.TEXT, false);
        for (int i = 0; i < lines.size(); i++)
            graphics.drawString(mc.font, lines.get(i), x + 16, y + 19 + i * 10, AeUi.MUTED, false);
        graphics.flush();
        graphics.pose().popPose();
    }
}
