package dev.recursivecraft.content;

import appeng.api.AECapabilities;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.OmniLootFabricatorPayloads;
import dev.recursivecraft.network.SimChamberPayloads;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 对接敌对神经网络（HNN）的两台机器的**条件注册模块**。
 *
 * <p>本类是「装了 HNN 才存在」的全部注册内容的唯一入口：方块 / 物品 / 方块实体 / 菜单 /
 * 能力 / 创造标签页 / 网络包。调用方（{@code ModContent} 与 {@code CraftlineNetwork}）
 * 必须先判断 {@code ModList.get().isLoaded("hostilenetworks")} 再触碰本类 —— 触碰即触发
 * 静态初始化，而静态初始化里的 {@code DeferredRegister} 只能在注册事件之前建立。
 *
 * <p>本类本身**不 import 任何 HNN 类型**（HNN 只出现在 {@code compat.hnn} 子包），
 * 因此即使被误加载也不会 {@code NoClassDefFoundError}；真正的隔离由「不注册即不存在」保证。
 */
public final class HnnMachineContent {
    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, RecursiveCraftMod.MOD_ID);

    public static final DeferredBlock<SelfIteratingSimChamberBlock> SIM_CHAMBER = BLOCKS.register(
            "self_iterating_sim_chamber",
            () -> new SelfIteratingSimChamberBlock(SmallMachineBlock.lightWhenRunning(
                    BlockBehaviour.Properties.of().strength(5.0F, 6.0F).noOcclusion())));

    public static final DeferredItem<BlockItem> SIM_CHAMBER_ITEM = ITEMS.register(
            "self_iterating_sim_chamber",
            () -> new BlockItem(SIM_CHAMBER.get(), new Item.Properties()));

    public static final DeferredBlock<OmniLootFabricatorBlock> OMNI_FABRICATOR = BLOCKS.register(
            "omni_loot_fabricator",
            () -> new OmniLootFabricatorBlock(SmallMachineBlock.lightWhenRunning(
                    BlockBehaviour.Properties.of().strength(5.0F, 6.0F).noOcclusion())));

    public static final DeferredItem<BlockItem> OMNI_FABRICATOR_ITEM = ITEMS.register(
            "omni_loot_fabricator",
            () -> new BlockItem(OMNI_FABRICATOR.get(), new Item.Properties()));

    public static final Supplier<BlockEntityType<SelfIteratingSimChamberBlockEntity>> SIM_CHAMBER_ENTITY =
            BLOCK_ENTITIES.register(
                    "self_iterating_sim_chamber",
                    () -> BlockEntityType.Builder.of(
                                    SelfIteratingSimChamberBlockEntity::new, SIM_CHAMBER.get())
                            .build(null));

    public static final Supplier<BlockEntityType<OmniLootFabricatorBlockEntity>> OMNI_FABRICATOR_ENTITY =
            BLOCK_ENTITIES.register(
                    "omni_loot_fabricator",
                    () -> BlockEntityType.Builder.of(
                                    OmniLootFabricatorBlockEntity::new, OMNI_FABRICATOR.get())
                            .build(null));

    public static final Supplier<MenuType<SelfIteratingSimChamberMenu>> SIM_CHAMBER_MENU =
            MENUS.register("self_iterating_sim_chamber",
                    () -> IMenuTypeExtension.create(SelfIteratingSimChamberMenu::new));

    public static final Supplier<MenuType<OmniLootFabricatorMenu>> OMNI_FABRICATOR_MENU =
            MENUS.register("omni_loot_fabricator",
                    () -> IMenuTypeExtension.create(OmniLootFabricatorMenu::new));

    private HnnMachineContent() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
    }

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                AECapabilities.IN_WORLD_GRID_NODE_HOST,
                SIM_CHAMBER_ENTITY.get(),
                (blockEntity, ignoredContext) -> blockEntity);
        event.registerBlockEntity(
                AECapabilities.IN_WORLD_GRID_NODE_HOST,
                OMNI_FABRICATOR_ENTITY.get(),
                (blockEntity, ignoredContext) -> blockEntity);
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                SIM_CHAMBER_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                OMNI_FABRICATOR_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
        // 「本地」回传档要靠管道 / ME 输入总线把产物抽走，因此必须暴露物品能力。
        // 两个实现都只开放产出槽位供抽取，不接受外部输入（避免绕过机器的取料逻辑）。
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                SIM_CHAMBER_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.outputItemHandler());
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                OMNI_FABRICATOR_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.outputItemHandler());
    }

    public static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(SIM_CHAMBER_ITEM.get());
            event.accept(OMNI_FABRICATOR_ITEM.get());
        }
    }

    /** 把两台机器的界面网络包挂到主通道的注册器上（共用版本号，避免同命名空间出现双版本）。 */
    public static void registerPayloads(PayloadRegistrar registrar) {
        SimChamberPayloads.register(registrar);
        OmniLootFabricatorPayloads.register(registrar);
    }
}
