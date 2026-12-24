package dev.recursivecraft.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-authoritative projection tuning shared by dedicated and integrated servers. */
public final class RecursiveCraftConfig {
    /** 每逻辑矩阵合成次数的默认值，同时也是配置未加载时的回退值。 */
    public static final int DEFAULT_CRAFT_OPERATIONS_PER_MATRIX = 8;

    /** 刷怪笼刷怪蛋槽数默认值（旧硬编码值 16），同时也是配置未加载时的回退值。 */
    public static final int DEFAULT_SPAWNER_EGG_SLOTS = 32;

    /*
     * 机器基础数值的默认值。除「成本类」外均为原硬编码值的 2 倍（F1：机器数值整体上调 2 倍）。
     * 成本类（耗水/耗能）保持原值——否则提速带来的收益会被同步抬高的成本抵掉。
     * 「刻数」类数值越小越快，因此 2 倍提速 = 刻数减半。
     */

    /** 自动种植站水槽容量：原 64000 → 128000。 */
    public static final int DEFAULT_FARM_WATER_CAPACITY = 128_000;
    /** 自动种植站每次耗水：成本类，维持原值 800。 */
    public static final int DEFAULT_FARM_WATER_PER_HARVEST = 800;
    /** 自动种植站能量容量：原 2000000 → 4000000。 */
    public static final int DEFAULT_FARM_ENERGY_CAPACITY = 4_000_000;
    /** 自动种植站每次耗能：成本类，维持原值 500。 */
    public static final int DEFAULT_FARM_ENERGY_PER_HARVEST = 500;
    /** 自动种植站生长基础刻数：原 400 → 200（速度 2 倍）。 */
    public static final int DEFAULT_FARM_GROWTH_TICKS = 200;

    /** 区块采矿机能量容量：原 10000000 → 20000000。 */
    public static final int DEFAULT_MINER_ENERGY_CAPACITY = 20_000_000;
    /** 区块采矿机每格耗能：成本类，维持原值 200。 */
    public static final int DEFAULT_MINER_ENERGY_PER_BLOCK = 200;
    /** 区块采矿机列推进刻数：原 20 → 10（速度 2 倍）。 */
    public static final int DEFAULT_MINER_COLUMN_TICKS = 10;
    /** 区块采矿机每刻开采上限：原 4 → 8（吞吐 2 倍）。 */
    public static final int DEFAULT_MINER_BLOCKS_PER_TICK = 8;
    /** 区块采矿机每刻产出回传上限：原 16 → 32。 */
    public static final int DEFAULT_MINER_FLUSH_STACKS = 32;

    /** 战利品制造器能量容量：原 100000000 → 200000000。 */
    public static final int DEFAULT_LOOT_ENERGY_CAPACITY = 200_000_000;
    /** 战利品制造器每轮耗能：成本类，维持原值 4000000。 */
    public static final int DEFAULT_LOOT_ENERGY_PER_ROLL = 4_000_000;
    /** 战利品制造器基础周期刻数：原 400 → 200（速度 2 倍）。 */
    public static final int DEFAULT_LOOT_CYCLE_TICKS = 200;
    /** 战利品制造器每刻产出回传上限：原 32 → 64。 */
    public static final int DEFAULT_LOOT_FLUSH_STACKS = 64;

    /** 刷怪笼模拟能量容量：原 2000000 → 4000000。 */
    public static final int DEFAULT_SPAWNER_FE_CAPACITY = 4_000_000;
    /** 刷怪笼每次结算耗能：成本类，维持原值 200。 */
    public static final int DEFAULT_SPAWNER_FE_PER_ROLL = 200;
    /** 造蛋刻数：原 40 → 20（造蛋速度 2 倍）。 */
    public static final int DEFAULT_SPAWNER_FABRICATOR_TICKS = 20;
    /**
     * 鸡蛋缓存上限：**保持 64 不加倍**。鸡蛋缓存只有 1 格，而鸡蛋的堆叠上限就是 64，
     * 上限大于 64 会让补蛋逻辑每次都算出「还缺很多」却永远填不满。
     */
    public static final int DEFAULT_SPAWNER_EGG_CAP = 64;
    /** 自动补蛋重试间隔：原 20 → 10（补蛋更及时）。 */
    public static final int DEFAULT_SPAWNER_REFILL_INTERVAL = 10;

