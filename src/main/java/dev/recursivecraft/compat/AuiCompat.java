package dev.recursivecraft.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/**
 * ApricityUI（晴雪UI）集成门控。
 *
 * <p>本类**不 import 任何 {@code com.sighs.apricityui.*}**，这是「装了才有、没装不崩」的
 * 关键：只有执行到 {@link #openAutoFarm} 里那一行时，JVM 才去加载
 * {@link dev.recursivecraft.compat.aui.AuiFarmScreens}——没装 AUI 的整合包（比如 ATM10）
 * 永远不会加载那个类，也就永远见不到 {@code NoClassDefFoundError}。
 *
 * <p>与 {@link SimulationBridges} 是同一个套路（那边用 {@code ModList.isLoaded}
 * 门控 HNN 的懒加载）。
 */
public final class AuiCompat {
    private static final boolean AVAILABLE = ModList.get().isLoaded("apricityui");

    private AuiCompat() { }

    /** 当前实例是否装了 ApricityUI。 */
    public static boolean available() { return AVAILABLE; }

    /**
     * 用 AUI 页面打开自动种植站。
     *
     * @return true 已用 AUI 打开；false 没装 AUI（调用方应回退原生菜单）
     */
    public static boolean openAutoFarm(ServerPlayer player, BlockPos pos) {
        if (!AVAILABLE) return false;
        return dev.recursivecraft.compat.aui.AuiFarmScreens.openAutoFarm(player, pos);
    }
}
