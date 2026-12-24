package dev.recursivecraft.compat;

import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

/**
 * 「敌对神经网络」(Hostile Neural Networks) 桥接接口。
 *
 * <p>本接口只使用原版类型：HNN 的类型绝不出现在字段、方法签名或注解里，
 * 以保证未安装 HNN 时本模组照常启动、方块不存在（设计文档 §3.2 类加载隔离）。
 * 实现类 {@code dev.recursivecraft.compat.hnn.HnnSimulationBridge} 只允许在
 * {@code ModList.get().isLoaded("hostilenetworks")} 成立的代码路径里实例化。
 */
public interface ISimulationBridge {
    /** 单个等级（缺陷 / 基础 / 进阶 / 卓越 / 自我意识）的只读快照。 */
    record TierView(
            String id, Component display, int index, int count, boolean max, boolean canSim,
            int colorRgb, int requiredData, int nextRequiredData, float accuracy, int dataGained) {
        public static final TierView INVALID = new TierView(
                "", Component.empty(), -1, 0, false, false, 0xFFFFFFFF, 0, 0, 0.0F, 1);

        public boolean valid() {
            return index >= 0;
        }
    }

    /**
     * 一个数据模型（或其预测产物）的只读快照。
     *
     * <p>{@code icon} 是一个带模型组件的数据模型物品：交给原版物品渲染即可拿到该生物的
     * 图标（HNN 客户端自带渲染器），因此本模组 GUI 不需要接触 HNN 的客户端类。
     *
     * <p>{@code catalyst} 是 {@code DataModel.input()} 这个 {@link net.minecraft.world.item.crafting.Ingredient}
     * 的代表物（多候选取第一个）：HNN 每个模型都自带它要吃的「训练催化物」（默认是预测矩阵），
     * 机器据此到 AE 里取料，而不是写死某一种物品。
     */
    record ModelView(
            String id, Component name, ItemStack icon, int data, TierView tier, int simCost,
            ItemStack catalyst, ItemStack baseDrop, ItemStack prediction,
            List<ItemStack> fabDrops) {
        public static final ModelView INVALID = new ModelView(
                "", Component.empty(), ItemStack.EMPTY, 0, TierView.INVALID, 0,
                ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY, List.of());

        public ModelView {
            fabDrops = List.copyOf(fabDrops);
        }

        public boolean valid() {
            return !id.isEmpty() && tier.valid();
        }

        /** 未满级 → 训练分支；满级 → 产出分支（自迭代模式的自动分派依据）。 */
        public boolean needsTraining() {
            return !tier.max();
        }

        /**
         * 该模型在**当前等级**下每轮（＝一次「模拟击杀」）应获得的数据量。
         *
         * <p>即 HNN 数据模型提示里的「每次击杀获取数据 N」：6.3.0 叫 {@code dataPerKill}、
         * 6.5.0 叫 {@code dataGained}，由桥接层反射统一，这里只暴露结果。至少为 1。
         */
        public int dataGained() {
            return Math.max(1, tier.dataGained());
        }
    }

    /** HNN 是否可用（桥接层装载成功）。 */
    boolean available();

    /** 该物品是否为数据模型物品（HNN 的 data_model）。 */
    boolean isModel(ItemStack stack);

    /** 该物品是否为怪物预测物品（HNN 的 prediction）。 */
    boolean isPrediction(ItemStack stack);

    /** 读取数据模型 / 预测产物的模型快照；不可用时返回 {@link ModelView#INVALID}。 */
    ModelView view(ItemStack stack);

    /**
     * 按模型 id 反查模型快照。
     *
     * <p>id 不是实体 id，而是数据包注册 key：{@code data/<ns>/data_models/<path>.json}
     * → {@code <ns>:<path>}（例：{@code hostilenetworks:creeper}、{@code hostilenetworks:blocks/coal_ore}）。
     */
    ModelView byId(String modelId);

    /** 该催化物是否为该数据模型的合法输入（HNN 的 input 字段判定）。 */
    boolean matchesInput(ItemStack modelStack, ItemStack catalyst);

    /** 写回模型数据进度（训练 +1 data 用）。 */
    void setData(ItemStack modelStack, int data);

    /** 该数据模型已完成的迭代次数（HNN 的 iters 计数器，原版会显示在工具提示里）。 */
    int iters(ItemStack modelStack);

    /** 写回迭代次数（每完成一轮迭代 +1，与原版对齐）。 */
    void setIters(ItemStack modelStack, int iters);

    /**
     * 按模型准确度掷出本次迭代产出的怪物预测数量。
     *
     * <p>复刻 HNN 的判定：整数部分必出，小数部分按概率补 1；满级准确度为 1.0 → 必出 1 个。
     */
    int rollPredictions(ModelView view, RandomSource random);

    /** 全部已注册数据模型的 id（已排序），用于配置 / 调试。 */
    List<String> modelIds();

    /** HNN 配置是否允许模拟训练（{@code simModelUpgrade != 0}）。 */
    boolean trainingAllowedByConfig();

    /** 未安装 HNN 时的空实现。 */
    ISimulationBridge EMPTY = new Empty();

    final class Empty implements ISimulationBridge {
        private Empty() {
        }

        @Override public boolean available() {
            return false;
        }

        @Override public boolean isModel(ItemStack stack) {
            return false;
        }

        @Override public boolean isPrediction(ItemStack stack) {
            return false;
        }

        @Override public ModelView view(ItemStack stack) {
            return ModelView.INVALID;
        }

        @Override public ModelView byId(String modelId) {
            return ModelView.INVALID;
        }

        @Override public boolean matchesInput(ItemStack modelStack, ItemStack catalyst) {
            return false;
        }

        @Override public void setData(ItemStack modelStack, int data) {
        }

        @Override public int iters(ItemStack modelStack) {
            return 0;
        }

        @Override public void setIters(ItemStack modelStack, int iters) {
        }

        @Override public int rollPredictions(ModelView view, RandomSource random) {
            return 0;
        }

        @Override public List<String> modelIds() {
            return List.of();
        }

        @Override public boolean trainingAllowedByConfig() {
            return false;
        }
    }
}
