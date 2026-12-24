package dev.recursivecraft.content;

import appeng.api.AECapabilities;
import dev.recursivecraft.RecursiveCraftMod;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.SimpleCraftingRecipeSerializer;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModContent {
    private static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> RECIPE_SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, RecursiveCraftMod.MOD_ID);

    private static final DeferredRegister<net.minecraft.world.item.crafting.RecipeType<?>> RECIPE_TYPES =
            DeferredRegister.create(Registries.RECIPE_TYPE, RecursiveCraftMod.MOD_ID);
    private static final DeferredRegister<net.minecraft.world.entity.EntityType<?>> ENTITY_TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, RecursiveCraftMod.MOD_ID);
    public static final java.util.List<String> PENTACLES = java.util.List.of(
            "craft_foliot", "craft_djinni", "craft_afrit", "craft_marid",
            "possess_foliot", "possess_djinni", "possess_afrit", "possess_marid", "possess_unbound_afrit",
            "summon_foliot", "summon_djinni", "summon_afrit", "summon_marid", "summon_unbound_afrit", "summon_unbound_marid",
            "contact_wild_spirit", "contact_eldritch_spirit", "resurrect_spirit");
    public static final java.util.Map<String, DeferredItem<PentaclePackageItem>> PENTACLE_PACKAGES = registerPentacles();
    private static java.util.Map<String, DeferredItem<PentaclePackageItem>> registerPentacles() {
        var items = new java.util.LinkedHashMap<String, DeferredItem<PentaclePackageItem>>();
        if (net.neoforged.fml.ModList.get().isLoaded("occultism")) {
            PENTACLES.forEach(path -> items.put(path, ITEMS.register("pentacle_" + path, () -> new PentaclePackageItem(path))));
        }
        return java.util.Collections.unmodifiableMap(items);
    }
    public static final Supplier<net.minecraft.world.item.crafting.RecipeType<PentaclePackageRecipe>> PENTACLE_PACKAGE_TYPE =
            RECIPE_TYPES.register("pentacle_package", () -> new net.minecraft.world.item.crafting.RecipeType<>() {});
    public static final Supplier<RecipeSerializer<PentaclePackageRecipe>> PENTACLE_PACKAGE_SERIALIZER =
            RECIPE_SERIALIZERS.register("pentacle_package", PentaclePackageRecipe.Serializer::new);
    public static final Supplier<net.minecraft.world.item.crafting.RecipeType<CrystalGrowingRecipe>> CRYSTAL_GROWING_TYPE =
            RECIPE_TYPES.register("crystal_growing", () -> new net.minecraft.world.item.crafting.RecipeType<CrystalGrowingRecipe>() {
                @Override public String toString() { return "recursivecraft:crystal_growing"; }
            });
    public static final Supplier<RecipeSerializer<CrystalGrowingRecipe>> CRYSTAL_GROWING_SERIALIZER =
            RECIPE_SERIALIZERS.register("crystal_growing", CrystalGrowingRecipe.Serializer::new);

    public static final TicketController CHUNK_MINER_TICKETS = new TicketController(
            ResourceLocation.fromNamespaceAndPath(RecursiveCraftMod.MOD_ID, "chunk_miner"));

    /**
     * 加速状态的显示载体（见 {@link AccelerationLabelEntity}）。无形、无重力、不入存档；
     * {@code updateInterval(1)} 让倍率 / 剩余秒数改动能立刻下发到客户端。
     */
    public static final Supplier<net.minecraft.world.entity.EntityType<AccelerationLabelEntity>> ACCELERATION_LABEL =
            ENTITY_TYPES.register(
                    "acceleration_label",
                    () -> net.minecraft.world.entity.EntityType.Builder
                            .<AccelerationLabelEntity>of(AccelerationLabelEntity::new,
                                    net.minecraft.world.entity.MobCategory.MISC)
                            .sized(0.1F, 0.1F)
                            .clientTrackingRange(64)
                            .updateInterval(1)
                            .build(RecursiveCraftMod.MOD_ID + ":acceleration_label"));

    public static final DeferredBlock<MachinePartBlock> MACHINE_PART = BLOCKS.register(
            "machine_part", () -> new MachinePartBlock(BlockBehaviour.Properties.of().strength(2.5F,6.0F)));
    public static final Supplier<BlockEntityType<MachinePartBlockEntity>> MACHINE_PART_ENTITY = BLOCK_ENTITIES.register(
            "machine_part", () -> BlockEntityType.Builder.of(MachinePartBlockEntity::new,MACHINE_PART.get()).build(null));
    /** Visible, itemless sentinel for schematic states unavailable in this modpack/version. */
    public static final DeferredBlock<net.minecraft.world.level.block.Block> PROJECTION_AIR = BLOCKS.register(
            "projection_air",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.of()
                    .noCollission().noOcclusion().instabreak().noLootTable()));

    public static final DeferredBlock<VillagerTradeStationBlock> VILLAGER_TRADE_STATION = BLOCKS.register(
            "villager_trade_station",
            () -> new VillagerTradeStationBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 6.0F).noOcclusion()));

    public static final DeferredItem<BlockItem> VILLAGER_TRADE_STATION_ITEM = ITEMS.register(
            "villager_trade_station",
            () -> new BlockItem(VILLAGER_TRADE_STATION.get(), new Item.Properties()));

    /** Definition item for AE's virtual villager-trade patterns; intentionally not in a creative tab. */
    public static final DeferredItem<Item> VILLAGER_TRADE_PATTERN = ITEMS.register(
            "villager_trade_pattern",
            () -> new Item(new Item.Properties().stacksTo(1)));

    /** Planning-only root for a JEI multi-selection; never inserted into an inventory. */
    public static final DeferredItem<Item> JEI_SELECTION = ITEMS.register(
            "jei_selection", () -> new Item(new Item.Properties().stacksTo(1)));

    /** Internal AE job identity; never exposed as a obtainable item or inserted into storage. */
    public static final DeferredItem<Item> NATIVE_ORDER_RECEIPT = ITEMS.register(
            "native_order_receipt", () -> new Item(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ManualPatternItem> MANUAL_PATTERN = ITEMS.register("manual_pattern", () -> new ManualPatternItem(new Item.Properties().stacksTo(1)));
    public static final DeferredItem<Item> MOSS_CRYSTAL = ITEMS.registerSimpleItem("moss_crystal");
    /** Crystal Science's own purified crystal, grown from its moss seed. */
    public static final DeferredItem<? extends Item> PURE_MOSS_CRYSTAL =
            net.neoforged.fml.ModList.get().isLoaded("ae2cs")
                    ? MossCrystalScienceIntegration.registerPureCrystal() : null;
    /** Optional AE2 Crystal Science seed, owned by its item registry rather than ours. */
    public static final DeferredItem<? extends Item> MOSS_CRYSTAL_SEED =
            net.neoforged.fml.ModList.get().isLoaded("ae2cs")
                    ? MossCrystalScienceIntegration.registerSeed(PURE_MOSS_CRYSTAL) : null;
    public static final DeferredItem<Item> MOSS_DUST = ITEMS.registerSimpleItem("moss_dust");
    public static final DeferredItem<Item> CHARGED_MOSS_CRYSTAL = ITEMS.registerSimpleItem("charged_moss_crystal");
    public static final DeferredBlock<net.minecraft.world.level.block.Block> MOSS_BLOCK = BLOCKS.registerSimpleBlock("moss_crystal_block", BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.AMETHYST));
    public static final DeferredItem<BlockItem> MOSS_BLOCK_ITEM = ITEMS.register("moss_crystal_block", () -> new BlockItem(MOSS_BLOCK.get(), new Item.Properties()));
    public static final DeferredBlock<MossBuddingBlock> MOSS_MOTHER_ROCK = BLOCKS.register("moss_mother_rock", () -> new MossBuddingBlock(3, BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.AMETHYST)));
    public static final DeferredItem<BlockItem> MOSS_MOTHER_ROCK_ITEM = ITEMS.register("moss_mother_rock", () -> new BlockItem(MOSS_MOTHER_ROCK.get(), new Item.Properties()));
    public static final DeferredBlock<MossBuddingBlock> FLAWED_MOSS_MOTHER_ROCK = BLOCKS.register("flawed_moss_mother_rock", () -> new MossBuddingBlock(2, BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.AMETHYST)));
    public static final DeferredItem<BlockItem> FLAWED_MOSS_MOTHER_ROCK_ITEM = ITEMS.register("flawed_moss_mother_rock", () -> new BlockItem(FLAWED_MOSS_MOTHER_ROCK.get(), new Item.Properties()));
    public static final DeferredBlock<MossBuddingBlock> CHIPPED_MOSS_MOTHER_ROCK = BLOCKS.register("chipped_moss_mother_rock", () -> new MossBuddingBlock(1, BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.AMETHYST)));
    public static final DeferredItem<BlockItem> CHIPPED_MOSS_MOTHER_ROCK_ITEM = ITEMS.register("chipped_moss_mother_rock", () -> new BlockItem(CHIPPED_MOSS_MOTHER_ROCK.get(), new Item.Properties()));
    public static final DeferredBlock<MossBuddingBlock> DAMAGED_MOSS_MOTHER_ROCK = BLOCKS.register("damaged_moss_mother_rock", () -> new MossBuddingBlock(0, BlockBehaviour.Properties.of().strength(3.0F).requiresCorrectToolForDrops().sound(net.minecraft.world.level.block.SoundType.AMETHYST)));
    public static final DeferredItem<BlockItem> DAMAGED_MOSS_MOTHER_ROCK_ITEM = ITEMS.register("damaged_moss_mother_rock", () -> new BlockItem(DAMAGED_MOSS_MOTHER_ROCK.get(), new Item.Properties()));
    public static final DeferredBlock<MossCrystalBudBlock> SMALL_MOSS_BUD = BLOCKS.register("small_moss_bud", () -> new MossCrystalBudBlock(3, 4, BlockBehaviour.Properties.of().strength(1.5F).noOcclusion().sound(net.minecraft.world.level.block.SoundType.SMALL_AMETHYST_BUD)));
    public static final DeferredBlock<MossCrystalBudBlock> MEDIUM_MOSS_BUD = BLOCKS.register("medium_moss_bud", () -> new MossCrystalBudBlock(4, 3, BlockBehaviour.Properties.of().strength(1.5F).noOcclusion().sound(net.minecraft.world.level.block.SoundType.MEDIUM_AMETHYST_BUD)));
    public static final DeferredBlock<MossCrystalBudBlock> LARGE_MOSS_BUD = BLOCKS.register("large_moss_bud", () -> new MossCrystalBudBlock(5, 3, BlockBehaviour.Properties.of().strength(1.5F).noOcclusion().sound(net.minecraft.world.level.block.SoundType.LARGE_AMETHYST_BUD)));
    public static final DeferredBlock<MossCrystalBudBlock> MOSS_CLUSTER = BLOCKS.register("moss_cluster", () -> new MossCrystalBudBlock(7, 3, BlockBehaviour.Properties.of().strength(1.5F).noOcclusion().sound(net.minecraft.world.level.block.SoundType.AMETHYST_CLUSTER)));
    public static final DeferredItem<BlockItem> SMALL_MOSS_BUD_ITEM = ITEMS.register("small_moss_bud", () -> new BlockItem(SMALL_MOSS_BUD.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> MEDIUM_MOSS_BUD_ITEM = ITEMS.register("medium_moss_bud", () -> new BlockItem(MEDIUM_MOSS_BUD.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> LARGE_MOSS_BUD_ITEM = ITEMS.register("large_moss_bud", () -> new BlockItem(LARGE_MOSS_BUD.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> MOSS_CLUSTER_ITEM = ITEMS.register("moss_cluster", () -> new BlockItem(MOSS_CLUSTER.get(), new Item.Properties()));
    public static final DeferredBlock<ManualPatternProviderBlock> MANUAL_PROVIDER = BLOCKS.register("manual_pattern_provider", () -> new ManualPatternProviderBlock(BlockBehaviour.Properties.of().strength(2.2F, 6)));
    public static final DeferredItem<BlockItem> MANUAL_PROVIDER_ITEM = ITEMS.register("manual_pattern_provider", () -> new BlockItem(MANUAL_PROVIDER.get(), new Item.Properties()));
    public static final Supplier<BlockEntityType<ManualPatternProviderBlockEntity>> MANUAL_PROVIDER_ENTITY = BLOCK_ENTITIES.register("manual_pattern_provider", () -> BlockEntityType.Builder.of(ManualPatternProviderBlockEntity::new, MANUAL_PROVIDER.get()).build(null));
    public static final Supplier<MenuType<MimeticToolMenu>> MIMETIC_TOOL_MENU = MENUS.register("mimetic_tool", () -> IMenuTypeExtension.create(MimeticToolMenu::new));
    public static final Supplier<MenuType<ManualPatternProviderMenu>> MANUAL_PROVIDER_MENU = MENUS.register("manual_pattern_provider", () -> IMenuTypeExtension.create(ManualPatternProviderMenu::new));

    public static final DeferredItem<NetworkLinkerItem> NETWORK_LINKER = ITEMS.register(
            "network_linker",
            () -> new NetworkLinkerItem(new Item.Properties()));

    /** Planning outputs only: server unlocks the linker directly and never inserts these into AE. */
    public static final java.util.Map<NetworkLinkerUpgradeData.Upgrade, DeferredItem<Item>> VIRTUAL_UPGRADES =
            registerVirtualUpgrades();
    public static final java.util.Map<MimeticToolData.Upgrade, DeferredItem<Item>> VIRTUAL_MIMETIC_UPGRADES =
            registerVirtualMimeticUpgrades();
    private static java.util.Map<MimeticToolData.Upgrade, DeferredItem<Item>> registerVirtualMimeticUpgrades() {
        var items = new java.util.EnumMap<MimeticToolData.Upgrade, DeferredItem<Item>>(MimeticToolData.Upgrade.class);
        for (var upgrade : MimeticToolData.Upgrade.values())
            items.put(upgrade, ITEMS.register("virtual_mimetic_upgrade_" + upgrade.id(),
                    () -> new Item(new Item.Properties().stacksTo(1))));
        return java.util.Map.copyOf(items);
    }
    private static java.util.Map<NetworkLinkerUpgradeData.Upgrade, DeferredItem<Item>> registerVirtualUpgrades() {
        var items = new java.util.EnumMap<NetworkLinkerUpgradeData.Upgrade, DeferredItem<Item>>(
                NetworkLinkerUpgradeData.Upgrade.class);
        for (var upgrade : NetworkLinkerUpgradeData.Upgrade.values()) if (upgrade.available())
            items.put(upgrade, ITEMS.register("virtual_upgrade_" + upgrade.id(),
                    () -> new Item(new Item.Properties().stacksTo(1))));
        return java.util.Map.copyOf(items);
    }

    public static final DeferredItem<Item> TIME = ITEMS.register("time", () -> new Item(new Item.Properties().stacksTo(1)));

    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_ACCELERATION_UPGRADE =
            upgradeSerializer("network_linker_acceleration_upgrade", NetworkLinkerUpgradeData.Upgrade.ACCELERATION);

    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_FLUID_UPGRADE =
            upgradeSerializer("network_linker_fluid_upgrade", NetworkLinkerUpgradeData.Upgrade.FLUID);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_EXPERIENCE_UPGRADE =
            upgradeSerializer("network_linker_experience_upgrade", NetworkLinkerUpgradeData.Upgrade.EXPERIENCE);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_SMITHING_UPGRADE =
            upgradeSerializer("network_linker_smithing_upgrade", NetworkLinkerUpgradeData.Upgrade.SMITHING);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_SMELTING_UPGRADE =
            upgradeSerializer("network_linker_smelting_upgrade", NetworkLinkerUpgradeData.Upgrade.SMELTING);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_MAGNET_UPGRADE =
            upgradeSerializer("network_linker_magnet_upgrade", NetworkLinkerUpgradeData.Upgrade.MAGNET);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_LIGHTING_UPGRADE =
            upgradeSerializer("network_linker_lighting_upgrade", NetworkLinkerUpgradeData.Upgrade.LIGHTING);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_DETECTOR_UPGRADE =
            upgradeSerializer("network_linker_detector_upgrade", NetworkLinkerUpgradeData.Upgrade.DETECTOR);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_MINING_UPGRADE = upgradeSerializer("network_linker_mining_upgrade", NetworkLinkerUpgradeData.Upgrade.MINING);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_PROJECTION_UPGRADE =
            upgradeSerializer("network_linker_projection_upgrade", NetworkLinkerUpgradeData.Upgrade.PROJECTION);
    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_FEEDING_UPGRADE =
            upgradeSerializer("network_linker_feeding_upgrade", NetworkLinkerUpgradeData.Upgrade.FEEDING);

    public static final DeferredItem<AlphaPackItem> ALPHA_PACK = ITEMS.register(
            "alpha_pack",
            () -> new AlphaPackItem(new Item.Properties()));

    public static final Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> LINKER_TOOLS_UPGRADE =
            upgradeSerializer("network_linker_tools_upgrade", NetworkLinkerUpgradeData.Upgrade.TOOLS);

    public static final DeferredItem<ToolBagItem> TOOL_BAG = ITEMS.register(
            "tool_bag",
            () -> new ToolBagItem(new Item.Properties()));

    public static final DeferredItem<MimeticToolItem> MIMETIC_TOOL = ITEMS.register(
            "mimetic_tool", () -> new MimeticToolItem(new Item.Properties()));

    /** Normal generated-model stack used by the tool bag's dynamic renderer. */
    public static final DeferredItem<Item> TOOL_BAG_SHELL = ITEMS.register(
            "tool_bag_shell",
            () -> new Item(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<ProjectionHelperItem> PROJECTION_HELPER = ITEMS.register(
            "projection_helper",
            () -> new ProjectionHelperItem(new Item.Properties()));

    public static final DeferredItem<Item> STRUCTURE_MATRIX = ITEMS.register(
            "structure_matrix", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> LOGIC_MATRIX = ITEMS.register(
            "logic_matrix", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> ENERGY_MATRIX = ITEMS.register(
            "energy_matrix", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> MATTER_MATRIX = ITEMS.register(
            "matter_matrix", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> SPATIAL_MATRIX = ITEMS.register(
            "spatial_matrix", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<Item> SINGULARITY_MATRIX = ITEMS.register(
            "singularity_matrix", () -> new Item(new Item.Properties().stacksTo(16)));

    public static final DeferredItem<EntityScannerItem> ENTITY_SCANNER = ITEMS.register(
            "entity_scanner",
            () -> new EntityScannerItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<MeAutoLightItem> ME_AUTO_LIGHT = ITEMS.register(
            "me_auto_light",
            () -> new MeAutoLightItem(new Item.Properties().stacksTo(1)));

    public static final DeferredItem<PortableMerchantItem> PORTABLE_PIGLIN = ITEMS.register(
            "portable_piglin",
            () -> new PortableMerchantItem(
                    PortableMerchantItem.Kind.PIGLIN, new Item.Properties().stacksTo(1)));

    public static final DeferredItem<PortableMerchantItem> PORTABLE_WANDERING_TRADER = ITEMS.register(
            "portable_wandering_trader",
            () -> new PortableMerchantItem(
                    PortableMerchantItem.Kind.WANDERING_TRADER, new Item.Properties().stacksTo(1)));

    /** Virtual JEI-only item; deliberately omitted from creative tabs. */
    public static final DeferredItem<ProjectionMaterialSummaryItem> PROJECTION_MATERIAL_SUMMARY = ITEMS.register(
            "projection_material_summary",
            () -> new ProjectionMaterialSummaryItem(new Item.Properties()));

    public static final DeferredBlock<ChunkMinerBlock> CHUNK_MINER = BLOCKS.register(
            "chunk_miner",
            () -> new ChunkMinerBlock(BlockBehaviour.Properties.of().strength(2.5F, 6.0F).noOcclusion()));

    public static final DeferredItem<BlockItem> CHUNK_MINER_ITEM = ITEMS.register(
            "chunk_miner",
            () -> new LargeMachineBlockItem(CHUNK_MINER.get(), new Item.Properties()));

    public static final DeferredBlock<AutoFarmBlock> AUTO_FARM = BLOCKS.register(
            "auto_farm",
            () -> new AutoFarmBlock(BlockBehaviour.Properties.of().strength(2.5F, 6.0F).noOcclusion()));

    public static final DeferredItem<BlockItem> AUTO_FARM_ITEM = ITEMS.register(
            "auto_farm",
            () -> new LargeMachineBlockItem(AUTO_FARM.get(), new Item.Properties()));

    public static final DeferredBlock<LootFabricatorBlock> LOOT_FABRICATOR = BLOCKS.register(
            "loot_fabricator",
            () -> new LootFabricatorBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 6.0F).noOcclusion().lightLevel(ignored -> 5)));

    public static final DeferredItem<BlockItem> LOOT_FABRICATOR_ITEM = ITEMS.register(
            "loot_fabricator",
            () -> new BlockItem(LOOT_FABRICATOR.get(), new Item.Properties()));

    public static final DeferredBlock<EnchantmentExchangerBlock> ENCHANTMENT_EXCHANGER = BLOCKS.register(
            "enchantment_exchanger",
            () -> new EnchantmentExchangerBlock(BlockBehaviour.Properties.of()
                    .strength(2.5F, 6.0F).noOcclusion().lightLevel(ignored -> 4)));

    public static final DeferredItem<BlockItem> ENCHANTMENT_EXCHANGER_ITEM = ITEMS.register(
            "enchantment_exchanger",
            () -> new BlockItem(ENCHANTMENT_EXCHANGER.get(), new Item.Properties()));

    /** Original stack limit for silk/efficiency cards; speed and fortune now use one-card tiers. */
    public static final int UPGRADE_CARD_LIMIT = 4;

    public static final DeferredItem<Item> FORTUNE_CARD = tieredCard("fortune_card",TieredUpgradePolicy.Kind.FORTUNE,1);
    public static final DeferredItem<Item> FORTUNE_CARD_2 = tieredCard("fortune_card_2",TieredUpgradePolicy.Kind.FORTUNE,2);
    public static final DeferredItem<Item> FORTUNE_CARD_3 = tieredCard("fortune_card_3",TieredUpgradePolicy.Kind.FORTUNE,3);
    public static final DeferredItem<Item> FORTUNE_CARD_4 = tieredCard("fortune_card_4",TieredUpgradePolicy.Kind.FORTUNE,4);
    public static final DeferredItem<Item> SPEED_CARD = tieredCard("speed_card",TieredUpgradePolicy.Kind.SPEED,1);
    public static final DeferredItem<Item> SPEED_CARD_2 = tieredCard("speed_card_2",TieredUpgradePolicy.Kind.SPEED,2);
    public static final DeferredItem<Item> SPEED_CARD_3 = tieredCard("speed_card_3",TieredUpgradePolicy.Kind.SPEED,3);
    public static final DeferredItem<Item> SPEED_CARD_4 = tieredCard("speed_card_4",TieredUpgradePolicy.Kind.SPEED,4);
    private static DeferredItem<Item> tieredCard(String name,TieredUpgradePolicy.Kind kind,int level) {
        return ITEMS.register(name,()->new TieredUpgradeCardItem(kind,level));
    }

    public static final DeferredItem<Item> SEED_RETENTION_CARD = ITEMS.register(
            "seed_retention_card", () -> new Item(new Item.Properties().stacksTo(1)) {
                @Override public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context,
                        java.util.List<net.minecraft.network.chat.Component> lines, net.minecraft.world.item.TooltipFlag flag) {
                    super.appendHoverText(stack,context,lines,flag);
                    lines.add(net.minecraft.network.chat.Component.translatable("tooltip.recursivecraft.seed_retention_card")
                            .withStyle(net.minecraft.ChatFormatting.GRAY));
                }
            });

    public static final DeferredItem<Item> SILK_TOUCH_CARD = ITEMS.register(
            "silk_touch_card",
            () -> new Item(new Item.Properties().stacksTo(UPGRADE_CARD_LIMIT)));

    public static final DeferredItem<Item> ENERGY_EFFICIENCY_CARD = ITEMS.register(
            "energy_efficiency_card",
            () -> new Item(new Item.Properties().stacksTo(UPGRADE_CARD_LIMIT)));

    public static final Supplier<BlockEntityType<VillagerTradeStationBlockEntity>> VILLAGER_TRADE_STATION_ENTITY =
            BLOCK_ENTITIES.register(
                    "villager_trade_station",
                    () -> BlockEntityType.Builder.of(
                                    VillagerTradeStationBlockEntity::new, VILLAGER_TRADE_STATION.get())
                            .build(null));

    public static final Supplier<BlockEntityType<ChunkMinerBlockEntity>> CHUNK_MINER_ENTITY =
            BLOCK_ENTITIES.register(
                    "chunk_miner",
                    () -> BlockEntityType.Builder.of(ChunkMinerBlockEntity::new, CHUNK_MINER.get())
                            .build(null));

    public static final Supplier<BlockEntityType<AutoFarmBlockEntity>> AUTO_FARM_ENTITY =
            BLOCK_ENTITIES.register(
                    "auto_farm",
                    () -> BlockEntityType.Builder.of(AutoFarmBlockEntity::new, AUTO_FARM.get())
                            .build(null));

    public static final Supplier<BlockEntityType<LootFabricatorBlockEntity>> LOOT_FABRICATOR_ENTITY =
            BLOCK_ENTITIES.register(
                    "loot_fabricator",
                    () -> BlockEntityType.Builder.of(
                                    LootFabricatorBlockEntity::new, LOOT_FABRICATOR.get())
                            .build(null));

    public static final Supplier<BlockEntityType<EnchantmentExchangerBlockEntity>> ENCHANTMENT_EXCHANGER_ENTITY =
            BLOCK_ENTITIES.register(
                    "enchantment_exchanger",
                    () -> BlockEntityType.Builder.of(
                                    EnchantmentExchangerBlockEntity::new, ENCHANTMENT_EXCHANGER.get())
                            .build(null));

    public static final Supplier<MenuType<ChunkMinerMenu>> CHUNK_MINER_MENU = MENUS.register(
            "chunk_miner",
            () -> IMenuTypeExtension.create(ChunkMinerMenu::new));

    public static final Supplier<MenuType<FarmRetentionMenu>> FARM_RETENTION_MENU = MENUS.register(
            "farm_retention", () -> IMenuTypeExtension.create(FarmRetentionMenu::new));

    public static final Supplier<MenuType<AutoFarmMenu>> AUTO_FARM_MENU = MENUS.register(
            "auto_farm",
            () -> IMenuTypeExtension.create(AutoFarmMenu::new));

    public static final Supplier<MenuType<MiningRegionMenu>> MINING_REGION_MENU=MENUS.register("mining_region",()->IMenuTypeExtension.create(MiningRegionMenu::new));
    public static final Supplier<MenuType<LootFabricatorMenu>> LOOT_FABRICATOR_MENU = MENUS.register(
            "loot_fabricator",
            () -> IMenuTypeExtension.create(LootFabricatorMenu::new));

    public static final Supplier<MenuType<VillagerTradeStationMenu>> VILLAGER_TRADE_STATION_MENU = MENUS.register(
            "villager_trade_station",
            () -> IMenuTypeExtension.create(VillagerTradeStationMenu::new));

    public static final Supplier<MenuType<EnchantmentExchangerMenu>> ENCHANTMENT_EXCHANGER_MENU = MENUS.register(
            "enchantment_exchanger",
            () -> IMenuTypeExtension.create(EnchantmentExchangerMenu::new));

    private ModContent() {
    }

    public static void register(IEventBus modEventBus) {
        PowerContent.register(modEventBus);
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);
        ENTITY_TYPES.register(modEventBus);
        MENUS.register(modEventBus);
        RECIPE_SERIALIZERS.register(modEventBus);
        RECIPE_TYPES.register(modEventBus);
    }

    public static void registerCapabilities(RegisterCapabilitiesEvent event) {
        PowerContent.capabilities(event);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, MANUAL_PROVIDER_ENTITY.get(), (be, side) -> be.itemReturns);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, MANUAL_PROVIDER_ENTITY.get(), (be, side) -> be.fluidReturns);
        event.registerBlockEntity(AECapabilities.GENERIC_INTERNAL_INV, MANUAL_PROVIDER_ENTITY.get(), (be, side) -> be.returns);
        event.registerBlockEntity(AECapabilities.ME_STORAGE, MANUAL_PROVIDER_ENTITY.get(), (be, side) -> be.returns);
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, MANUAL_PROVIDER_ENTITY.get(), (be, side) -> be);
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,MACHINE_PART_ENTITY.get(),(be,side)->be);
        event.registerBlock(Capabilities.EnergyStorage.BLOCK,
                (level,pos,state,be,side) -> MachineEdgeCapabilities.energy(level,pos,state,side),MACHINE_PART.get());
        event.registerBlock(Capabilities.FluidHandler.BLOCK,
                (level,pos,state,be,side) -> MachineEdgeCapabilities.fluid(level,pos,state,side),MACHINE_PART.get());
        event.registerBlock(Capabilities.ItemHandler.BLOCK,
                (level,pos,state,be,side) -> level.hasChunkAt(MachinePartBlock.controller(pos,state))
                        && level.getBlockState(MachinePartBlock.controller(pos,state)).getBlock() instanceof LargeMachineBlock
                        ? level.getCapability(Capabilities.ItemHandler.BLOCK,MachinePartBlock.controller(pos,state),side):null,MACHINE_PART.get());
        event.registerBlockEntity(
                AECapabilities.IN_WORLD_GRID_NODE_HOST,
                VILLAGER_TRADE_STATION_ENTITY.get(),
                (blockEntity, ignoredContext) -> blockEntity);
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                CHUNK_MINER_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                AUTO_FARM_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
        event.registerBlockEntity(
                Capabilities.EnergyStorage.BLOCK,
                LOOT_FABRICATOR_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.energyStorage());
        event.registerBlockEntity(
                Capabilities.FluidHandler.BLOCK,
                AUTO_FARM_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.fluidHandler());
        // ApricityUI 的 block_entity 容器取的就是这个能力（先 UP 后无方向）。
        // 没有它，auto_farm.html 里手写的 21 个真实槽会全部退化成展示槽。
        event.registerBlockEntity(
                Capabilities.ItemHandler.BLOCK,
                AUTO_FARM_ENTITY.get(),
                (blockEntity, ignoredSide) -> blockEntity.itemHandler());
    }

    public static void registerTicketControllers(RegisterTicketControllersEvent event) {
        event.register(CHUNK_MINER_TICKETS);
    }

    public static void addCreativeItems(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(MANUAL_PROVIDER_ITEM.get());
            event.accept(MOSS_CRYSTAL.get());
            event.accept(MOSS_DUST.get());
            event.accept(CHARGED_MOSS_CRYSTAL.get());
            event.accept(MOSS_BLOCK_ITEM.get());
            event.accept(MOSS_MOTHER_ROCK_ITEM.get());
            event.accept(FLAWED_MOSS_MOTHER_ROCK_ITEM.get());
            event.accept(CHIPPED_MOSS_MOTHER_ROCK_ITEM.get());
            event.accept(DAMAGED_MOSS_MOTHER_ROCK_ITEM.get());
            event.accept(SMALL_MOSS_BUD_ITEM.get());
            event.accept(MEDIUM_MOSS_BUD_ITEM.get());
            event.accept(LARGE_MOSS_BUD_ITEM.get());
            event.accept(MOSS_CLUSTER_ITEM.get());
            PENTACLE_PACKAGES.values().forEach(item -> event.accept(item.get()));
            event.accept(PowerContent.INPUT_ITEM.get());
            event.accept(PowerContent.OUTPUT_ITEM.get());
            event.accept(NETWORK_LINKER.get());
            event.accept(ALPHA_PACK.get());
            event.accept(TOOL_BAG.get());
            event.accept(MIMETIC_TOOL.get());
            event.accept(PROJECTION_HELPER.get());
            event.accept(STRUCTURE_MATRIX.get());
            event.accept(LOGIC_MATRIX.get());
            event.accept(ENERGY_MATRIX.get());
            event.accept(MATTER_MATRIX.get());
            event.accept(SPATIAL_MATRIX.get());
            event.accept(SINGULARITY_MATRIX.get());
            event.accept(ENTITY_SCANNER.get());
            
            event.accept(PORTABLE_PIGLIN.get());
            event.accept(PORTABLE_WANDERING_TRADER.get());
            event.accept(VILLAGER_TRADE_STATION_ITEM.get());
            event.accept(CHUNK_MINER_ITEM.get());
            event.accept(AUTO_FARM_ITEM.get());
            event.accept(LOOT_FABRICATOR_ITEM.get());
            event.accept(ENCHANTMENT_EXCHANGER_ITEM.get());
            event.accept(FORTUNE_CARD.get());
            event.accept(FORTUNE_CARD_2.get());event.accept(FORTUNE_CARD_3.get());event.accept(FORTUNE_CARD_4.get());
            event.accept(SPEED_CARD.get());event.accept(SPEED_CARD_2.get());event.accept(SPEED_CARD_3.get());event.accept(SPEED_CARD_4.get());
            event.accept(SILK_TOUCH_CARD.get());
            event.accept(ENERGY_EFFICIENCY_CARD.get());
            event.accept(SEED_RETENTION_CARD.get());
        }
    }

    private static Supplier<RecipeSerializer<NetworkLinkerUpgradeRecipe>> upgradeSerializer(
            String name, NetworkLinkerUpgradeData.Upgrade upgrade) {
        return RECIPE_SERIALIZERS.register(name, () -> new SimpleCraftingRecipeSerializer<>(
                category -> new NetworkLinkerUpgradeRecipe(category, upgrade)));
    }

    public static RecipeSerializer<?> linkerUpgradeSerializer(NetworkLinkerUpgradeData.Upgrade upgrade) {
        return switch (upgrade) {
            case FLUID -> LINKER_FLUID_UPGRADE.get();
            case EXPERIENCE -> LINKER_EXPERIENCE_UPGRADE.get();
            case ACCELERATION -> LINKER_ACCELERATION_UPGRADE.get();
            case SMITHING -> LINKER_SMITHING_UPGRADE.get();
            case ANVIL, STONECUTTING -> throw new IllegalArgumentException("Removed linker upgrade");
            case SMELTING -> LINKER_SMELTING_UPGRADE.get();
            case MAGNET -> LINKER_MAGNET_UPGRADE.get();
            case FEEDING -> LINKER_FEEDING_UPGRADE.get();
            case LIGHTING -> LINKER_LIGHTING_UPGRADE.get();
            case DETECTOR -> LINKER_DETECTOR_UPGRADE.get();
            case PROJECTION -> LINKER_PROJECTION_UPGRADE.get();
            case MINING -> LINKER_MINING_UPGRADE.get();
            case TOOLS -> LINKER_TOOLS_UPGRADE.get();
            case POWER, REPLENISHMENT -> throw new IllegalArgumentException("Virtual upgrade only");
            case CHISEL -> throw new IllegalArgumentException("Virtual upgrade only");
        };
    }
}
