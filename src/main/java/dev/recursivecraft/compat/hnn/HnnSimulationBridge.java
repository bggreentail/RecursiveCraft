package dev.recursivecraft.compat.hnn;

import dev.recursivecraft.compat.ISimulationBridge;
import dev.shadowsoffire.hostilenetworks.Hostile;
import dev.shadowsoffire.hostilenetworks.HostileConfig;
import dev.shadowsoffire.hostilenetworks.data.DataModel;
import dev.shadowsoffire.hostilenetworks.data.DataModelInstance;
import dev.shadowsoffire.hostilenetworks.data.DataModelRegistry;
import dev.shadowsoffire.hostilenetworks.data.ModelTier;
import dev.shadowsoffire.hostilenetworks.data.ModelTierRegistry;
import dev.shadowsoffire.hostilenetworks.item.DataModelItem;
import dev.shadowsoffire.hostilenetworks.item.MobPredictionItem;
import dev.shadowsoffire.placebo.reload.DynamicHolder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

/**
 * HNN 桥接实现。
 *
 * <p>只使用 6.3.0 与 6.5.0 两个版本都存在的 API 子集（两个整合包分别装载这两个版本）：
 * <ul>
 *   <li>{@code DataModelItem.getStoredModel / getData / setData / matchesModelInput}</li>
 *   <li>{@code DataModelInstance.getAccuracy}（连续准确度，随 config 自动生效）</li>
 *   <li>{@code DataModel.simCost / input / baseDrop / fabDrops / getPredictionDrop / getRequiredData / name}</li>
 *   <li>{@code ModelTierRegistry.getByData / next / getSortedTiers} + {@code ModelTier.accuracy / canSim / isMax / colorValue}</li>
 *   <li>{@code DataModelRegistry.getKeys / getValue / getKey / holder}</li>
 * </ul>
 * 版本差异（{@code dataPerKill}@6.3.0 vs {@code dataGained}@6.5.0，方法名同理）不直接调用，
 * 统一交给 {@link #locateDataGain()} 反射解析 —— 编译期只贴一个版本，运行时另一个版本
 * 直接点方法名会 {@code NoSuchMethodError}。同理回避的还有 {@code SimMode} 枚举（仅 6.5.0）、
 * {@code DataModel.displayEntity}（仅 6.5.0）。
 * {@code DataModel} 本身由 6.3 的 record 改为 6.5 的 interface，所有模型实例方法
 * 必须通过 {@link HnnModelAccess} 调用，不能保留编译版本生成的 invokeinterface 指令。
 */
public final class HnnSimulationBridge implements ISimulationBridge {
    private static final HnnModelAccess MODEL_API = new HnnModelAccess(DataModel.class);
    /**
     * 每轮数据增益的读取入口：6.5.0 的 {@code DataModel.getDataGained(ModelTier)}，
     * 6.3.0 的 {@code DataModel.getDataPerKill(ModelTier)}。两者签名一致、只差方法名。
     */
    private static final java.lang.reflect.Method DATA_GAIN = locateDataGain();

    /**
     * 等级自身的增益字段作为兜底：6.5.0 的 {@code ModelTier.dataGained()}，
     * 6.3.0 的 {@code ModelTier.dataPerKill()}（只在模型级方法与两者都读不到时才用）。
     */
    private static final java.lang.reflect.Method TIER_GAIN = locateTierGain();

    private HnnSimulationBridge() {
    }

    private static java.lang.reflect.Method locateDataGain() {
        for (String name : new String[] { "getDataGained", "getDataPerKill" }) {
            try {
                return DataModel.class.getMethod(name, ModelTier.class);
            } catch (NoSuchMethodException ignored) {
                // 试下一个版本的方法名。
            }
        }
        return null;
    }

    private static java.lang.reflect.Method locateTierGain() {
        for (String name : new String[] { "dataGained", "dataPerKill" }) {
            try {
                return ModelTier.class.getMethod(name);
            } catch (NoSuchMethodException ignored) {
                // 试下一个版本的方法名。
            }
        }
        return null;
    }

    private static int invokeGain(java.lang.reflect.Method method, Object target, Object... args) {
        if (method == null || target == null) return -1;
        try {
            Object value = method.invoke(target, args);
            return value instanceof Integer gained ? gained : -1;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return -1;
        }
    }

    /**
     * 模型在给定等级下每轮应获得的数据量（读取不到时退回 1，等价于 HNN 原版训练）。
     *
     * <p>优先取**模型级**方法（数据包可为单个模型覆盖增益），再退到等级字段。
     */
    private static int dataGained(DataModel model, ModelTier tier) {
        int gained = invokeGain(DATA_GAIN, model, tier);
        if (gained < 0) gained = invokeGain(TIER_GAIN, tier);
        return Math.max(1, gained);
    }

