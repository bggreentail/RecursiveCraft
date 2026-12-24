package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Persistent configuration carried by one ME network linker. */
public final class NetworkLinkerUpgradeData {
    public static final int SMELT_SLOT_COUNT = 27;
    public static final int SMELT_HEAT_COUNT = 1;
    private static final String ROOT = "recursivecraft_linker_upgrades";
    private static final String INSTALLED = "installed";
    private static final String FLUID_ENABLED = "fluid_enabled";
    private static final String FLUID_FILTER = "fluid_filter";
    private static final String XP_LEVEL = "xp_level";
    private static final String MAGNET_ENABLED = "magnet_enabled";
    private static final String MAGNET_NBT = "magnet_nbt";
    private static final String MAGNET_TO_AE = "magnet_to_ae";
    private static final String MAGNET_RADIUS = "magnet_radius";
    private static final String MAGNET_INTERVAL = "magnet_interval";
    private static final String MAGNET_LIST_MODE = "magnet_list_mode";
    private static final String MAGNET_FILTER = "magnet_filter";
    private static final String SMELT_REFILL = "smelt_refill";
    private static final String SMELT_DISTRIBUTE = "smelt_distribute";
    private static final String SMELT_SEND = "smelt_send";
    private static final String SMELT_INPUTS = "smelt_inputs";
    private static final String SMELT_INPUT_COUNTS = "smelt_input_counts";
    private static final String SMELT_HEAT = "smelt_heat";
    private static final String SMELT_PROGRESS = "smelt_progress";
    private static final String SMELT_OUTPUTS = "smelt_outputs";
    private static final String FEED_ENABLED = "feed_enabled";
    private static final String FEED_STRATEGY = "feed_strategy";
    private static final String WIRE = "wire";
    private static final String AMOUNT = "amount";
    private static final String DEMAG_DIM = "demag_dim";
    private static final String DEMAG_A = "demag_a";
    private static final String DEMAG_B = "demag_b";

    private final EnumSet<Upgrade> installed = EnumSet.noneOf(Upgrade.class);
    private boolean fluidEnabled;
    private String fluidFilter = "";
    private String pendingFluid = "";
    private long pendingFluidAmount;
    private final UpgradeTransferLedger transfers = new UpgradeTransferLedger();
    public UpgradeTransferLedger transfers() { return transfers; }
    public String pendingFluid() { return pendingFluid; }
    public long pendingFluidAmount() { return pendingFluidAmount; }
    public void setPendingFluid(String wire, long amount) {
        pendingFluidAmount = Math.max(0, amount);
        pendingFluid = pendingFluidAmount == 0 ? "" : wire;
    }
    private int xpLevel;
    private boolean magnetEnabled;
    private boolean magnetNbt = true;
    private boolean magnetToAe = true;
    private int magnetRadius = 8;
    private int magnetInterval = 10;
    private boolean magnetWhitelist;
    private final ArrayList<String> magnetFilter = new ArrayList<>();
    private boolean smeltRefill = true;
    private boolean smeltDistribute = true;
    private boolean smeltSend = true;
    private final ArrayList<String> smeltInputs = blanks(SMELT_SLOT_COUNT);
    private final int[] smeltInputCounts = new int[SMELT_SLOT_COUNT];
    private final ArrayList<String> smeltHeat = blanks(SMELT_HEAT_COUNT);
    private final int[] smeltProgress = new int[SMELT_SLOT_COUNT];
    private final double[] smeltFraction = new double[SMELT_SLOT_COUNT];
    private final LinkedHashMap<String, Long> smeltOutputs = new LinkedHashMap<>();
    private String smeltFuel = "";
    private int smeltFuelCount;
    private double smeltFuelCredit;
    private boolean smeltPower;
    public net.minecraft.world.item.ItemStack smeltFuel(net.minecraft.core.HolderLookup.Provider registries) {
        var resource=dev.recursivecraft.runtime.CraftResource.parse(smeltFuel);
        if(resource==null || smeltFuelCount<=0)return ItemStack.EMPTY;
        return resource.itemStack(registries).copyWithCount(smeltFuelCount);
    }
    public void setSmeltFuel(ItemStack stack) {
        var resource=dev.recursivecraft.runtime.CraftResource.item(stack);
        smeltFuel=resource==null?"":resource.wire();
        smeltFuelCount=resource==null?0:1;
        smeltPower=false;
    }
    public double smeltFuelCredit() { return smeltFuelCredit; }
    public void setSmeltFuelCredit(double credit) { smeltFuelCredit=Double.isFinite(credit)?Math.max(0,credit):0; }
    public boolean smeltPower() { return smeltPower; }
    public void setSmeltPower(boolean value) {
        smeltPower=value;
        if(value) { smeltFuel="";smeltFuelCount=0; }
    }
    private boolean feedEnabled;
    private boolean feedBuffEnabled, feedTotemEnabled;
    private final ArrayList<FeedingBuffRule> feedBuffRules = new ArrayList<>();
    public boolean feedBuffEnabled() { return feedBuffEnabled; }
    public void setFeedBuffEnabled(boolean value) { feedBuffEnabled = value; }
    public boolean feedTotemEnabled() { return feedTotemEnabled; }
    public void setFeedTotemEnabled(boolean value) { feedTotemEnabled = value; }
    public List<FeedingBuffRule> feedBuffRules() { return List.copyOf(feedBuffRules); }
    public void setFeedBuffRules(List<FeedingBuffRule> rules) {
        feedBuffRules.clear();
        rules.stream().filter(r -> r.food() != null && !r.food().isBlank() && r.food().length() <= 4096
                && !r.effects().isEmpty()).distinct().limit(FeedingBuffRule.LIMIT).forEach(feedBuffRules::add);
    }
    private boolean feedAvoidHarmful = true, feedProtectRare = true;
    private int feedReserve;
    public boolean feedAvoidHarmful() { return feedAvoidHarmful; }
    public boolean feedProtectRare() { return feedProtectRare; }
    public int feedReserve() { return feedReserve; }
    public void setFeedProtection(boolean harmful, boolean rare, int reserve) {
        feedAvoidHarmful = harmful; feedProtectRare = rare; feedReserve = Math.clamp(reserve, 0, 64);
    }
    private int feedStrategy = FeedStrategy.SMART.ordinal();
    private String demagDimension = "";
    private long demagA;
    private long demagB;
    private boolean hasDemagA;
    private boolean hasDemagB;

