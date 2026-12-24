package dev.recursivecraft.content;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.BeeFactoryPayloads;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 蜜蜂繁殖工厂的**条件注册模块**。
 *
 * <p>这台机器依赖资源蜜蜂（Productive Bees）的配方与物品，所以整块注册内容都放在这里，
 * 由调用方先判 {@code ModList.isLoaded("productivebees")} 再触碰 —— 触碰即触发静态初始化，
 * 而静态初始化里的 {@code DeferredRegister} 只能在注册事件之前建立（同 {@code HnnMachineContent} 的约定）。
 *
 * <p>本类自己**不 import 任何资源蜜蜂类型**（PB 只出现在方块实体与菜单的调用点），
 * 所以即使被误加载也不会 {@code NoClassDefFoundError}；真正的隔离由「不注册即不存在」保证。
 */
public final class BeeFactoryContent {
    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, RecursiveCraftMod.MOD_ID);

    public static final DeferredBlock<BeeBreedingFactoryBlock> BEE_BREEDING_FACTORY = BLOCKS.register(
            "bee_breeding_factory",
            () -> new BeeBreedingFactoryBlock(
                    BlockBehaviour.Properties.of().strength(3.5F, 6.0F).noOcclusion()));

    public static final DeferredItem<BlockItem> BEE_BREEDING_FACTORY_ITEM = ITEMS.register(
            "bee_breeding_factory",
            () -> new BlockItem(BEE_BREEDING_FACTORY.get(), new Item.Properties()));

    public static final Supplier<BlockEntityType<BeeBreedingFactoryBlockEntity>>
            BEE_BREEDING_FACTORY_ENTITY = BLOCK_ENTITIES.register(
                    "bee_breeding_factory",
                    () -> BlockEntityType.Builder.of(
                                    BeeBreedingFactoryBlockEntity::new, BEE_BREEDING_FACTORY.get())
                            .build(null));

    public static final Supplier<MenuType<BeeBreedingFactoryMenu>> BEE_BREEDING_FACTORY_MENU =
            MENUS.register(
                    "bee_breeding_factory",
                    () -> IMenuTypeExtension.create(BeeBreedingFactoryMenu::new));

    private BeeFactoryContent() {
    }

    public static void register(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        BeeFactoryPayloads.register(registrar);
    }

    /**
     * 机器对外的物品 / 流体面（漏斗、管道、其它模组的机器都从这里接）。
     *
     * <p>物品面 = 17 个机器格（蜜蜂 4 / 食物 4 / 离心输入 4 / 蜜蜂升级 2 / AE 升级 2 / 注入目标 1）；
     * 流体面**只出不进**（这台机器不消耗液体，产出液体可以被抽走）。
     */
    public static void registerCapabilities(
            net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,
                BEE_BREEDING_FACTORY_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.itemHandler());
        event.registerBlockEntity(
                net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK,
                BEE_BREEDING_FACTORY_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.fluidHandler());
    }

    public static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(BEE_BREEDING_FACTORY_ITEM.get());
        }
    }
}
