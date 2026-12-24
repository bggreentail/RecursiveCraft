package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * 「时间加速」的听觉反馈。
 *
 * <p><b>开启 / 升档</b>照无用之物（useless_mod）复刻：铁木琴
 * （{@code NOTE_BLOCK_IRON_XYLOPHONE}），音量 {@code 1.0}，音高
 * {@code 2^((档位-5)/12)} —— 倍率越高音越高，连按就是一段上行音阶；而且响在<b>机器那一格</b>
 * 而不是玩家身上，和参考实现一致。
 *
 * <p>拒绝与收尾那两声不是参考实现里的东西（无用之物只有「用一下」这一声），保持本模组原来的
 * 紫水晶系不变：被拒 = 共振，结束 = 轻鸣。
 */
final class AccelerationSound {
    private AccelerationSound() {
    }

    /** 参考实现（无用之物）的音高公式：{@code 2^((档位-5)/12)}，档位 1 就是 ×2。 */
    static float pitchFor(int factor) {
        int tier = Math.clamp(factor >= 2 ? Integer.numberOfTrailingZeros(factor) : 1, 1, 8);
        return (float) Math.pow(2d, (tier - 5) / 12d);
    }

    /**
     * 加速开启 / 升档：铁木琴，音高随倍率升。
     *
     * @param pos 机器所在的那一格；{@code null}（例如拖动条一次加速了多台）就退回响在玩家身上。
     */
    static void engage(int factor, BlockPos pos) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player == null) return;
        float pitch = pitchFor(factor);
        if (pos != null && minecraft.level != null) {
            // distanceDelay=true：和平铺到世界里的原版音效同一条路（参考实现走的就是服务端 playSound）。
            minecraft.level.playLocalSound(pos.getX() + .5, pos.getY() + .5, pos.getZ() + .5,
                    SoundEvents.NOTE_BLOCK_IRON_XYLOPHONE.value(), SoundSource.PLAYERS, 1f, pitch, true);
            return;
        }
        minecraft.player.playSound(SoundEvents.NOTE_BLOCK_IRON_XYLOPHONE.value(), 1f, pitch);
    }

    /** 加速请求被拒绝 / 没瞄准可加速的机器：紫水晶共振，低一点、闷一点。 */
    static void refuse() {
        play(SoundEvents.AMETHYST_BLOCK_RESONATE, .30f, .80f);
    }

    /** 加速结束 / 机器掉线：轻一点的收尾，不要盖过别的动静。 */
    static void release() {
        play(SoundEvents.AMETHYST_BLOCK_CHIME, .18f, .75f);
    }

    private static void play(SoundEvent event, float volume, float pitch) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.player != null) minecraft.player.playSound(event, volume, pitch);
    }
}