    private ListTag demagRegions = new ListTag();
    /** 加速选区（时间瓶升级里的「加速选区」）：与磁铁禁区同构，但键名另起一份，将来好分开迁移。 */
    private ListTag accelRegions = new ListTag();
    private ListTag miningRegions = new ListTag();
    public ListTag miningRegions(){return miningRegions.copy();}
    public void setMiningRegions(ListTag regions){miningRegions=regions.copy();}
    private int accelerationMultiplier=2, accelerationTicks=300;
    private boolean accelerationFluid;
    public boolean accelerationFluid(){return accelerationFluid;}
    public void setAccelerationFluid(boolean fluid){accelerationFluid=fluid;}
    public ListTag demagRegions() { return demagRegions.copy(); }
    public ListTag accelRegions() { return accelRegions.copy(); }
    public boolean insideDemag(String dimension,net.minecraft.core.BlockPos position) {
        for(int i=0;i<demagRegions.size();i++) {
            var r=demagRegions.getCompound(i);
            if(!r.getBoolean("enabled") || !dimension.equals(r.getString("dimension")))continue;
            var a=net.minecraft.core.BlockPos.of(r.getLong("a"));var b=net.minecraft.core.BlockPos.of(r.getLong("b"));
            if(position.getX()>=Math.min(a.getX(),b.getX()) && position.getX()<=Math.max(a.getX(),b.getX())
                    && position.getY()>=Math.min(a.getY(),b.getY()) && position.getY()<=Math.max(a.getY(),b.getY())
                    && position.getZ()>=Math.min(a.getZ(),b.getZ()) && position.getZ()<=Math.max(a.getZ(),b.getZ()))return true;
        }
        return false;
    }
    public void setDemagRegions(ListTag regions) { demagRegions=regions.copy(); }
    public void setAccelRegions(ListTag regions) { accelRegions=regions.copy(); }
    public int accelerationMultiplier() { return accelerationMultiplier; }
    public int accelerationTicks() { return accelerationTicks; }
    public void setAcceleration(int multiplier,int ticks) {
        accelerationMultiplier=clamp(multiplier,2,1024);accelerationTicks=clamp(ticks,20,1200);
    }

