package dev.recursivecraft.compat.aui;

import com.sighs.apricityui.ApricityUI;
import com.sighs.apricityui.network.handler.BindingBuilder;
import dev.recursivecraft.network.AutoFarmUiPayloads;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/**
 * 自动种植站的 ApricityUI 开屏逻辑。
 *
 * <p>本类引用 {@code com.sighs.apricityui.*}，**只允许经
 * {@link dev.recursivecraft.compat.AuiCompat#openAutoFarm} 在确认装载后才加载**。
 *
 * <p>页面逻辑路径 {@code screens/auto_farm.html} 对应资源
 * {@code assets/apricityui/apricity/screens/auto_farm.html}（APUI 逻辑路径不带
 * {@code assets} 前缀，无命名空间时默认命名空间就是 {@code apricityui}）。
 *
 * <p>绑定顺序很关键：{@code blockEntity(pos)} 必须排在 {@code player()} 前面——第一个
 * 非玩家容器就是 shift-click 的主容器，只有这样背包里 shift 一下才会进机器而不是反过来。
 */
public final class AuiFarmScreens {
    /** 页面逻辑路径。 */
    public static final String AUTO_FARM_PAGE = "screens/auto_farm.html";

    private AuiFarmScreens() { }

    /**
     * 打开 AUI 版自动种植站页面。
     *
     * @return true 已开屏；false 开屏失败（调用方回退原生菜单）
     */
    public static boolean openAutoFarm(ServerPlayer player, BlockPos pos) {
        try {
            ApricityUI.menu(player, AUTO_FARM_PAGE)
                    .bind(binding -> ((BindingBuilder.BindingStep) binding)
                            .blockEntity(pos)
                            .player());
        } catch (RuntimeException error) {
            com.sighs.apricityui.ApricityUI.LOGGER.warn(
                    "recursivecraft: 自动种植站的 AUI 页面打开失败，回退原生界面", error);
            return false;
        }
        // AUI 菜单不向客户端暴露方块坐标，这里补一个 Link 包把坐标告诉这一个客户端，
        // 客户端的页面桥才知道该往哪台机器发 Probe。
        AutoFarmUiPayloads.link(player, pos);
        return true;
    }
}
