package dev.recursivecraft.content;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registries that exist only while a supported spawner mod is installed. */
public final class MythicSpawnerContent {
    public static final boolean ENABLED = MythicSpawnerCompat.isLoaded();

    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, RecursiveCraftMod.MOD_ID);

    public static DeferredBlock<MythicSpawnerBlock> ME_SPAWNER;
    public static DeferredItem<BlockItem> ME_SPAWNER_ITEM;
    public static DeferredItem<Item> ENTITY_SIMULATION_CARD;
    public static DeferredItem<Item> TRAVERSAL_CARD;
    public static DeferredItem<Item> SPAWN_EGG_FABRICATION_CARD;
    public static Supplier<BlockEntityType<MythicSpawnerBlockEntity>> ME_SPAWNER_ENTITY;
    public static Supplier<MenuType<MythicSpawnerMenu>> ME_SPAWNER_MENU;

    private MythicSpawnerContent() {
    }

    public static void register(IEventBus bus) {
        if (!ENABLED) {
            RecursiveCraftMod.LOGGER.info("Apothic spawner integration is disabled (mod not present)");
            return;
        }
        ME_SPAWNER = BLOCKS.register("me_spawner", () -> new MythicSpawnerBlock(
                BlockBehaviour.Properties.of().strength(2.5F, 6.0F)
                        .lightLevel(state -> state.getValue(MythicSpawnerBlock.LIT) ? 8 : 0).noOcclusion()));
        ME_SPAWNER_ITEM = ITEMS.register("me_spawner",
                () -> new BlockItem(ME_SPAWNER.get(), new Item.Properties()));
        ENTITY_SIMULATION_CARD = ITEMS.register("entity_simulation_card",
                () -> new Item(new Item.Properties().stacksTo(1)));
        TRAVERSAL_CARD = ITEMS.register("traversal_card", () -> new Item(new Item.Properties().stacksTo(1)));
        SPAWN_EGG_FABRICATION_CARD = ITEMS.register("spawn_egg_fabrication_card", () -> new Item(new Item.Properties().stacksTo(1)));
        ME_SPAWNER_ENTITY = BLOCK_ENTITIES.register("me_spawner",
                () -> BlockEntityType.Builder.of(MythicSpawnerBlockEntity::new, ME_SPAWNER.get())
                        .build(null));
        ME_SPAWNER_MENU = MENUS.register("me_spawner",
                () -> IMenuTypeExtension.create(MythicSpawnerMenu::new));

        BLOCKS.register(bus);
        ITEMS.register(bus);
        BLOCK_ENTITIES.register(bus);
        MENUS.register(bus);
        bus.addListener(MythicSpawnerContent::addCreativeItems);
        bus.addListener(MythicSpawnerContent::registerCapabilities);
        RecursiveCraftMod.LOGGER.info("Enabled optional Apothic spawner integration");
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                ME_SPAWNER_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
    }

    private static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (ENABLED && event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ME_SPAWNER_ITEM.get());
            event.accept(ENTITY_SIMULATION_CARD.get());
            event.accept(TRAVERSAL_CARD.get());
            event.accept(SPAWN_EGG_FABRICATION_CARD.get());
        }
    }
}