    private boolean feedWhitelist;
    private final ArrayList<String> feedFilter = new ArrayList<>();
    public boolean feedWhitelist() { return feedWhitelist; }
    public List<String> feedFilter() { return List.copyOf(feedFilter); }
    public void setFeedFilter(boolean whitelist, List<String> values) {
        feedWhitelist = whitelist;
        feedFilter.clear();
        values.stream().filter(v -> v != null && !v.isBlank())
                .map(dev.recursivecraft.runtime.FeedingPolicy::normalize).distinct().limit(64).forEach(feedFilter::add);
    }
    public boolean acceptsFood(String wire) {
        return feedWhitelist == feedFilter.stream().anyMatch(v -> dev.recursivecraft.runtime.FeedingPolicy.matches(v, wire));
    }
    private boolean lightEnabled;
    private String lightSource = "";
    private int lightRadius = 6, lightInterval = 20, lightThreshold = 2;

    private int lightPlaceRange = 8;
    public boolean lightEnabled() { return lightEnabled; }
    public String lightSource() { return lightSource; }
    public int lightRadius() { return lightRadius; }
    public int lightInterval() { return lightInterval; }
    public int lightThreshold() { return lightThreshold; }
    public int lightPlaceRange() { return lightPlaceRange; }
    public void setLighting(boolean enabled, String source, int radius, int interval, int threshold) {
        lightEnabled = enabled; lightSource = source == null ? "" : source;
        lightRadius = clamp(radius, 1, 8); lightInterval = clamp(interval, 5, 200);
        lightThreshold = clamp(threshold, 0, 7);
    }
    public void setLightPlaceRange(int range) { lightPlaceRange = clamp(range, 1, 8); }
    private PowerSettings power = new PowerSettings();
    public PowerSettings power() { return power; }
    private NetworkLinkerUpgradeData() { }