    /** 仅在 {@code ModList.get().isLoaded("hostilenetworks")} 成立的路径里调用。 */
    public static ISimulationBridge create() {
        return new HnnSimulationBridge();
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public boolean isModel(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof DataModelItem;
    }

    @Override
    public boolean isPrediction(ItemStack stack) {
        return stack != null && !stack.isEmpty() && stack.getItem() instanceof MobPredictionItem;
    }

    @Override
    public ModelView view(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return ModelView.INVALID;
        DataModel model = storedModel(stack);
        if (model == null) return ModelView.INVALID;
        ResourceLocation key = DataModelRegistry.INSTANCE.getKey(model);
        if (key == null) return ModelView.INVALID;
        // 预测产物不携带 data 组件，按 0 处理（等级信息对 I1 无意义）。
        int data = stack.getItem() instanceof DataModelItem ? DataModelItem.getData(stack) : 0;
        return build(model, key, stack, data);
    }

    @Override
    public ModelView byId(String modelId) {
        ResourceLocation id = ResourceLocation.tryParse(modelId == null ? "" : modelId);
        if (id == null) return ModelView.INVALID;
        DataModel model = DataModelRegistry.INSTANCE.getValue(id);
        if (model == null) return ModelView.INVALID;
        return build(model, id, iconStack(model), 0);
    }

    @Override
    public boolean matchesInput(ItemStack modelStack, ItemStack catalyst) {
        if (modelStack == null || modelStack.isEmpty()) return false;
        if (catalyst == null || catalyst.isEmpty()) return false;
        return DataModelItem.matchesModelInput(modelStack, catalyst);
    }

    @Override
    public void setData(ItemStack modelStack, int data) {
        if (modelStack == null || modelStack.isEmpty()) return;
        DataModelItem.setData(modelStack, Math.max(0, data));
    }

    @Override
    public int iters(ItemStack modelStack) {
        if (modelStack == null || modelStack.isEmpty()) return 0;
        return DataModelItem.getIters(modelStack);
    }

    @Override
    public void setIters(ItemStack modelStack, int iters) {
        if (modelStack == null || modelStack.isEmpty()) return;
        DataModelItem.setIters(modelStack, Math.max(0, iters));
    }

    @Override
    public int rollPredictions(ModelView view, RandomSource random) {
        if (view == null || !view.valid()) return 0;
        // 复刻 HNN DataModelInstance#rollPredictions：整数部分必出，小数部分按概率补 1。
        float accuracy = view.tier().accuracy();
        int guaranteed = Mth.floor(accuracy);
        return guaranteed + (random.nextFloat() < accuracy - guaranteed ? 1 : 0);
    }

    @Override
    public List<String> modelIds() {
        List<String> ids = new ArrayList<>();
        for (ResourceLocation key : DataModelRegistry.INSTANCE.getKeys()) ids.add(key.toString());
        ids.sort(Comparator.naturalOrder());
        return List.copyOf(ids);
    }

    @Override
    public boolean trainingAllowedByConfig() {
        return HostileConfig.simModelUpgrade != 0;
    }

    private static DataModel storedModel(ItemStack stack) {
        DynamicHolder<DataModel> holder = DataModelItem.getStoredModel(stack);
        if (!holder.isBound()) return null;
        return holder.getOptional().orElse(null);
    }

    private static ItemStack iconStack(DataModel model) {
        ItemStack stack = new ItemStack(Hostile.Items.DATA_MODEL.value());
        DataModelItem.setStoredModel(stack, model);
        return stack;
    }

    private static ModelView build(DataModel model, ResourceLocation key, ItemStack source, int data) {
        List<ModelTier> tiers = ModelTierRegistry.getSortedTiers();
        if (tiers.isEmpty()) return ModelView.INVALID;
        ModelTier tier = ModelTierRegistry.getByData(model, data);
        ModelTier next = ModelTierRegistry.next(tier);
        float accuracy = source.getItem() instanceof DataModelItem
                ? new DataModelInstance(source, 0).getAccuracy()
                : tier.accuracy();
        TierView tierView = new TierView(
                tier.name(), tier.getComponent(), tiers.indexOf(tier), tiers.size(),
                tier.isMax(), tier.canSim(), tier.colorValue(),
                MODEL_API.requiredData(model, ModelTier.class, tier), MODEL_API.requiredData(model, ModelTier.class, next), accuracy,
                dataGained(model, tier));
        return new ModelView(
                key.toString(), (net.minecraft.network.chat.Component) MODEL_API.read(model,"name"), iconStack(model), data, tierView,
                ((Number) MODEL_API.read(model,"simCost")).intValue(), catalyst(model),
                ((ItemStack) MODEL_API.read(model,"baseDrop")).copy(),
                (ItemStack) MODEL_API.read(model,"getPredictionDrop"), fabricationDrops(model));
    }

    @SuppressWarnings("unchecked")
    private static List<ItemStack> fabricationDrops(DataModel model) {
        return (List<ItemStack>) MODEL_API.read(model,"fabDrops");
    }

    /**
     * 模型「训练催化物」的代表物。
     *
     * <p>{@code DataModel.input()} 在数据包里是 Ingredient（默认 {@code hostilenetworks:prediction_matrix}，
     * 可被数据包改），这里取第一个候选项作为取料目标 —— 不写死物品，跟随数据包。
     */
    private static ItemStack catalyst(DataModel model) {
        Ingredient input = (Ingredient) MODEL_API.read(model,"input");
        ItemStack[] candidates = input.getItems();
        return candidates.length == 0 ? ItemStack.EMPTY : candidates[0].copyWithCount(1);
    }
}