    /*
     * H1 自迭代模拟室 / I1 多合一战利品制造器（对接敌对神经网络 HNN）。
     *
     * 默认值一律取自 HNN 本体实测常量，**不做 2 倍上调**——这两台机器的设计定位是
     * 「在原版机制不动的前提下补最后一段自动化」，单位能耗与迭代时长必须与原版逐项相等，
     * 否则会破坏 HNN 的经济锚点（设计文档 §0 / §2.6）。
     */

    /** 自迭代模拟室 FE 缓存：HNN 模拟室默认上限 2,000,000 × 16 路。 */
    public static final int DEFAULT_SIM_CHAMBER_FE_CAPACITY = 32_000_000;
    /**
     * 自迭代模拟室单轮迭代的基础刻数。
     *
     * <p>取 HNN 的 {@code SimChamberTileEntity.SimMode.BASE_RUNTIME = 300}：训练分支 300gt、
     * 产出分支 300／1.25 = 240gt。本项只覆盖「基础值」，产出分支的 1.25 倍提速由代码内固定，
     * 与 {@code strict_hnn_rules} 无关。
     */
    public static final int DEFAULT_SIM_CHAMBER_CYCLE_TICKS = 300;
    /** 自迭代模拟室每刻最多回传 AE 的产出组数。 */
    public static final int DEFAULT_SIM_CHAMBER_FLUSH_STACKS = 64;
    /** 是否沿用旧版 HNN 规则（缺陷级模型禁止入场，必须先练到基础级）。 */
    public static final boolean DEFAULT_SIM_CHAMBER_STRICT_RULES = false;

    /** 多合一战利品制造器 FE 缓存：HNN 战利品制造器默认上限 1,000,000 × 4 通道。 */
    public static final int DEFAULT_OMNI_FAB_FE_CAPACITY = 4_000_000;
    /** 单通道每次转化的刻数（HNN 实测 60gt）。 */
    public static final int DEFAULT_OMNI_FAB_CYCLE_TICKS = 60;
    /**
     * 单通道每刻耗电（FE/t，HNN 实测 256）。
     *
     * <p>单次能耗 = 本值 × 周期刻数 = 256 × 60 = 15,360 FE，是原版经济锚点。加速卡只缩短周期、
     * 同时等比抬高 FE/t，**单次能耗恒定**（设计文档 §2.6 的关键约束）。
     */
    public static final int DEFAULT_OMNI_FAB_FE_PER_CYCLE = 256;
    /** 多合一战利品制造器每刻最多回传 AE 的产出组数。 */
    public static final int DEFAULT_OMNI_FAB_FLUSH_STACKS = 64;
    /** 是否允许单通道一次连续执行 1/4/16/64 件（批量只延长持续时间，不改单件能耗）。 */
    public static final boolean DEFAULT_OMNI_FAB_ALLOW_BATCH = true;

    /**
     * 自动合成时**工作机器每刻回传上限**（物品，单台机器）。实际值 = 本值 × (逻辑矩阵数 + 1)。
     * 默认 4096（≈64 组），与战利品制造器的基础回传量对齐，正常批次不会撞到它；
     * 装了逻辑矩阵后按倍率放大，机器产物回传 AE 的速度随之提升。
     */
    public static final int DEFAULT_ORDER_MACHINE_RETURN_ITEMS = 4_096;