    public static NetworkLinkerUpgradeData load(ItemStack stack) {
        NetworkLinkerUpgradeData data = new NetworkLinkerUpgradeData();
        CompoundTag custom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag root = custom.getCompound(ROOT);
        if (root.contains("transfer_intent") && !root.contains("transfer_intent", Tag.TAG_COMPOUND)) {
            var invalid = new CompoundTag(); invalid.put("raw", root.get("transfer_intent").copy());
            data.transfers.load(invalid);
        } else data.transfers.load(root.getCompound("transfer_intent"));
        data.power = PowerSettings.load(root.getCompound("power"));
        int flags = root.getInt(INSTALLED);
        for (Upgrade upgrade : Upgrade.values()) {
            if (upgrade.available() && (flags & upgrade.mask()) != 0) data.installed.add(upgrade);
        }
        data.fluidEnabled = root.getBoolean(FLUID_ENABLED);
        data.setPendingFluid(root.getString("pending_fluid"), root.getLong("pending_fluid_amount"));
        data.fluidFilter = root.getString(FLUID_FILTER);
        data.xpLevel = Math.max(0, root.getInt(XP_LEVEL));
        data.magnetEnabled = root.getBoolean(MAGNET_ENABLED);
        data.magnetNbt = !root.contains(MAGNET_NBT) || root.getBoolean(MAGNET_NBT);
        data.magnetToAe = !root.contains(MAGNET_TO_AE) || root.getBoolean(MAGNET_TO_AE);
        data.magnetRadius = clamp(root.contains(MAGNET_RADIUS) ? root.getInt(MAGNET_RADIUS) : 8, 1, 32);
        data.magnetInterval = clamp(root.contains(MAGNET_INTERVAL) ? root.getInt(MAGNET_INTERVAL) : 10, 1, 40);
        data.magnetWhitelist = root.getBoolean(MAGNET_LIST_MODE);
        ListTag filter = root.getList(MAGNET_FILTER, Tag.TAG_STRING);
        for (int i = 0; i < filter.size() && data.magnetFilter.size() < 64; i++) {
            String value = filter.getString(i);
            if (!value.isBlank() && !data.magnetFilter.contains(value)) data.magnetFilter.add(value);
        }
        data.smeltRefill = !root.contains(SMELT_REFILL) || root.getBoolean(SMELT_REFILL);
        data.smeltDistribute = !root.contains(SMELT_DISTRIBUTE) || root.getBoolean(SMELT_DISTRIBUTE);
        data.smeltSend = !root.contains(SMELT_SEND) || root.getBoolean(SMELT_SEND);
        readList(root.getList(SMELT_INPUTS, Tag.TAG_STRING), data.smeltInputs);
        int[] inputCounts = root.getIntArray(SMELT_INPUT_COUNTS);
        for (int i = 0; i < Math.min(data.smeltInputCounts.length, inputCounts.length); i++) {
            data.smeltInputCounts[i] = Math.max(0, inputCounts[i]);
        }
        // Old six markers were virtual. Keep the first nonempty source; nothing is consumed.
        ListTag oldHeat=root.getList(SMELT_HEAT, Tag.TAG_STRING);
        for(int i=0;i<oldHeat.size();i++)if(!oldHeat.getString(i).isBlank()) {
            data.smeltHeat.set(0,oldHeat.getString(i));break;
        }
        data.smeltFuel=root.getString("smelt_fuel");
        data.smeltFuelCount=Math.clamp(root.getInt("smelt_fuel_count"),0,99);
        data.setSmeltFuelCredit(root.getDouble("smelt_fuel_credit"));
        data.smeltPower=root.getBoolean("smelt_power");
        int[] progress = root.getIntArray(SMELT_PROGRESS);
        System.arraycopy(progress, 0, data.smeltProgress, 0,
                Math.min(data.smeltProgress.length, progress.length));
        ListTag fractions=root.getList("smelt_fraction",Tag.TAG_DOUBLE);
        for(int i=0;i<Math.min(fractions.size(),SMELT_SLOT_COUNT);i++)data.setSmeltFraction(i,fractions.getDouble(i));
        ListTag outputs = root.getList(SMELT_OUTPUTS, Tag.TAG_COMPOUND);
        for (int i = 0; i < outputs.size(); i++) {
            CompoundTag value = outputs.getCompound(i);
            String wire = value.getString(WIRE);
            long amount = value.getLong(AMOUNT);
            if (!wire.isBlank() && amount > 0) data.smeltOutputs.merge(wire, amount, NetworkLinkerUpgradeData::saturatedAdd);
        }
        data.demagDimension = root.getString(DEMAG_DIM);
        data.hasDemagA = root.contains(DEMAG_A, Tag.TAG_LONG);
        data.hasDemagB = root.contains(DEMAG_B, Tag.TAG_LONG);
        data.demagA = root.getLong(DEMAG_A);
        data.demagB = root.getLong(DEMAG_B);
            data.demagRegions=root.getList("demag_regions",Tag.TAG_COMPOUND).copy();
            data.accelRegions=root.getList("accel_regions",Tag.TAG_COMPOUND).copy();
            data.miningRegions=root.getList("mining_regions",Tag.TAG_COMPOUND).copy();
        if(data.demagRegions.isEmpty() && data.hasDemagA && data.hasDemagB) {
            var region=new CompoundTag();region.putString("name","原消磁区域");region.putString("dimension",data.demagDimension);
            region.putLong("a",data.demagA);region.putLong("b",data.demagB);region.putBoolean("enabled",true);data.demagRegions.add(region);
            data.clearDemag();
        }
        data.accelerationFluid=root.getBoolean("acceleration_fluid");
        data.setAcceleration(root.contains("acceleration_multiplier")?root.getInt("acceleration_multiplier"):2,
                root.getBoolean("time_acceleration") && root.contains("acceleration_ticks")?root.getInt("acceleration_ticks"):300);
        data.feedEnabled = root.getBoolean(FEED_ENABLED);
        data.feedBuffEnabled = root.getBoolean("feedBuffEnabled");
        data.feedTotemEnabled = root.getBoolean("feedTotemEnabled");
        var buffRules = root.getList("feedBuffRules", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(buffRules.size(), FeedingBuffRule.LIMIT); i++) {
            var rule = buffRules.getCompound(i);
            var effects = rule.getList("effects", Tag.TAG_STRING);
            var ids = new ArrayList<String>();
            for (int j = 0; j < Math.min(effects.size(), 16); j++) ids.add(effects.getString(j));
            if (!rule.getString("food").isBlank() && !ids.isEmpty())
                data.feedBuffRules.add(new FeedingBuffRule(rule.getString("food"), ids, rule.getBoolean("enabled")));
        }
        data.setFeedProtection(!root.contains("feedAvoidHarmful") || root.getBoolean("feedAvoidHarmful"),
                !root.contains("feedProtectRare") || root.getBoolean("feedProtectRare"), root.getInt("feedReserve"));
        data.feedStrategy = clamp(root.contains(FEED_STRATEGY) ? root.getInt(FEED_STRATEGY)
                : FeedStrategy.SMART.ordinal(), 0, FeedStrategy.values().length - 1);
        data.feedWhitelist = root.getBoolean("feedWhitelist");
        ListTag foodFilters = root.getList("feedFilter", Tag.TAG_STRING);
        for (int i=0;i<Math.min(64,foodFilters.size());i++) data.feedFilter.add(foodFilters.getString(i));
        data.setFeedFilter(data.feedWhitelist, List.copyOf(data.feedFilter));
            data.setLighting(root.getBoolean("lightEnabled"), root.getString("lightSource"),
                root.contains("lightRadius") ? root.getInt("lightRadius") : 6,
                root.contains("lightInterval") ? root.getInt("lightInterval") : 20,
                root.contains("lightThreshold") ? root.getInt("lightThreshold") : 2);
            data.setLightPlaceRange(root.contains("lightPlaceRange") ? root.getInt("lightPlaceRange") : 8);
        return data;
    }

