package dev.recursivecraft.minecraft;

import net.minecraft.server.level.ServerLevel;

/**
 * 配方索引期需要 {@link ServerLevel} 才能评估方块掉落（{@link BlockDrops}）。
 *
 * <p>索引的调用链（PlanningService → MinecraftRecipeIndex → UnifiedRecipeIndex → 各 support）
 * 原本没有 level 参数；为了不在 8 处调用点上做签名重构，这里用一个服务端启动时写入的提示值兜底。
 * 取值失败时各调用方都会回退到原行为，不会崩。
 */
public final class ServerLevelHint {
    private static volatile ServerLevel level;

    private ServerLevelHint() {
    }

    /** 传 null 表示清空（服务端停止时用）。 */
    public static void set(ServerLevel value) {
        level = value;
    }

    /** 可能为 null（例如单元测试、启动极早期）。 */
    public static ServerLevel get() {
        return level;
    }
}