    /**
     * 「时间加速」每刻额外推进的软时间预算（微秒）。
     *
     * <p>原来的 1.5ms 是写死的，比<b>不带加速</b>的机器调度预算（{@link #MACHINE_WORK_MICROS} 默认 4ms）
     * 还小，于是高倍率下额外 tick 会在预算耗尽处被静默截断 —— 玩家付了 ×64 的钱，跑出来可能只有 ×20。
     * 默认与机器预算对齐（4ms），再配合结转让稀疏推进的机器也能补回来。
     */
    public static final int DEFAULT_ACCEL_WORK_MICROS = 4_000;

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue ACCELERATION_TIME_RATIO;
    public static final ModConfigSpec.IntValue PROJECTION_BLOCKS_PER_TICK;
    public static final ModConfigSpec.BooleanValue AIR_REPLACEMENT_DROPS_TO_AE;
    public static final ModConfigSpec.IntValue RECIPES_INDEXED_PER_TICK;
    public static final ModConfigSpec.IntValue TIME_BOTTLE_CONVERSION_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue ADAPTIVE_MACHINE_BUDGET;
    public static final ModConfigSpec.IntValue MACHINE_WORK_MICROS;
    public static final ModConfigSpec.IntValue ACCEL_WORK_MICROS;
    public static final ModConfigSpec.IntValue MACHINE_QUANTA_PER_TICK;
    public static final ModConfigSpec.IntValue ORDER_MACHINE_RETURN_ITEMS;
    public static final ModConfigSpec.IntValue MINER_SCAN_QUANTUM;
    public static final ModConfigSpec.IntValue SPAWNER_QUANTUM;
    public static final ModConfigSpec.IntValue ORDER_WORK_MICROS;
    public static final ModConfigSpec.IntValue CRAFT_OPERATIONS_PER_TICK;
    public static final ModConfigSpec.IntValue CRAFT_OPERATIONS_PER_MATRIX;
    public static final ModConfigSpec.IntValue PARALLEL_ORDER_STEPS;
    public static final ModConfigSpec.IntValue SPAWNER_EGG_SLOTS;

