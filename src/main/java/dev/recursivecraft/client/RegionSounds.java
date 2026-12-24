package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

final class RegionSounds {
    private static long last;

    private RegionSounds() {
    }

    /** 准星落到一条选区上 —— 轻到只有自己听得见的那一下。 */
    static void pick() {
        play(SoundEvents.UI_BUTTON_CLICK.value(), 1.8F, 0.20F, 90L);
    }

    /** 记下一个角。 */
    static void corner() {
        play(SoundEvents.UI_BUTTON_CLICK.value(), 1.25F, 0.35F, 40L);
    }

    /**
     * **Shift + 滚轮 改一格形状**：涨一格音高一点、缩一格低一点。
     *
     * <p>一滚一响（去抖 35ms）：这条手势本身就是"连滚多格"，所以不合并、也不另配提示条，
     * 声音就是它的实时反馈；只有**改不动**（到极限 / 不站在选区里）才走失败提示。
     */
    static void step(boolean grow) {
        play(SoundEvents.UI_BUTTON_CLICK.value(), grow ? 1.45F : 1.05F, 0.30F, 35L);
    }

    /** 打开面板（设置 / 列表 / 删除确认 / 世界管理）。 */
    static void open() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.55F, 0.25F, 60L);
    }

    /** 收起面板 / 退出模式。 */
    static void close() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 0.85F, 0.18F, 60L);
    }

    /** 确定框选 / 选区建好。 */
    static void confirm() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, 1.15F, 0.35F, 60L);
    }

    static void refuse() {
        play(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.80F, 0.30F, 60L);
    }

    private static void play(SoundEvent event, float pitch, float volume, long debounceMillis) {
        long now = System.nanoTime();
        if (now - last < debounceMillis * 1_000_000L) return;
        last = now;
        Minecraft.getInstance().getSoundManager().play(
                SimpleSoundInstance.forUI(event, pitch, volume));
    }
}
