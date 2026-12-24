package dev.recursivecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.client.integration.jei.JeiCatalystIndex;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.MeAutoLightItem;
import dev.recursivecraft.content.MythicSpawnerContent;
import dev.recursivecraft.content.NetworkLinkerItem;
import dev.recursivecraft.content.ProjectionHelperItem;
import dev.recursivecraft.content.ProjectionMaterialTooltip;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.EntityScanPayloads;
import dev.recursivecraft.network.EnchantmentExchangerPayloads;
import dev.recursivecraft.network.LootFabricatorPayloads;
import dev.recursivecraft.network.ProjectionPayloads;
import dev.recursivecraft.network.VillagerTradePayloads;
import dev.recursivecraft.network.UtilityItemPayloads;
import dev.recursivecraft.network.ToolBagPayloads;
import dev.recursivecraft.network.SearchPayloads;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class RecursiveCraftClient {
    @SubscribeEvent
    public static void registerPowerNodeModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterGeometryLoaders event) {
        event.register(ResourceLocation.fromNamespaceAndPath(RecursiveCraftMod.MOD_ID,"power_node"),PowerNodeModelLoader.INSTANCE);
    }
    @SubscribeEvent
    public static void registerMachineWorkModels(net.neoforged.neoforge.client.event.ModelEvent.RegisterAdditional event) {
        MachineWorkModels.register(event);
        event.register(ScannerItemRenderer.BODY);
    }

    /** 加速状态的字画在方块六个面上，走实体渲染器（见 {@link AccelerationLabelRenderer}）。 */
    @SubscribeEvent
    public static void registerEntityRenderers(
            net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModContent.ACCELERATION_LABEL.get(),
                AccelerationLabelRenderer::new);
        event.registerBlockEntityRenderer(ModContent.LOOT_FABRICATOR_ENTITY.get(),InferenceRenderer::new);
        if(net.neoforged.fml.ModList.get().isLoaded("productivebees"))
            event.registerBlockEntityRenderer(dev.recursivecraft.content.BeeFactoryContent.BEE_BREEDING_FACTORY_ENTITY.get(),BeeFactoryRenderer::new);
    }

    private static long terminalOpenRequestedUntil;
    static final KeyMapping INFERENCE_KEY = new KeyMapping(
            "key.recursivecraft.inference", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_I, "key.categories.recursivecraft");
    static final KeyMapping RESTOCK_KEY = new KeyMapping(
            "key.recursivecraft.restock", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_SPACE, "key.categories.recursivecraft");
    static final KeyMapping TRANSFER_KEY = new KeyMapping(
            "key.recursivecraft.transfer", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_F, "key.categories.recursivecraft");
    static final KeyMapping OPEN_LINKER_KEY = new KeyMapping(
            "key.recursivecraft.open_linker", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_N, "key.categories.recursivecraft");
    static final KeyMapping PROJECTION_ROTATE_KEY = new KeyMapping(
            "key.recursivecraft.projection_rotate", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R, "key.categories.recursivecraft.projection");
    static final KeyMapping TOOL_BAG_KEY = new KeyMapping(
            "key.recursivecraft.tool_bag", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G, "key.categories.recursivecraft");
    static final KeyMapping ACCELERATE_KEY = new KeyMapping(
            "key.recursivecraft.accelerate", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_V, "key.categories.recursivecraft");
    static final KeyMapping MINING_KEY=new KeyMapping("key.recursivecraft.mining_toggle",net.neoforged.neoforge.client.settings.KeyConflictContext.IN_GAME,net.neoforged.neoforge.client.settings.KeyModifier.CONTROL,InputConstants.Type.KEYSYM,GLFW.GLFW_KEY_SPACE,"key.categories.recursivecraft");
    static final KeyMapping MAGNET_KEY = new KeyMapping(
            "key.recursivecraft.magnet", InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_M, "key.categories.recursivecraft");

    private RecursiveCraftClient() {
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            dev.recursivecraft.network.FeedingStatePayload.CLIENT_HANDLER = FeedingUpgradePanel::receiveFeeding;
            dev.recursivecraft.network.ScannerViewPayload.CLIENT_HANDLER = ScannerOverlay::receive;
            dev.recursivecraft.network.ScannerResultPayload.CLIENT_HANDLER = ScannerOverlay::receiveResult;
            CraftlinePayloads.TerminalState.CLIENT_HANDLER = RecursiveCraftClient::receiveState;
            dev.recursivecraft.network.MossBusLinkPayloads.State.CLIENT_HANDLER=MossBusLinkClient::receive;
            CraftlinePayloads.PlanPreview.CLIENT_HANDLER = RecursiveCraftClient::receivePreview;
            CraftlinePayloads.PlanPreviewSegment.CLIENT_HANDLER = RecursiveCraftClient::receivePreviewSegment;
            CraftlinePayloads.PlanChecklist.CLIENT_HANDLER = PlanningMaterialChecklistTracker::receive;
            CraftlinePayloads.PlanningSnapshot.CLIENT_HANDLER = ClientPlanningCoordinator::receive;
            CraftlinePayloads.OrderCompleted.CLIENT_HANDLER = RecursiveCraftClient::receiveOrderCompleted;
            CraftlinePayloads.SavedPlanReady.CLIENT_HANDLER = RecursiveCraftClient::receiveSavedPlanReady;
            CraftlinePayloads.FtbQuestMissing.CLIENT_HANDLER = RecursiveCraftClient::receiveFtbQuestMissing;
            CraftlinePayloads.OrderDetail.CLIENT_HANDLER = RecursiveCraftClient::receiveOrderDetail;
            dev.recursivecraft.network.OrderVisualsPayload.CLIENT_HANDLER = OrderVisualsClient::receive;
            dev.recursivecraft.network.MycelialPayload.CLIENT_HANDLER = MycelialRenderer::receive;
            dev.recursivecraft.network.TouhouAltarPayloads.State.CLIENT_HANDLER=TouhouAltarScreen::receive;
        CraftlinePayloads.MachineInferenceState.CLIENT_HANDLER =
                    RecursiveCraftClient::receiveMachineInference;
            CraftlinePayloads.ContainerAssistFeedback.CLIENT_HANDLER =
                    ContainerAssistOverlay::receive;
            dev.recursivecraft.network.BindingFeedbackPayload.CLIENT_HANDLER=BindingFeedbackOverlay::receive;
            CraftlinePayloads.RecipeIndexProgress.CLIENT_HANDLER =
                    RecipeIndexProgressOverlay::receive;
            EntityScanPayloads.State.CLIENT_HANDLER = RecursiveCraftClient::receiveEntityScans;
            LootFabricatorPayloads.State.CLIENT_HANDLER = RecursiveCraftClient::receiveLootFabricator;
            EnchantmentExchangerPayloads.State.CLIENT_HANDLER =
                    RecursiveCraftClient::receiveEnchantmentExchanger;
            VillagerTradePayloads.State.CLIENT_HANDLER = RecursiveCraftClient::receiveVillagerTrades;
            VillagerTradePayloads.Result.CLIENT_HANDLER = RecursiveCraftClient::receiveVillagerTradeResult;
            ProjectionPayloads.ScanProgress.CLIENT_HANDLER = ProjectionScanEffect::receive;
            dev.recursivecraft.network.ProjectionClipboardPayloads.Data.CLIENT_HANDLER = ProjectionClipboardClient::receive;
            ProjectionPayloads.Result.CLIENT_HANDLER = RecursiveCraftClient::receiveProjectionResult;
            ProjectionPayloads.Gap.CLIENT_HANDLER = RecursiveCraftClient::receiveProjectionGap;
            ProjectionPayloads.Animation.CLIENT_HANDLER = RecursiveCraftClient::receiveProjectionAnimation;
            ProjectionPayloads.History.CLIENT_HANDLER = RecursiveCraftClient::receiveProjectionHistory;
            UtilityItemPayloads.DetectorHighlights.CLIENT_HANDLER = ItemDetectorOverlay::receive;
            ToolBagPayloads.State.CLIENT_HANDLER = ToolBagClient::receive;
            dev.recursivecraft.network.MimeticToolPayloads.State.CLIENT_HANDLER = MimeticToolInput::receive;
            dev.recursivecraft.network.MimeticToolPayloads.Used.CLIENT_HANDLER = MimeticDurabilityOverlay::receive;
            dev.recursivecraft.network.MimeticChainPayloads.receiver = MimeticChainEffects::trace;
            SearchPayloads.EatenFoods.CLIENT_HANDLER = UneatenFoodSearchState::receive;
            dev.recursivecraft.network.TerminalConveniencePayloads.Recent.CLIENT_HANDLER = RecentCraftedItems::receive;
            dev.recursivecraft.network.ChunkMinerPayloads.FilterState.CLIENT_HANDLER =
                    RecursiveCraftClient::receiveChunkMinerFilter;
            dev.recursivecraft.network.ChunkMinerPayloads.Readout.CLIENT_HANDLER =
                    RecursiveCraftClient::receiveChunkMinerReadout;
            dev.recursivecraft.network.RegionPayloads.State.CLIENT_HANDLER =
                    RegionClientState::receive;
            dev.recursivecraft.network.RegionPayloads.Feedback.CLIENT_HANDLER =
                    (feedback) -> RegionClientState.feedback(feedback.text(), feedback.failed());
            dev.recursivecraft.network.RegionPayloads.MagnetState.CLIENT_HANDLER =
                    RegionClientState::receiveMagnet;
            dev.recursivecraft.network.BucketModePayloads.State.CLIENT_HANDLER = BucketModeClient::receive;
            dev.recursivecraft.network.MiningProgressPayload.CLIENT_HANDLER = MiningProgressOverlay::receive;
            dev.recursivecraft.network.WorldInteractionVisualPayload.CLIENT_HANDLER = WorldInteractionVisuals::receive;
            dev.recursivecraft.network.RegionPayloads.MiningState.CLIENT_HANDLER = RegionClientState::receiveMining;
            dev.recursivecraft.network.RegionPayloads.AccelState.CLIENT_HANDLER =
                    RegionClientState::receiveAccel;
            NetworkLinkerUpgradePayloads.State.CLIENT_HANDLER = NetworkLinkerUpgradeClient::receive;
            // 自动种植站的 ApricityUI 页面桥。AuiCompat 本身不引用 AUI 类，只有装了
            // apricityui 时 install() 才会加载 compat.aui.AuiFarmClient。
            if (dev.recursivecraft.compat.AuiCompat.available()) {
                dev.recursivecraft.compat.aui.AuiFarmClient.install();
            }
            dev.recursivecraft.network.TerminalFeaturePayloads.Reply.CLIENT_HANDLER = TerminalFeaturesClient::receive;
            if (net.neoforged.fml.ModList.get().isLoaded("hostilenetworks")) {
                dev.recursivecraft.network.SimChamberPayloads.State.CLIENT_HANDLER =
                        RecursiveCraftClient::receiveSimChamber;
                dev.recursivecraft.network.OmniLootFabricatorPayloads.State.CLIENT_HANDLER =
                        RecursiveCraftClient::receiveOmniFabricator;
            }
            NetworkLinkerItem.CLIENT_MACHINE_INTERACTION = RecursiveCraftClient::interactWithMachine;
            ProjectionHelperItem.CLIENT_OPEN_MAIN = ProjectionActions::standalone;
            if(net.neoforged.fml.ModList.get().isLoaded("productivebees"))
                NeoForge.EVENT_BUS.addListener(BeeFactoryRenderer::logout);
                NeoForge.EVENT_BUS.addListener(InferenceRenderer::logout);
            ProjectionPayloads.BuildProgress.CLIENT_HANDLER = ProjectionBuildOverlay::receive;
            ProjectionHelperItem.CLIENT_USE_ON = RecursiveCraftClient::interactWithProjection;
            MeAutoLightItem.CLIENT_OPEN_SCREEN = (hand, stack) ->
                    Minecraft.getInstance().setScreen(new AutoLightScreen(hand, stack));
            NeoForge.EVENT_BUS.addListener(ProjectionGhostRenderer::onRenderLevel);
            NeoForge.EVENT_BUS.addListener(ItemDetectorOverlay::onRenderLevel);
            NeoForge.EVENT_BUS.addListener(ProjectionMaterialSummaryTracker::onClientTick);
            NeoForge.EVENT_BUS.addListener(PlanningMaterialChecklistTracker::onClientTick);
            NeoForge.EVENT_BUS.addListener(PlanningMaterialChecklistTracker::onItemTooltip);
            NeoForge.EVENT_BUS.addListener(PlanningMaterialChecklistTracker::onGatherTooltip);
            BlockEntityRenderers.register(
                    ModContent.AUTO_FARM_ENTITY.get(), AutoFarmHologramRenderer::new);
            BlockEntityRenderers.register(
                    ModContent.CHUNK_MINER_ENTITY.get(), ChunkMinerHologramRenderer::new);
            if (MythicSpawnerContent.ENABLED) {
                BlockEntityRenderers.register(
                        MythicSpawnerContent.ME_SPAWNER_ENTITY.get(), MythicSpawnerRenderer::new);
            }
        });
    }

    static InteractionResult interactWithProjection(UseOnContext context) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return InteractionResult.PASS;
        BlockPos position = context.getClickedPos();
        if (ProjectionClientState.scanning) {
            if (!ProjectionClientState.scanBusy) {
                ProjectionClientState.scanBusy=true;
                PacketDistributor.sendToServer(new ProjectionPayloads.ScanStructure(position.asLong(),ProjectionClientState.preciseScan));
            }
            return InteractionResult.SUCCESS;
        }
        if (ProjectionClientState.selecting) {
            ProjectionClientState.pointB = position;
            ProjectionClientState.selectionReady = false;
            return InteractionResult.SUCCESS;
        }
        if (ProjectionClientState.ghostSchematic != null) {
            BlockPos anchor = position.relative(context.getClickedFace())
                    .offset(ProjectionClientState.anchorOffset);
            if (ProjectionClientState.ghostStructure) {
                PacketDistributor.sendToServer(new ProjectionPayloads.BuildStructure(
                        anchor.asLong(), ProjectionClientState.ghostName,
                        ProjectionClientState.rotation, ProjectionClientState.mirrorX,
                        ProjectionClientState.mirrorZ, ProjectionClientState.ghostSpatialMatrix,
                        ProjectionClientState.replaceBlocks, ProjectionClientState.replaceAir));
            } else {
                PacketDistributor.sendToServer(new ProjectionPayloads.Build(
                        anchor.asLong(), ProjectionClientState.ghostName,
                        ProjectionClientState.rotation, ProjectionClientState.mirrorX,
                        ProjectionClientState.mirrorZ, ProjectionClientState.ghostSpatialMatrix,
                        ProjectionClientState.replaceBlocks, ProjectionClientState.replaceAir));
            }
            ProjectionClientState.clearGhost();
            return InteractionResult.SUCCESS;
        }
        if (context.getLevel().getBlockEntity(position) instanceof appeng.blockentity.networking.ControllerBlockEntity) return InteractionResult.SUCCESS;
        if (minecraft.player.isShiftKeyDown()) {
            if (minecraft.level.getBlockEntity(position)
                    instanceof appeng.api.implementations.blockentities.IWirelessAccessPoint) {
                return InteractionResult.SUCCESS;
            }
            ProjectionClientState.beginScan();ProjectionClientState.scanBusy=true;
            PacketDistributor.sendToServer(new ProjectionPayloads.ScanStructure(position.asLong()));
            return InteractionResult.SUCCESS;
        }
        return InteractionResult.PASS;
    }

    @SubscribeEvent
    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(INFERENCE_KEY);
        event.register(RESTOCK_KEY);
        event.register(TRANSFER_KEY);
        event.register(OPEN_LINKER_KEY);
        event.register(PROJECTION_ROTATE_KEY);
        event.register(MINING_KEY);
        event.register(TOOL_BAG_KEY);
        event.register(MAGNET_KEY);
        event.register(ACCELERATE_KEY);
    }

    @SubscribeEvent
    public static void registerClientExtensions(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            private final ScannerItemRenderer renderer = new ScannerItemRenderer();
            @Override public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return renderer;
            }
        }, ModContent.ENTITY_SCANNER.get());
        event.registerItem(new IClientItemExtensions() {
            private final ToolBagItemRenderer renderer = new ToolBagItemRenderer();
            @Override public net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer getCustomRenderer() {
                return renderer;
            }
        }, ModContent.TOOL_BAG.get());
    }

    @SubscribeEvent
    public static void registerTooltipComponents(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(ProjectionMaterialTooltip.class, ProjectionMaterialClientTooltip::new);
        event.register(dev.recursivecraft.content.BeeFeedTooltip.class,
                BeeFeedClientTooltip::new);
    }

    @SubscribeEvent
    public static void registerMenuScreens(RegisterMenuScreensEvent event) {
        event.register(dev.recursivecraft.content.MossIOBusContent.MENU.get(), MossIOBusScreen::new);
        event.register(dev.recursivecraft.content.MossInterfaceContent.MENU.get(), MossIOBusScreen::new);
        event.register(dev.recursivecraft.content.PowerContent.MENU.get(), PowerNodeScreen::new);
        event.register(ModContent.MIMETIC_TOOL_MENU.get(), MimeticToolScreen::new);
        event.register(ModContent.MANUAL_PROVIDER_MENU.get(), ManualPatternProviderScreen::new);
        event.register(ModContent.CHUNK_MINER_MENU.get(), ChunkMinerScreen::new);
        event.register(ModContent.AUTO_FARM_MENU.get(), AutoFarmScreen::new);
        event.register(ModContent.FARM_RETENTION_MENU.get(), FarmRetentionScreen::new);
        event.register(ModContent.VILLAGER_TRADE_STATION_MENU.get(), VillagerTradeStationScreen::new);
        event.register(ModContent.LOOT_FABRICATOR_MENU.get(), LootFabricatorScreen::new);
        event.register(ModContent.MINING_REGION_MENU.get(), MiningRegionScreen::new);
        event.register(ModContent.ENCHANTMENT_EXCHANGER_MENU.get(), EnchantmentExchangerScreen::new);
        if (MythicSpawnerContent.ENABLED) {
            event.register(MythicSpawnerContent.ME_SPAWNER_MENU.get(), MythicSpawnerScreen::new);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("hostilenetworks")) {
            event.register(dev.recursivecraft.content.HnnMachineContent.SIM_CHAMBER_MENU.get(),
                    SelfIteratingSimChamberScreen::new);
            event.register(dev.recursivecraft.content.HnnMachineContent.OMNI_FABRICATOR_MENU.get(),
                    OmniLootFabricatorScreen::new);
        }
        if (net.neoforged.fml.ModList.get().isLoaded("productivebees")) {
            event.register(dev.recursivecraft.content.BeeFactoryContent.BEE_BREEDING_FACTORY_MENU.get(),
                    dev.recursivecraft.client.BeeBreedingFactoryScreen::new);
        }
    }

    static boolean canBindAt(BlockPos position) {
        Minecraft minecraft=Minecraft.getInstance();
        if(minecraft.level==null||minecraft.player==null||!minecraft.level.hasChunkAt(position))return false;
        var state=minecraft.level.getBlockState(position);
        if(dev.recursivecraft.runtime.VanillaStationSupport.isDefaultRecipeStation(state))return false;
        var controller=dev.recursivecraft.content.LargeMachineStructure.controller(minecraft.level,position);
        if(minecraft.level.getBlockEntity(controller) instanceof dev.recursivecraft.content.ConnectorBindable)return true;
        if(state.is(net.minecraft.world.level.block.Blocks.LIGHTNING_ROD)
                ||state.getBlock().getClass().getName().equals("com.moakiee.ae2lt.block.BuddingOverloadCrystalBlock"))return true;
        if(!dev.recursivecraft.runtime.VanillaStationSupport.explicitFamilies(state).isEmpty())return true;
        if(!JeiCatalystIndex.recipeTypesFor(new ItemStack(state.getBlock())).isEmpty())return true;
        var block=state.getBlock();
        return dev.recursivecraft.runtime.JustDireGooCompat.isGoo(state)
                ||block instanceof BrewingStandBlock||block instanceof EnchantingTableBlock
                ||block instanceof FurnaceBlock||block instanceof CampfireBlock
                ||block instanceof SmithingTableBlock||block instanceof StonecutterBlock;
    }

    static boolean interactWithMachine(BlockPos position, boolean remove) {
        return interactWithMachine(position,remove,false);
    }

    static boolean interactWithMachine(BlockPos position, boolean remove, boolean chain) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return false;
        if(!remove&&dev.recursivecraft.runtime.VanillaStationSupport.isDefaultRecipeStation(minecraft.level.getBlockState(position)))return false;
        BlockPos controller=dev.recursivecraft.content.LargeMachineStructure.controller(minecraft.level,position);
        if(minecraft.level.getBlockEntity(controller) instanceof dev.recursivecraft.content.ConnectorBindable){
            sendMachineBinding(controller,List.of(),remove,chain);return true;
        }
        if(minecraft.level.getBlockState(position).getBlock().getClass().getName()
                .equals("com.moakiee.ae2lt.block.BuddingOverloadCrystalBlock")||minecraft.level.getBlockState(position).is(net.minecraft.world.level.block.Blocks.LIGHTNING_ROD)){
            sendMachineBinding(position,List.of(),remove,chain);return true;
        }
        var nativeFamilies=dev.recursivecraft.runtime.VanillaStationSupport.explicitFamilies(minecraft.level.getBlockState(position));
        if(!nativeFamilies.isEmpty()){
            // Native adapters do not need a JEI layout scan or client-authored recipe snapshots.
            PacketDistributor.sendToServer(new CraftlinePayloads.BindMachine(position.asLong(),nativeFamilies.stream().sorted().toList(),List.of(),remove,chain));
            return true;
        }
        ItemStack catalyst = new ItemStack(minecraft.level.getBlockState(position).getBlock());
        List<ResourceLocation> types = JeiCatalystIndex.recipeTypesFor(catalyst).stream()
                .sorted().limit(32).toList();
        var stationId = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                minecraft.level.getBlockState(position).getBlock()).toString();
        if (stationId.equals("occultism:spirit_fire")) types = List.of(ResourceLocation.parse("occultism:spirit_fire"));
        if (stationId.equals("occultism:golden_sacrificial_bowl")) types = List.of(ResourceLocation.parse("occultism:ritual"));
        var explicit=dev.recursivecraft.runtime.VanillaStationSupport.explicitFamilies(minecraft.level.getBlockState(position));
        if(!explicit.isEmpty())types=explicit.stream().map(ResourceLocation::parse).toList();
        if (types.isEmpty()) {
            var block = minecraft.level.getBlockState(position).getBlock();
            if (dev.recursivecraft.runtime.JustDireGooCompat.isGoo(minecraft.level.getBlockState(position))) {
                // 凝胶块：即使 JEI 催化剂索引没收录，也按它的两个转化类别绑定
                // （ofJeiType 里已把 JEI uid 归一化到配方类型）。
                types = List.of(
                        ResourceLocation.parse("justdirethings:goo_spread_recipe"),
                        ResourceLocation.parse("justdirethings:goo_spread_recipe_tag"));
            } else if (block instanceof BrewingStandBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("brewing"));
            } else if (block instanceof EnchantingTableBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("enchanting"));
            } else if (block instanceof BlastFurnaceBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("blasting"));
            } else if (block instanceof SmokerBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("smoking"));
            } else if (block instanceof FurnaceBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("smelting"));
            } else if (block instanceof CampfireBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("campfire_cooking"));
            } else if (block instanceof SmithingTableBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("smithing"));
            } else if (block instanceof StonecutterBlock) {
                types = List.of(ResourceLocation.withDefaultNamespace("stonecutting"));
            } else {
                // Passing through is important: crouch-use on an ordinary block
                // must keep its vanilla/modded behavior and must not show a bind error.
                return false;
            }
        }
        if (remove) {
            sendMachineBinding(position, List.of(), true, chain);
            return true;
        }
        if (types.size() > 1) {
            minecraft.setScreen(new MachineMappingSelectionScreen(
                    minecraft.screen, position, types, chain));
            return true;
        }
        sendMachineBinding(position, types.stream().map(ResourceLocation::toString).toList(), false, chain);
        return true;
    }

    static void sendMachineBinding(BlockPos position, List<String> types, boolean remove) {
        sendMachineBinding(position,types,remove,false);
    }

    static void sendMachineBinding(BlockPos position, List<String> types, boolean remove, boolean chain) {
        List<ResourceLocation> parsedTypes = types.stream().map(ResourceLocation::tryParse)
                .filter(value -> value != null).toList();
        PacketDistributor.sendToServer(
                new CraftlinePayloads.BindMachine(
                        position.asLong(), types,
                        remove ? List.of() : JeiCatalystIndex.recipeSnapshotsFor(parsedTypes.stream()
                                .filter(type -> !type.toString().equals("occultism:ritual")
                                && !type.toString().equals("occultism:spirit_fire")).toList()), remove, chain),
                new CustomPacketPayload[0]);
    }

    private static void receiveState(CraftlinePayloads.TerminalState state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof CraftlineTerminalScreen current
                    && !current.acceptsPlanningRequest(state.clientRequestId())) return;
            OperationFeedback.notice(state.notice());
            if (minecraft.screen instanceof CraftlineTerminalScreen screen) {
                screen.updateState(state);
            } else if (!state.page().isEmpty()
                    && System.currentTimeMillis() <= terminalOpenRequestedUntil) {
                terminalOpenRequestedUntil = 0L;
                minecraft.setScreen(new CraftlineTerminalScreen(state));
            }
        });
    }

    static void openModTerminal(String page) {
        expectModTerminalOpen();
        PacketDistributor.sendToServer(new CraftlinePayloads.OpenModTerminal(page));
    }

    public static void expectModTerminalOpen() {
        terminalOpenRequestedUntil = System.currentTimeMillis() + 5_000L;
    }

    private static final java.util.concurrent.atomic.AtomicLong PLAN_CLICK_IDS = new java.util.concurrent.atomic.AtomicLong();

    /** Shared entry for JEI upgrade batches, bookmark selections and missing-material groups. */
    public static void planJeiSelection(java.util.List<CraftlinePayloads.ResourceAmount> selected) {
        if(selected.isEmpty())return;
        var goals=java.util.List.copyOf(selected);
        String target=dev.recursivecraft.runtime.JeiSelectionPlanning.target().wire();
        var recipe=new CraftlinePayloads.ExternalRecipeView(
                dev.recursivecraft.runtime.JeiSelectionPlanning.FAMILY,
                dev.recursivecraft.runtime.JeiSelectionPlanning.FAMILY,target,1,
                goals.stream().map(goal->new CraftlinePayloads.ExternalIngredientView(
                        java.util.List.of(goal.resource()),goal.amount(),1)).toList(),java.util.List.of());
        long requestId=beginPlanSwitch(target,1,recipe);
        PacketDistributor.sendToServer(new CraftlinePayloads.PlanJeiSelection(goals,requestId));
    }

    public static long beginPlanSwitch(String target, long count, CraftlinePayloads.ExternalRecipeView recipe) {
        long requestId = PLAN_CLICK_IDS.incrementAndGet();
        // The Screen opens locally now; a late state must not reopen it after Escape.
        terminalOpenRequestedUntil = 0L;
        ClientPlanningCoordinator.supersede();
        PREVIEW_ASSEMBLER.clear();
        Minecraft mc = Minecraft.getInstance();
        CraftlineTerminalScreen screen;
        if (mc.screen instanceof CraftlineTerminalScreen current) screen = current;
        else {
            // Return the carried stack and notify the server before replacing its container UI.
            if (mc.player != null) mc.player.closeContainer();
            screen = new CraftlineTerminalScreen(new CraftlinePayloads.TerminalState("", false,
                    java.util.List.of(), java.util.List.of(), "", "tree", java.util.List.of(), java.util.List.of()));
            screen.awaitTerminalState();
            mc.setScreen(screen);
        }
        screen.beginPlanSwitch(target, count, recipe, requestId);
        return requestId;
    }

    private static final PlanningPreviewAssembler PREVIEW_ASSEMBLER = new PlanningPreviewAssembler();

    private static void receivePreview(CraftlinePayloads.PlanPreview preview) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof CraftlineTerminalScreen screen && screen.acceptsPreview(preview)) {
                PREVIEW_ASSEMBLER.clear();
                screen.updatePreview(preview);
            }
        });
    }

    private static void receivePreviewSegment(CraftlinePayloads.PlanPreviewSegment segment) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (!(minecraft.screen instanceof CraftlineTerminalScreen current) || !current.acceptsPreview(segment.part())) return;
            CraftlinePayloads.PlanPreview preview = PREVIEW_ASSEMBLER.accept(segment);
            if (preview != null && minecraft.screen instanceof CraftlineTerminalScreen screen)
                screen.updatePreview(preview);
        });
    }

    private static void receiveOrderCompleted(CraftlinePayloads.OrderCompleted completed) {
        OperationFeedback.toast(Component.translatable("toast.recursivecraft.order_complete"),
                Component.translatable("toast.recursivecraft.order_complete.detail",
                        CraftlineTerminalScreen.resourceName(completed.target()), completed.count()));
    }

    private static void receiveSavedPlanReady(CraftlinePayloads.SavedPlanReady ready) {
        OperationFeedback.toast(Component.translatable("toast.recursivecraft.plan_ready"),
                Component.translatable("toast.recursivecraft.plan_ready.detail",
                        CraftlineTerminalScreen.resourceName(ready.target()), ready.count()));
    }
    private static void receiveFtbQuestMissing(CraftlinePayloads.FtbQuestMissing missing) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            int added = 0;
            for (ItemStack stack : missing.choices()) {
                if (dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.addBookmark(stack)) added++;
            }
            OperationFeedback.toast(
                    Component.translatable("toast.recursivecraft.ftb_missing"),
                    Component.translatable("toast.recursivecraft.ftb_missing.detail", missing.missing(), added));
        });
    }

    private static void receiveOrderDetail(CraftlinePayloads.OrderDetail detail) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof CraftlineTerminalScreen screen) {
                screen.updateOrderDetail(detail);
            }
        });
    }

    private static void receiveMachineInference(CraftlinePayloads.MachineInferenceState state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> MachineInferenceOverlay.receive(state));
    }

    private static void receiveEntityScans(EntityScanPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (state.scanner()) {
                minecraft.setScreen(new EntityScannerScreen(state));
            } else if (minecraft.screen instanceof MythicSpawnerScreen screen) {
                screen.updateEntityState(state);
            }
        });
    }

    private static void receiveLootFabricator(LootFabricatorPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof LootFabricatorScreen screen) {
                screen.updateState(state);
            }
        });
    }

    private static void receiveSimChamber(
            dev.recursivecraft.network.SimChamberPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof SelfIteratingSimChamberScreen screen) {
                screen.updateState(state);
            }
        });
    }

    private static void receiveOmniFabricator(
            dev.recursivecraft.network.OmniLootFabricatorPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof OmniLootFabricatorScreen screen) {
                screen.updateState(state);
            }
        });
    }

    private static void receiveChunkMinerFilter(
            dev.recursivecraft.network.ChunkMinerPayloads.FilterState state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof ChunkMinerScreen screen) {
                screen.updateFilterState(state);
            }
        });
    }

    private static void receiveChunkMinerReadout(
            dev.recursivecraft.network.ChunkMinerPayloads.Readout readout) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof ChunkMinerScreen screen) {
                screen.updateReadout(readout);
            }
        });
    }

    private static void receiveEnchantmentExchanger(EnchantmentExchangerPayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof EnchantmentExchangerScreen screen) {
                screen.updateState(state);
            }
        });
    }

    private static void receiveVillagerTrades(VillagerTradePayloads.State state) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof VillagerTradeStationScreen screen) {
                screen.updateState(state);
            }
        });
    }

    private static void receiveVillagerTradeResult(VillagerTradePayloads.Result result) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            OperationFeedback.show(result.success()
                    ? Component.translatable("gui.recursivecraft.villager_trade.result_success",
                            result.completed(), result.output().getHoverName(), result.outputCount())
                    : Component.translatable("message.recursivecraft.villager_trade." + result.error()), !result.success());
            if (minecraft.screen instanceof VillagerTradeStationScreen screen) {
                screen.updateResult(result);
            }
        });
    }

    private static void receiveProjectionResult(ProjectionPayloads.Result result) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if(!result.success() && ProjectionClipboardClient.pending())ProjectionClipboardClient.reset();
            OperationFeedback.show(Component.literal(result.message()), !result.success());
            if (minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.literal(result.message()), false);
            }
            if (result.success() && minecraft.screen instanceof ProjectionHelperScreen screen) {
                screen.refreshBlueprints();
            }
            if (result.success() && minecraft.screen instanceof ProjectionStructureScreen screen) {
                screen.refreshStructures();
            }
        });
    }

    private static void receiveProjectionGap(ProjectionPayloads.Gap gap) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            ProjectionMaterialSummaryTracker.receive(gap);
            ProjectionClientState.receiveStock(gap);
            if (minecraft.screen instanceof MissingMaterialScreen screen) screen.receive(gap);
            if (minecraft.screen instanceof ProjectionHelperScreen screen) {
                screen.updateGap(gap.name(), gap.entries());
            }
        });
    }

    private static void receiveProjectionAnimation(ProjectionPayloads.Animation animation) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.level == null) return;
            var state = dev.recursivecraft.schematic.SchematicReader.parseBlockState(
                    animation.state(), minecraft.level.registryAccess());
            if (!state.isAir()) {
                ProjectionClientState.addAnimation(
                        BlockPos.of(animation.position()), state, animation.durationTicks(), animation.reverse());
            }
        });
    }

    private static void receiveProjectionHistory(ProjectionPayloads.History history) {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.execute(() -> {
            if (minecraft.screen instanceof ProjectionUndoScreen screen) screen.updateHistory(history.entries());
        });
    }

}