    public void save(ItemStack stack) {
        CompoundTag custom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag root = new CompoundTag();
        int flags = 0;
        for (Upgrade upgrade : installed) flags |= upgrade.mask();
        root.putInt(INSTALLED, flags);
        if (transfers.frozen()) root.put("transfer_intent", transfers.save());
        root.put("power", power.save());
        root.putBoolean("feedWhitelist", feedWhitelist);
        root.put("feedFilter", stringList(feedFilter));
        root.putBoolean("lightEnabled", lightEnabled); root.putString("lightSource", lightSource);
            root.putInt("lightRadius", lightRadius); root.putInt("lightInterval", lightInterval);
            root.putInt("lightThreshold", lightThreshold);
            root.putInt("lightPlaceRange", lightPlaceRange);
        root.putBoolean(FLUID_ENABLED, fluidEnabled);
            root.put("demag_regions",demagRegions.copy());root.putInt("acceleration_multiplier",accelerationMultiplier);
            root.put("accel_regions",accelRegions.copy());
            root.put("mining_regions",miningRegions.copy());
        root.putInt("acceleration_ticks",accelerationTicks);root.putBoolean("acceleration_fluid",accelerationFluid);root.putBoolean("time_acceleration",true);
        root.putString("pending_fluid", pendingFluid);
        root.putLong("pending_fluid_amount", pendingFluidAmount);
        root.putString(FLUID_FILTER, fluidFilter);
        root.putInt(XP_LEVEL, xpLevel);
        root.putBoolean(MAGNET_ENABLED, magnetEnabled);
        root.putBoolean(MAGNET_NBT, magnetNbt);
        root.putBoolean(MAGNET_TO_AE, magnetToAe);
        root.putInt(MAGNET_RADIUS, magnetRadius);
        root.putInt(MAGNET_INTERVAL, magnetInterval);
        root.putBoolean(MAGNET_LIST_MODE, magnetWhitelist);
        ListTag filter = new ListTag();
        magnetFilter.forEach(value -> filter.add(StringTag.valueOf(value)));
        root.put(MAGNET_FILTER, filter);
        root.putBoolean(SMELT_REFILL, smeltRefill);
        root.putBoolean(SMELT_DISTRIBUTE, smeltDistribute);
        root.putBoolean(SMELT_SEND, smeltSend);
        root.put(SMELT_INPUTS, stringList(smeltInputs));
        root.putIntArray(SMELT_INPUT_COUNTS, smeltInputCounts);
        root.put(SMELT_HEAT, stringList(smeltHeat));
        root.putString("smelt_fuel",smeltFuel);
        root.putInt("smelt_fuel_count",smeltFuelCount);
        root.putDouble("smelt_fuel_credit",smeltFuelCredit);
        root.putBoolean("smelt_power",smeltPower);
        root.putIntArray(SMELT_PROGRESS, smeltProgress);
        ListTag fractions=new ListTag();
        for(double fraction:smeltFraction)fractions.add(net.minecraft.nbt.DoubleTag.valueOf(fraction));
        root.put("smelt_fraction",fractions);
        ListTag outputs = new ListTag();
        smeltOutputs.forEach((wire, amount) -> {
            if (amount <= 0) return;
            CompoundTag value = new CompoundTag();
            value.putString(WIRE, wire);
            value.putLong(AMOUNT, amount);
            outputs.add(value);
        });
        root.put(SMELT_OUTPUTS, outputs);
        root.putBoolean(FEED_ENABLED, feedEnabled);
        root.putBoolean("feedBuffEnabled", feedBuffEnabled);
        root.putBoolean("feedTotemEnabled", feedTotemEnabled);
        var buffRules = new ListTag();
        for (var rule : feedBuffRules) {
            var tag = new CompoundTag();
            tag.putString("food", rule.food()); tag.put("effects", stringList(rule.effects()));
            tag.putBoolean("enabled", rule.enabled()); buffRules.add(tag);
        }
        root.put("feedBuffRules", buffRules);
        root.putBoolean("feedAvoidHarmful", feedAvoidHarmful);
        root.putBoolean("feedProtectRare", feedProtectRare);
        root.putInt("feedReserve", feedReserve);
        root.putInt(FEED_STRATEGY, feedStrategy);
        root.putString(DEMAG_DIM, demagDimension);
        if (hasDemagA) root.putLong(DEMAG_A, demagA);
        if (hasDemagB) root.putLong(DEMAG_B, demagB);
        custom.put(ROOT, root);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
    }

