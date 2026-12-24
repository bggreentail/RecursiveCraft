package dev.recursivecraft.compat;

import net.neoforged.fml.ModList;

/**
 * 桥接层入口。
 *
 * <p>HNN 实现类只在本类的方法体内部、且 {@code isLoaded} 成立时才被解析——这是
 * 「装了才有、没装不崩」的关键：JVM 只在执行到那一行时才会去加载
 * {@code compat.hnn} 下的类。
 */
public final class SimulationBridges {
    private static volatile ISimulationBridge instance;

    private SimulationBridges() {
    }

    /** HNN 是否已装载。 */
    public static boolean available() {
        return ModList.get().isLoaded("hostilenetworks");
    }

    /** 取全局桥接实现；未装 HNN 时返回空实现。 */
    public static ISimulationBridge get() {
        ISimulationBridge local = instance;
        if (local == null) {
            local = available()
                    ? dev.recursivecraft.compat.hnn.HnnSimulationBridge.create()
                    : ISimulationBridge.EMPTY;
            instance = local;
        }
        return local;
    }
}