    public static final ModConfigSpec.IntValue MACHINE_FARM_WATER_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_FARM_WATER_PER_HARVEST;
    public static final ModConfigSpec.IntValue MACHINE_FARM_ENERGY_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_FARM_ENERGY_PER_HARVEST;
    public static final ModConfigSpec.IntValue MACHINE_FARM_GROWTH_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_MINER_ENERGY_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_MINER_ENERGY_PER_BLOCK;
    public static final ModConfigSpec.IntValue MACHINE_MINER_COLUMN_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_MINER_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue MACHINE_MINER_FLUSH_STACKS;
    public static final ModConfigSpec.IntValue MACHINE_LOOT_ENERGY_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_LOOT_ENERGY_PER_ROLL;
    public static final ModConfigSpec.IntValue MACHINE_LOOT_CYCLE_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_LOOT_FLUSH_STACKS;
    public static final ModConfigSpec.IntValue MACHINE_SPAWNER_FE_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_SPAWNER_FE_PER_ROLL;
    public static final ModConfigSpec.IntValue MACHINE_SPAWNER_FABRICATOR_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_SPAWNER_EGG_CAP;
    public static final ModConfigSpec.IntValue MACHINE_SPAWNER_REFILL_INTERVAL;
    public static final ModConfigSpec.IntValue MACHINE_SIM_CHAMBER_FE_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_SIM_CHAMBER_CYCLE_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_SIM_CHAMBER_FLUSH_STACKS;
    public static final ModConfigSpec.BooleanValue MACHINE_SIM_CHAMBER_STRICT_RULES;
    public static final ModConfigSpec.IntValue MACHINE_OMNI_FAB_FE_CAPACITY;
    public static final ModConfigSpec.IntValue MACHINE_OMNI_FAB_CYCLE_TICKS;
    public static final ModConfigSpec.IntValue MACHINE_OMNI_FAB_FE_PER_CYCLE;
    public static final ModConfigSpec.IntValue MACHINE_OMNI_FAB_FLUSH_STACKS;
    public static final ModConfigSpec.BooleanValue MACHINE_OMNI_FAB_ALLOW_BATCH;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.push("投影");
        PROJECTION_BLOCKS_PER_TICK = builder
                .comment("每游戏刻开始投影动画的方块数。")
                .defineInRange("每刻投影方块数", 4, 1, 1024);
        AIR_REPLACEMENT_DROPS_TO_AE = builder
                .comment("将投影空气格清除方块的掉落物存入绑定的 AE 网络。"
                        + "无法存入的物品掉落在原位置。")
                .define("清空方块掉落物存入AE", false);
        builder.pop();
        builder.push("性能");
        ORDER_WORK_MICROS = builder.comment("所有合成订单共享的软时间预算（微秒）；单次事务不可中断。")
                .defineInRange("合成工作预算微秒", 6000, 500, 40000);
        ORDER_MACHINE_RETURN_ITEMS = builder
                .comment("自动合成时工作机器每刻回传上限（物品，单台机器）。"
                        + "实际上限 = 本值 × (逻辑矩阵数 + 1)——矩阵是成长属性，矩阵越多，机器产物回传 AE 的速度越快。"
                        + "默认 4096（≈64 组）：正常批次不会撞到，装了矩阵后自动放大。")
                .defineInRange("工作机器每刻回传上限", DEFAULT_ORDER_MACHINE_RETURN_ITEMS, 64, 1_000_000);
        CRAFT_OPERATIONS_PER_TICK = builder.comment("仅调试模式下使用的每刻合成次数基准；正常游戏走「每逻辑矩阵合成次数」。")
                .defineInRange("调试基准每刻合成次数", 4096, 64, 65536);
        CRAFT_OPERATIONS_PER_MATRIX = builder
                .comment("每个逻辑矩阵提供的每刻合成次数（正常游戏生效）。合成速度 = (逻辑矩阵数 + 1) × 本值，"
                        + "由同一玩家同一网络的所有订单共享。层级放大型链路（如神秘农业精华升级）想提速就调大它。")
                .defineInRange("每逻辑矩阵合成次数", DEFAULT_CRAFT_OPERATIONS_PER_MATRIX, 1, 1024);
        PARALLEL_ORDER_STEPS = builder.comment("每个订单每 Tick 最多调度的独立步骤数。")
                .defineInRange("调试基准并行步骤", 16, 1, 128);
        ADAPTIVE_MACHINE_BUDGET = builder.comment("根据服务端 Tick 耗时自动调整机器预算。")
                .define("自适应机器预算", true);
        MACHINE_WORK_MICROS = builder.comment("所有维度机器工作共享的软时间预算（微秒），单个操作不可中断。")
                .defineInRange("机器工作预算微秒", 4000, 250, 40000);
        ACCEL_WORK_MICROS = builder
                .comment("机器「时间加速」每刻额外推进的软时间预算（微秒）。加速是玩家付费买的算力，"
                        + "预算给得越足越接近标称倍率；服务端 Tick 变慢时自动按比例收缩。"
                        + "当刻用不完的额度会结转给下一刻（上限 2 倍），所以「每 5 刻才干活」的机器"
                        + "也能在自己那一拍里把欠的推进补回来。")
                .defineInRange("加速工作预算微秒", DEFAULT_ACCEL_WORK_MICROS, 250, 40000);
        MACHINE_QUANTA_PER_TICK = builder.comment("每 Tick 最多执行的机器工作批次，使用公平队列。")
                .defineInRange("每刻机器批次数", 32, 1, 1024);
        MINER_SCAN_QUANTUM = builder.comment("单次采矿工作最多扫描格数。")
                .defineInRange("采矿扫描批量", 64, 1, 256);
        SPAWNER_QUANTUM = builder.comment("单次刷怪工作最多尝试次数，真实生成每次最多一只。")
                .defineInRange("刷怪尝试批量", 2, 1, 32);
        RECIPES_INDEXED_PER_TICK = builder
                .comment("每游戏刻加入递归索引的最大配方数量；无玩家50毫秒、有玩家30毫秒软预算。旧默认64/96/384按4096执行。")
                .defineInRange("每刻索引配方数", 4096, 1, 4096);
        builder.pop();
        builder.push("兼容");
        TIME_BOTTLE_CONVERSION_MULTIPLIER = builder
                .comment("时间之瓶的储时倍率；未安装时间之瓶模组时不生效。")
                .defineInRange("时间之瓶存时倍率", 1, 1, 64);
        builder.pop();
        builder.push("时间加速");
        ACCELERATION_TIME_RATIO=builder.comment("每在线现实 1 秒储存多少秒机器加速时间；默认 2，即 1:2。只累计在线时间，不累计离线时间。")
                .defineInRange("在线时间换算倍率",2,1,1024);
        builder.pop();
        builder.push("机器");
        builder.comment("各机器的基础数值。默认已按「整体上调 2 倍」设定；"
                + "「容量」与「刻数」按 2 倍产能配置，耗水/耗能等成本类数值维持原值。");
        builder.push("自动种植站");
        MACHINE_FARM_WATER_CAPACITY = builder
                .comment("内部水槽容量（mB）。原值 64000，本次上调为 128000。")
                .defineInRange("水槽容量", DEFAULT_FARM_WATER_CAPACITY, 1_000, 4_000_000);
        MACHINE_FARM_WATER_PER_HARVEST = builder
                .comment("每轮收获的耗水量（mB）。成本类数值，维持原值。")
                .defineInRange("每次耗水", DEFAULT_FARM_WATER_PER_HARVEST, 0, 100_000);
        MACHINE_FARM_ENERGY_CAPACITY = builder
                .comment("FE 缓存容量。原值 2000000，本次上调为 4000000。")
                .defineInRange("能量容量", DEFAULT_FARM_ENERGY_CAPACITY, 10_000, 1_000_000_000);
        MACHINE_FARM_ENERGY_PER_HARVEST = builder
                .comment("每轮收获的耗电量（FE）。成本类数值，维持原值。")
                .defineInRange("每次耗能", DEFAULT_FARM_ENERGY_PER_HARVEST, 0, 10_000_000);
        MACHINE_FARM_GROWTH_TICKS = builder
                .comment("一轮生长的基础刻数。原值 400，本次减半为 200（生长速度 2 倍）。数值越小越快。")
                .defineInRange("生长刻数", DEFAULT_FARM_GROWTH_TICKS, 1, 200_000);
        builder.pop();
        builder.push("区块采矿机");
        MACHINE_MINER_ENERGY_CAPACITY = builder
                .comment("FE 缓存容量。原值 10000000，本次上调为 20000000。")
                .defineInRange("能量容量", DEFAULT_MINER_ENERGY_CAPACITY, 10_000, 2_000_000_000);
        MACHINE_MINER_ENERGY_PER_BLOCK = builder
                .comment("每破坏一个方块的耗电量（FE）。成本类数值，维持原值。")
                .defineInRange("每格耗能", DEFAULT_MINER_ENERGY_PER_BLOCK, 0, 10_000_000);
        MACHINE_MINER_COLUMN_TICKS = builder
                .comment("扫完一列（一根柱子）所需刻数。原值 20，本次减半为 10（速度 2 倍）。数值越小越快。")
                .defineInRange("列推进刻数", DEFAULT_MINER_COLUMN_TICKS, 1, 1_000);
        MACHINE_MINER_BLOCKS_PER_TICK = builder
                .comment("每刻最多开采的方块数。原值 4，本次上调为 8。")
                .defineInRange("每刻开采上限", DEFAULT_MINER_BLOCKS_PER_TICK, 1, 4_096);
        MACHINE_MINER_FLUSH_STACKS = builder
                .comment("每刻最多回传 AE 的产出组数。原值 16，本次上调为 32。")
                .defineInRange("每刻产出回传上限", DEFAULT_MINER_FLUSH_STACKS, 1, 4_096);
        builder.pop();
        builder.push("战利品制造器");
        MACHINE_LOOT_ENERGY_CAPACITY = builder
                .comment("FE 缓存容量。原值 100000000，本次上调为 200000000。")
                .defineInRange("能量容量", DEFAULT_LOOT_ENERGY_CAPACITY, 10_000, 2_000_000_000);
        MACHINE_LOOT_ENERGY_PER_ROLL = builder
                .comment("每轮生成的耗电量（FE）。成本类数值，维持原值。")
                .defineInRange("每轮耗能", DEFAULT_LOOT_ENERGY_PER_ROLL, 1_000, 2_000_000_000);
        MACHINE_LOOT_CYCLE_TICKS = builder
                .comment("一轮生成的基础周期刻数。原值 400，本次减半为 200（速度 2 倍）。数值越小越快。")
                .defineInRange("周期刻数", DEFAULT_LOOT_CYCLE_TICKS, 1, 200_000);
        MACHINE_LOOT_FLUSH_STACKS = builder
                .comment("每刻最多回传 AE 的产出组数。原值 32，本次上调为 64。")
                .defineInRange("每刻产出回传上限", DEFAULT_LOOT_FLUSH_STACKS, 1, 4_096);
        builder.pop();
        builder.push("刷怪笼");
        SPAWNER_EGG_SLOTS = builder
                .comment("刷怪笼的刷怪蛋槽数，同时也是「扫描结果里可勾选的实体数量」上限。调小后超出的旧数据会被丢弃。")
                .defineInRange("刷怪蛋槽数", DEFAULT_SPAWNER_EGG_SLOTS, 16, 64);
        MACHINE_SPAWNER_FE_CAPACITY = builder
                .comment("模拟模式的 FE 缓存容量。原值 2000000，本次上调为 4000000。")
                .defineInRange("模拟能量容量", DEFAULT_SPAWNER_FE_CAPACITY, 10_000, 2_000_000_000);
        MACHINE_SPAWNER_FE_PER_ROLL = builder
                .comment("模拟模式每次结算的耗电量（FE）。成本类数值，维持原值。")
                .defineInRange("每次结算耗能", DEFAULT_SPAWNER_FE_PER_ROLL, 0, 10_000_000);
        MACHINE_SPAWNER_FABRICATOR_TICKS = builder
                .comment("造蛋板块「1 个鸡蛋 → 1 个刷怪蛋」所需刻数。原值 40（2 秒），本次减半为 20（1 秒）。")
                .defineInRange("造蛋刻数", DEFAULT_SPAWNER_FABRICATOR_TICKS, 1, 20_000);
        MACHINE_SPAWNER_EGG_CAP = builder
                .comment("造蛋板块鸡蛋缓存的容量上限。鸡蛋缓存只有 1 格，而鸡蛋堆叠上限是 64，"
                        + "所以本项最大只能到 64；超过 64 会让补蛋永远填不满这一格。")
                .defineInRange("鸡蛋缓存上限", DEFAULT_SPAWNER_EGG_CAP, 16, 64);
        MACHINE_SPAWNER_REFILL_INTERVAL = builder
                .comment("自动补蛋的重试间隔（刻）。原值 20，本次减半为 10（补得更及时）。")
                .defineInRange("自动补蛋间隔", DEFAULT_SPAWNER_REFILL_INTERVAL, 1, 200);
        builder.pop();
        builder.push("敌对神经网络");
        builder.comment("对接 Hostile Neural Networks（HNN）的两台机器。未安装 HNN 时这些方块不会注册，本节配置也随之失效。"
                + "默认值一律对齐 HNN 实测常量，不做 2 倍上调——单位能耗与原版逐项相等是本设计的前提。");
        MACHINE_SIM_CHAMBER_FE_CAPACITY = builder
                .comment("自迭代模拟室 FE 缓存容量。默认 32000000 = HNN 模拟室 2000000 × 16 路并行。")
                .defineInRange("模拟室能量容量", DEFAULT_SIM_CHAMBER_FE_CAPACITY, 10_000, 2_000_000_000);
        MACHINE_SIM_CHAMBER_CYCLE_TICKS = builder
                .comment("自迭代模拟室单轮迭代的基础刻数。默认 300（HNN SimMode.BASE_RUNTIME）；"
                        + "产出分支会自动按 1.25 倍速度折算为 240 刻，本项只覆盖基础值。")
                .defineInRange("模拟室迭代刻数", DEFAULT_SIM_CHAMBER_CYCLE_TICKS, 1, 200_000);
        MACHINE_SIM_CHAMBER_FLUSH_STACKS = builder
                .comment("自迭代模拟室每刻最多回传 AE 的产出组数。")
                .defineInRange("模拟室回传上限", DEFAULT_SIM_CHAMBER_FLUSH_STACKS, 1, 4_096);
        MACHINE_SIM_CHAMBER_STRICT_RULES = builder
                .comment("沿用旧版 HNN 规则：缺陷级（Faulty）模型禁止入场，必须先在其他地方练到基础级。"
                        + "默认关闭——「自迭代」的意义就是免手动，打开后需要玩家先把模型练到基础级。")
                .define("模拟室沿用旧版规则", DEFAULT_SIM_CHAMBER_STRICT_RULES);
        MACHINE_OMNI_FAB_FE_CAPACITY = builder
                .comment("多合一战利品制造器 FE 缓存容量。默认 4000000 = HNN 战利品制造器 1000000 × 4 通道。")
                .defineInRange("战利品制造器能量容量", DEFAULT_OMNI_FAB_FE_CAPACITY, 10_000, 2_000_000_000);
        MACHINE_OMNI_FAB_CYCLE_TICKS = builder
                .comment("单通道一次转化的刻数。默认 60（HNN 实测）。数值越小越快。")
                .defineInRange("战利品制造器周期刻数", DEFAULT_OMNI_FAB_CYCLE_TICKS, 1, 20_000);
        MACHINE_OMNI_FAB_FE_PER_CYCLE = builder
                .comment("单通道的基础功率（FE/t，HNN 实测 256）。单次能耗 = 本值 × 周期刻数 = 15360 FE，"
                        + "加速卡只缩短周期并等比抬高 FE/t，单次能耗恒定。")
                .defineInRange("战利品制造器功率", DEFAULT_OMNI_FAB_FE_PER_CYCLE, 1, 10_000_000);
        MACHINE_OMNI_FAB_FLUSH_STACKS = builder
                .comment("多合一战利品制造器每刻最多回传 AE 的产出组数。")
                .defineInRange("战利品制造器回传上限", DEFAULT_OMNI_FAB_FLUSH_STACKS, 1, 4_096);
        MACHINE_OMNI_FAB_ALLOW_BATCH = builder
                .comment("允许单通道一次连续执行 1/4/16/64 件。批量只延长持续时间，不改变单件能耗。")
                .define("战利品制造器允许批量", DEFAULT_OMNI_FAB_ALLOW_BATCH);
        builder.pop();
        builder.pop();
        SPEC = builder.build();
    }

    private RecursiveCraftConfig() {
    }

    /**
     * 读一个整型配置项，配置尚未加载时回退到默认值。
     *
     * <p>配置在单元测试与启动早期尚未加载，此时 {@code get()} 会抛异常；这些值多处于每 tick 执行的热路径，
     * 不能因为读配置把服务端弄崩，因此统一走这里兜底。
     */
    private static int read(ModConfigSpec.IntValue value, int fallback) {
        try {
            return value.get();
        } catch (RuntimeException | LinkageError ignored) {
            return fallback;
        }
    }

    /** 刷怪笼刷怪蛋槽数。 */
    public static int spawnerEggSlots() {
        return read(SPAWNER_EGG_SLOTS, DEFAULT_SPAWNER_EGG_SLOTS);
    }

    /** 每逻辑矩阵提供的每刻合成次数。 */
    public static int craftOperationsPerMatrix() {
        return read(CRAFT_OPERATIONS_PER_MATRIX, DEFAULT_CRAFT_OPERATIONS_PER_MATRIX);
    }

    /** 自动合成时工作机器每刻回传上限的**基准**（物品）；实际值还会乘上逻辑矩阵倍率。 */
    public static int orderMachineReturnBase() {
        return read(ORDER_MACHINE_RETURN_ITEMS, DEFAULT_ORDER_MACHINE_RETURN_ITEMS);
    }

    /** 「时间加速」每刻额外推进的软时间预算（微秒）；读不到配置时用默认值。 */
    public static int accelWorkMicros() {
        return read(ACCEL_WORK_MICROS, DEFAULT_ACCEL_WORK_MICROS);
    }

    public static int machineFarmWaterCapacity() {
        return read(MACHINE_FARM_WATER_CAPACITY, DEFAULT_FARM_WATER_CAPACITY);
    }

    public static int machineFarmWaterPerHarvest() {
        return read(MACHINE_FARM_WATER_PER_HARVEST, DEFAULT_FARM_WATER_PER_HARVEST);
    }

    public static int machineFarmEnergyCapacity() {
        return read(MACHINE_FARM_ENERGY_CAPACITY, DEFAULT_FARM_ENERGY_CAPACITY);
    }

    public static int machineFarmEnergyPerHarvest() {
        return read(MACHINE_FARM_ENERGY_PER_HARVEST, DEFAULT_FARM_ENERGY_PER_HARVEST);
    }

    public static int machineFarmGrowthTicks() {
        return read(MACHINE_FARM_GROWTH_TICKS, DEFAULT_FARM_GROWTH_TICKS);
    }

    public static int machineMinerEnergyCapacity() {
        return read(MACHINE_MINER_ENERGY_CAPACITY, DEFAULT_MINER_ENERGY_CAPACITY);
    }

    public static int machineMinerEnergyPerBlock() {
        return read(MACHINE_MINER_ENERGY_PER_BLOCK, DEFAULT_MINER_ENERGY_PER_BLOCK);
    }

    public static int machineMinerColumnTicks() {
        return read(MACHINE_MINER_COLUMN_TICKS, DEFAULT_MINER_COLUMN_TICKS);
    }

    public static int machineMinerBlocksPerTick() {
        return read(MACHINE_MINER_BLOCKS_PER_TICK, DEFAULT_MINER_BLOCKS_PER_TICK);
    }

    public static int machineMinerFlushStacks() {
        return read(MACHINE_MINER_FLUSH_STACKS, DEFAULT_MINER_FLUSH_STACKS);
    }

    public static int machineLootEnergyCapacity() {
        return read(MACHINE_LOOT_ENERGY_CAPACITY, DEFAULT_LOOT_ENERGY_CAPACITY);
    }

    public static int machineLootEnergyPerRoll() {
        return read(MACHINE_LOOT_ENERGY_PER_ROLL, DEFAULT_LOOT_ENERGY_PER_ROLL);
    }

    public static int machineLootCycleTicks() {
        return read(MACHINE_LOOT_CYCLE_TICKS, DEFAULT_LOOT_CYCLE_TICKS);
    }

    public static int machineLootFlushStacks() {
        return read(MACHINE_LOOT_FLUSH_STACKS, DEFAULT_LOOT_FLUSH_STACKS);
    }

    public static int machineSpawnerFeCapacity() {
        return read(MACHINE_SPAWNER_FE_CAPACITY, DEFAULT_SPAWNER_FE_CAPACITY);
    }

    public static int machineSpawnerFePerRoll() {
        return read(MACHINE_SPAWNER_FE_PER_ROLL, DEFAULT_SPAWNER_FE_PER_ROLL);
    }

    public static int machineSpawnerFabricatorTicks() {
        return read(MACHINE_SPAWNER_FABRICATOR_TICKS, DEFAULT_SPAWNER_FABRICATOR_TICKS);
    }

    public static int machineSpawnerEggCap() {
        return read(MACHINE_SPAWNER_EGG_CAP, DEFAULT_SPAWNER_EGG_CAP);
    }

    public static int machineSpawnerRefillInterval() {
        return read(MACHINE_SPAWNER_REFILL_INTERVAL, DEFAULT_SPAWNER_REFILL_INTERVAL);
    }

    public static int simChamberEnergyCapacity() {
        return read(MACHINE_SIM_CHAMBER_FE_CAPACITY, DEFAULT_SIM_CHAMBER_FE_CAPACITY);
    }

    public static int simChamberCycleTicks() {
        return read(MACHINE_SIM_CHAMBER_CYCLE_TICKS, DEFAULT_SIM_CHAMBER_CYCLE_TICKS);
    }

    public static int simChamberFlushStacks() {
        return read(MACHINE_SIM_CHAMBER_FLUSH_STACKS, DEFAULT_SIM_CHAMBER_FLUSH_STACKS);
    }

    public static boolean simChamberStrictRules() {
        return read(MACHINE_SIM_CHAMBER_STRICT_RULES, DEFAULT_SIM_CHAMBER_STRICT_RULES);
    }

    public static int omniFabricatorEnergyCapacity() {
        return read(MACHINE_OMNI_FAB_FE_CAPACITY, DEFAULT_OMNI_FAB_FE_CAPACITY);
    }

    public static int omniFabricatorCycleTicks() {
        return read(MACHINE_OMNI_FAB_CYCLE_TICKS, DEFAULT_OMNI_FAB_CYCLE_TICKS);
    }

    public static int omniFabricatorEnergyPerCycle() {
        return read(MACHINE_OMNI_FAB_FE_PER_CYCLE, DEFAULT_OMNI_FAB_FE_PER_CYCLE);
    }

    public static int omniFabricatorFlushStacks() {
        return read(MACHINE_OMNI_FAB_FLUSH_STACKS, DEFAULT_OMNI_FAB_FLUSH_STACKS);
    }

    public static boolean omniFabricatorAllowBatch() {
        return read(MACHINE_OMNI_FAB_ALLOW_BATCH, DEFAULT_OMNI_FAB_ALLOW_BATCH);
    }

    /** 布尔配置的安全读取：配置未加载时回退默认值（与 {@link #read} 同理）。 */
    private static boolean read(ModConfigSpec.BooleanValue value, boolean fallback) {
        try {
            return value.get();
        } catch (RuntimeException | LinkageError ignored) {
            return fallback;
        }
    }
}
