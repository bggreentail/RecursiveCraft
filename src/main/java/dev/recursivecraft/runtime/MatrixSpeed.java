package dev.recursivecraft.runtime;

import dev.recursivecraft.data.TerminalProgressionData;
import java.math.BigInteger;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;

/**
 * 逻辑矩阵的「成长倍率」。
 *
 * <p>合成速度是 {@code (逻辑矩阵数 + 1) × 每矩阵合成次数}（见
 * {@link TerminalProgressionData.Profile#operations()}）。
 *
 * <p>**自动合成时工作机器的产物回传速度**吃同一个逻辑矩阵因子：机器一边收料一边产出，若回传
 * 停在固定值上，产物就会堆在机器自己的输出缓冲里（那些缓冲都有上限），表现为「机器明明产得动，
 * 产物却回不了网络」——合成与投料都随矩阵提速了，回传必须同步跟上，否则卡瓶颈就在这里。
 * 实际回传上限 = {@code 配置基准(orderMachineReturnBase) × (逻辑矩阵数 + 1)}，见
 * {@code OrderService} 收集工作机器产物时算出的 {@code returnLimit}。
 *
 * <p>注意与本模组**自己**的机器（区块采矿机 / 战利品制造器 / 自动种植站）区分开：那几台是
 * 「本模组机器」，回传速度吃的是**加速卡**（{@code installedSpeedCards()}）；本类只服务**工作机器**。
 */
public final class MatrixSpeed {
    private MatrixSpeed() {
    }

    /** {@code (逻辑矩阵数 + 1)}。查不到玩家 / 网络时按 1 计——即不加成，保持机器原有手感。 */
    public static long multiplier(MinecraftServer server, UUID owner, GlobalPos anchor) {
        if (server == null || owner == null || anchor == null) return 1L;
        BigInteger matrices = TerminalProgressionData.get(server).profile(owner, anchor).matrices;
        return matrices.max(BigInteger.ZERO).add(BigInteger.ONE)
                .min(BigInteger.valueOf(Integer.MAX_VALUE)).longValue();
    }

    /** {@code base × 倍率}，按 {@code int} 饱和。倍率至少按 1 计，绝不会把上限压成 0。 */
    public static int scale(int base, long multiplier) {
        if (base <= 0) return 0;
        long factor = Math.max(1L, multiplier);
        long scaled = base > Long.MAX_VALUE / factor ? Long.MAX_VALUE : base * factor;
        return (int) Math.min(Integer.MAX_VALUE, scaled);
    }
}