    public boolean has(Upgrade upgrade) { return upgrade.available() && installed.contains(upgrade); }
    public void install(Upgrade upgrade) { if (upgrade.available()) installed.add(upgrade); }
    public int flags() { return installed.stream().mapToInt(Upgrade::mask).reduce(0, (a, b) -> a | b); }
    public boolean fluidEnabled() { return fluidEnabled; }
    public String fluidFilter() { return fluidFilter; }
    public int xpLevel() { return xpLevel; }
    public boolean magnetEnabled() { return magnetEnabled; }
    public boolean magnetNbt() { return magnetNbt; }
    public boolean magnetToAe() { return magnetToAe; }
    public int magnetRadius() { return magnetRadius; }
    public int magnetInterval() { return magnetInterval; }
    public boolean magnetWhitelist() { return magnetWhitelist; }
    public List<String> magnetFilter() { return List.copyOf(magnetFilter); }
    public boolean acceptsMagnet(String wire,String itemId) {
        return (magnetFilter.contains(wire) || magnetFilter.contains(itemId))==magnetWhitelist;
    }
    public boolean smeltRefill() { return smeltRefill; }
    public boolean smeltDistribute() { return smeltDistribute; }
    public boolean smeltSend() { return smeltSend; }
    public List<String> smeltInputs() { return List.copyOf(smeltInputs); }
    public int[] smeltInputCounts() { return smeltInputCounts.clone(); }
    public String smeltInput(int slot) { return smeltInputs.get(slot); }
    public int smeltInputCount(int slot) { return smeltInputCounts[slot]; }
    public int smeltProgress(int slot) { return smeltProgress[slot]; }
    public boolean hasSmeltingWork() {
        if (smeltSend && !smeltOutputs.isEmpty()) return true;
        for (int slot = 0; slot < SMELT_SLOT_COUNT; slot++) {
            if (!smeltInputs.get(slot).isBlank() && (smeltInputCounts[slot] > 0 || smeltRefill)) return true;
        }
        return false;
    }
    private boolean smeltingDue(int tick) {
        if (smeltSend && !smeltOutputs.isEmpty()) return true;
        for (int slot = 0; slot < SMELT_SLOT_COUNT; slot++) {
            if (!smeltInputs.get(slot).isBlank()
                    && (smeltInputCounts[slot] > 0 || smeltRefill && tick % 20 == 0)) return true;
        }
        return false;
    }

    /** Cheap gate before resolving AE topology/security for an otherwise idle carried terminal. */
    public boolean passiveWorkDue(int tick) {
        return pendingFluidAmount > 0 && tick % 20 == 0
                || has(Upgrade.FLUID) && fluidEnabled
                || has(Upgrade.MAGNET) && magnetEnabled && tick % magnetInterval == 0
                || has(Upgrade.EXPERIENCE) && tick % 20 == 0
                || has(Upgrade.FEEDING) && (feedEnabled || feedBuffEnabled) && tick % 20 == 0
                || has(Upgrade.LIGHTING) && lightEnabled && !lightSource.isBlank() && tick % lightInterval == 0
                || has(Upgrade.SMELTING) && smeltingDue(tick);
    }
    public List<String> smeltHeat() { return List.copyOf(smeltHeat); }
    public int[] smeltProgress() { return smeltProgress.clone(); }
    public Map<String, Long> smeltOutputs() { return Map.copyOf(smeltOutputs); }
    public boolean feedEnabled() { return feedEnabled; }
    public FeedStrategy feedStrategy() { return FeedStrategy.values()[feedStrategy]; }
    public boolean hasDemagA() { return hasDemagA; }
    public boolean hasDemagB() { return hasDemagB; }
    public String demagDimension() { return demagDimension; }
    public long demagA() { return demagA; }
    public long demagB() { return demagB; }

    public void setFluid(boolean enabled, String filter) {
        fluidEnabled = enabled;
        fluidFilter = filter == null ? "" : filter;
    }
    /**
     * 维持等级。上限 10000 已放开为 {@link dev.recursivecraft.runtime.ExperienceMath#MAX_LEVEL}：
     * 再往上「升到第 L 级所需点数」在 int 下就饱和了，配一个更高的数字只会让机器去追一个
     * 永远达不到的目标、把网络经验白白抽干。
     */
    public void setXpLevel(int level) {
        xpLevel = clamp(level, 0, dev.recursivecraft.runtime.ExperienceMath.MAX_LEVEL);
    }
    public void setMagnet(boolean enabled, boolean nbt, boolean toAe, int radius, int interval,
                          boolean whitelist, List<String> filter) {
        magnetEnabled = enabled;
        magnetNbt = nbt;
        magnetToAe = toAe;
        magnetRadius = clamp(radius, 1, 32);
        magnetInterval = clamp(interval, 1, 40);
        magnetWhitelist = whitelist;
        magnetFilter.clear();
        if (filter != null) filter.stream().filter(value -> value != null && !value.isBlank())
                .distinct().limit(64).forEach(magnetFilter::add);
    }
    public void setSmelting(boolean refill, boolean distribute, boolean send) {
        smeltRefill = refill;
        smeltDistribute = distribute;
        smeltSend = send;
        rebalanceSmeltInputs();
    }
    public void setFeeding(boolean enabled, int strategy) {
        feedEnabled = enabled;
        feedStrategy = clamp(strategy, 0, FeedStrategy.values().length - 1);
    }

    public boolean toggleSmeltInput(String wire) {
        int existing = smeltInputs.indexOf(wire);
        if (existing >= 0) { clearSmeltInput(existing); return true; }
        int empty = smeltInputs.indexOf("");
        if (empty < 0) return false;
        smeltInputs.set(empty, wire); smeltInputCounts[empty] = 0; smeltProgress[empty] = 0; return true;
    }
    public boolean assignSmeltInput(String wire, boolean distribute) {
        if (wire == null || wire.isBlank()) return false;
        for (int i = 0; i < smeltInputs.size(); i++) {
            if (smeltInputs.get(i).isBlank()) {
                smeltInputs.set(i, wire);
                if (!distribute) break;
            }
        }
        return true;
    }
    public void rebalanceSmeltInputs() {
        if (smeltDistribute) {
            for(int i=0;i<SMELT_SLOT_COUNT;i++)if(smeltInputCounts[i]<=0)smeltFraction[i]=0;
            SmeltingDistribution.balance(smeltInputs, smeltInputCounts, smeltProgress);
            for(int i=0;i<SMELT_SLOT_COUNT;i++)if(smeltInputCounts[i]<=0)smeltFraction[i]=0;
        }
    }
    public boolean setSmeltInput(int slot, String wire) {
        return setSmeltInput(slot, wire, 0);
    }
    public boolean setSmeltInput(int slot, String wire, int count) {
        if (slot < 0 || slot >= smeltInputs.size() || wire == null || wire.isBlank()) return false;
        if (!smeltInputs.get(slot).equals(wire)) {smeltProgress[slot] = 0;smeltFraction[slot]=0;}
        smeltInputs.set(slot, wire);
        smeltInputCounts[slot] = Math.max(0, count);
        return true;
    }
    public boolean toggleSmeltHeat(String wire) {
        int existing = smeltHeat.indexOf(wire);
        if (existing >= 0) { smeltHeat.set(existing, ""); return true; }
        smeltHeat.set(0, wire); return true;
    }
    public boolean setSmeltHeat(int slot, String wire) {
        if (slot < 0 || slot >= smeltHeat.size() || wire == null || wire.isBlank()) return false;
        smeltHeat.set(slot, wire);
        return true;
    }
    public void clearSmeltInputs() { for (int i = 0; i < smeltInputs.size(); i++) clearSmeltInput(i); }
    public void clearSmeltHeat() { java.util.Collections.fill(smeltHeat, ""); }
    public void clearSmeltInput(int slot) {
        if (slot >= 0 && slot < smeltInputs.size()) {
            smeltInputs.set(slot, ""); smeltInputCounts[slot] = 0; smeltProgress[slot] = 0; smeltFraction[slot]=0;
        }
    }
    public void clearSmeltHeat(int slot) {
        if (slot >= 0 && slot < smeltHeat.size()) smeltHeat.set(slot, "");
    }
    public void addSmeltProgress(int slot, int amount) { if (slot >= 0 && slot < smeltProgress.length) smeltProgress[slot] = Math.max(0, smeltProgress[slot] + amount); }
    public void setSmeltProgress(int slot, int amount) { if (slot >= 0 && slot < smeltProgress.length) smeltProgress[slot] = Math.max(0, amount); }
    public double smeltFraction(int slot) { return smeltFraction[slot]; }
    public void setSmeltFraction(int slot,double value) { smeltFraction[slot]=Double.isFinite(value)?Math.clamp(value,0,Math.nextDown(1d)):0; }
    public void setSmeltInputCount(int slot, int amount) {
        if (slot >= 0 && slot < smeltInputCounts.length) smeltInputCounts[slot] = Math.max(0, amount);
    }
    public void addSmeltOutput(String wire, long amount) { if (amount > 0) smeltOutputs.merge(wire, amount, NetworkLinkerUpgradeData::saturatedAdd); }
    public void clearSmeltOutput(String wire) { smeltOutputs.remove(wire); }
    public long removeSmeltOutput(String wire, long requested) {
        long available = smeltOutputs.getOrDefault(wire, 0L);
        long removed = Math.min(Math.max(0L, requested), available);
        if (removed >= available) smeltOutputs.remove(wire);
        else if (removed > 0) smeltOutputs.put(wire, available - removed);
        return removed;
    }
    public void setDemagCorner(int corner, String dimension, long position) {
        if (corner == 1) { demagA = position; hasDemagA = true; }
        else { demagB = position; hasDemagB = true; }
        demagDimension = dimension == null ? "" : dimension;
    }
    public void clearDemag() { hasDemagA = false; hasDemagB = false; demagDimension = ""; }

    public enum Upgrade {
        FLUID(0), EXPERIENCE(1), ANVIL(2), SMITHING(3), STONECUTTING(4), SMELTING(5), MAGNET(6), FEEDING(7), LIGHTING(8), DETECTOR(9), TOOLS(10), ACCELERATION(11), PROJECTION(12), MINING(13), CHISEL(14), POWER(15), REPLENISHMENT(16);
        private final int bit;
        Upgrade(int bit) { this.bit = bit; }
        public int mask() { return 1 << bit; }
        public String id() { return name().toLowerCase(Locale.ROOT); }
        /**
         * Kept only to discard the old NBT flags without reassigning active bits.
         *
         * <p>已下线的升级（铁砧 / 锻造台 / 切石机）留在这里只为把旧存档里的那一位丢掉 ——
         * 枚举序号就是 NBT 的位号，删一项会让后面所有升级错位。
         */
        public boolean available() {
            return this != ANVIL && this != SMITHING && this != STONECUTTING;
        }
        public static Upgrade parse(String value) {
            if (value == null) return null;
            try { return valueOf(value.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { return null; }
        }
    }

    public enum FeedStrategy {
        HURT, EFFICIENT, HUNGRY, SMART;

        public FeedStrategy next() {
            FeedStrategy[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private static ArrayList<String> blanks(int count) {
        ArrayList<String> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) result.add("");
        return result;
    }
    private static void readList(ListTag source, ArrayList<String> target) {
        for (int i = 0; i < Math.min(target.size(), source.size()); i++) target.set(i, source.getString(i));
    }
    private static ListTag stringList(List<String> values) {
        ListTag result = new ListTag(); values.forEach(value -> result.add(StringTag.valueOf(value))); return result;
    }
    private static long saturatedAdd(long a, long b) { return a > Long.MAX_VALUE - b ? Long.MAX_VALUE : a + b; }
}
