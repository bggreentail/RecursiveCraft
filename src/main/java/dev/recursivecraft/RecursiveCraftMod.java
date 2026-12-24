package dev.recursivecraft;

import com.mojang.logging.LogUtils;
import dev.recursivecraft.command.RecursiveCraftCommands;
import dev.recursivecraft.command.SchematicCommand;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.EntityScannerItem;
import dev.recursivecraft.content.MachineCardInteraction;
import dev.recursivecraft.content.MythicSpawnerContent;
import dev.recursivecraft.content.NetworkLinkerItem;
import dev.recursivecraft.network.CraftlineNetwork;
import dev.recursivecraft.runtime.OrderService;
import dev.recursivecraft.runtime.BindingService;
import dev.recursivecraft.runtime.PortableMerchantCapture;
import dev.recursivecraft.runtime.AutoLightService;
import dev.recursivecraft.runtime.ToolBagInteraction;
import dev.recursivecraft.runtime.RecipeIndexWarmupService;
import dev.recursivecraft.runtime.AeCraftRequestService;
import dev.recursivecraft.runtime.UneatenFoodSyncService;
import dev.recursivecraft.runtime.NetworkLinkerUpgradeService;
import dev.recursivecraft.integration.spawner.SpawnerEchoingService;
import dev.recursivecraft.integration.OptionalIntegrations;
import dev.recursivecraft.schematic.ProjectionBuildService;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(RecursiveCraftMod.MOD_ID)
public final class RecursiveCraftMod {
    public static final String MOD_ID = "recursivecraft";
    public static final Logger LOGGER = LogUtils.getLogger();

    public RecursiveCraftMod(IEventBus modEventBus, ModContainer modContainer) {
        dev.recursivecraft.config.ChineseConfigMigration.migrate(net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("recursivecraft-common.toml"));
        modContainer.registerConfig(ModConfig.Type.COMMON, RecursiveCraftConfig.SPEC);
        ModContent.register(modEventBus);
        dev.recursivecraft.content.ContainerPlannerContent.register(modEventBus);
        dev.recursivecraft.worldgen.InfectedIsland.register(modEventBus);
        dev.recursivecraft.content.MossIOBusContent.register(modEventBus);
        dev.recursivecraft.content.MossInterfaceContent.register(modEventBus);
        modEventBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(dev.recursivecraft.content.MossIOBusContent::setup));
        // 敌对神经网络（HNN）的两台机器是「装了才存在」的条件内容：注册入口必须在这里一次性挂全，
        // 且必须先判 isLoaded —— 触碰 HnnMachineContent 会触发它的静态 DeferredRegister 初始化。
        if (net.neoforged.fml.ModList.get().isLoaded("hostilenetworks")) {
            dev.recursivecraft.content.HnnMachineContent.register(modEventBus);
            modEventBus.addListener(dev.recursivecraft.content.HnnMachineContent::registerCapabilities);
            modEventBus.addListener(dev.recursivecraft.content.HnnMachineContent::addCreativeItems);
        }
        // 蜜蜂繁殖工厂依赖资源蜜蜂（Productive Bees）的配方与物品，同样是「装了才存在」的条件内容。
        if (net.neoforged.fml.ModList.get().isLoaded("productivebees")) {
            dev.recursivecraft.content.BeeFactoryContent.register(modEventBus);
            modEventBus.addListener(dev.recursivecraft.content.BeeFactoryContent::addCreativeItems);
            modEventBus.addListener(dev.recursivecraft.content.BeeFactoryContent::registerCapabilities);
            // Shift+右键蜜蜂 = 用 AE 里的空笼子把它装笼（同一个 isLoaded 分支里注册，
            // 没装 PB 的整合包根本不会加载那个类）
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    dev.recursivecraft.compat.bee.BeeCageCapture::onEntityInteract);
            // 右键实体常态走的是 interactAt 那条，只挂 EntityInteract 会一次都不触发
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    dev.recursivecraft.compat.bee.BeeCageCapture::onEntityInteractSpecific);
        }
        MythicSpawnerContent.register(modEventBus);
        modEventBus.addListener(ModContent::registerCapabilities);
        modEventBus.addListener(ModContent::registerTicketControllers);
        modEventBus.addListener(ModContent::addCreativeItems);
        modEventBus.addListener(CraftlineNetwork::register);
        modEventBus.addListener(this::commonSetup);
        NeoForge.EVENT_BUS.addListener(RecursiveCraftCommands::register);
        NeoForge.EVENT_BUS.addListener(SchematicCommand::register);
        NeoForge.EVENT_BUS.addListener(OrderService::onServerTick);
        NeoForge.EVENT_BUS.addListener(OrderService::onServerStarted);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.data.CraftlineSavedData::onLogin);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime::onLogout);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime::onStopping);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime::onStopped);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.data.InventoryTradeRecoveryData::tick);
        NeoForge.EVENT_BUS.addListener(ProjectionBuildService::onServerTick);
        NeoForge.EVENT_BUS.addListener(RecipeIndexWarmupService::onServerTick);
        NeoForge.EVENT_BUS.addListener(RecipeIndexWarmupService::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(RecipeIndexWarmupService::onServerStopped);
        NeoForge.EVENT_BUS.addListener(AeCraftRequestService::onServerTick);
        NeoForge.EVENT_BUS.addListener(BindingService::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(SpawnerEchoingService::onLivingDrops);
        NeoForge.EVENT_BUS.addListener(MachineCardInteraction::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.content.PentaclePackageItem::onRightClick);
        NeoForge.EVENT_BUS.addListener(EntityScannerItem::onEntityInteract);
        NeoForge.EVENT_BUS.addListener(PortableMerchantCapture::onEntityInteract);
        
        NeoForge.EVENT_BUS.addListener(ToolBagInteraction::onAttack);
        NeoForge.EVENT_BUS.addListener(ToolBagInteraction::onLeftClickBlock);
        NeoForge.EVENT_BUS.addListener(UneatenFoodSyncService::onLogin);
        NeoForge.EVENT_BUS.addListener(UneatenFoodSyncService::onUseFinished);
        // 选区是玩家级数据：登录时把该玩家的选区全量发一份（客户端只读缓存用于渲染）。
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.runtime.RegionService::onLogin);
        NeoForge.EVENT_BUS.addListener(NetworkLinkerUpgradeService::onServerTick);
        NeoForge.EVENT_BUS.addListener(dev.recursivecraft.replenishment.ReplenishmentService::onServerTick);
        OptionalIntegrations.bootstrap();
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(dev.recursivecraft.storage.MossCellHandler::register);
        event.enqueueWork(() -> appeng.api.networking.GridServices.register(
                dev.recursivecraft.storage.MossCraftBuffer.class,
                dev.recursivecraft.storage.MossCraftBuffer.class));
        event.enqueueWork(NetworkLinkerItem::registerAe2Linking);
        event.enqueueWork(() -> appeng.api.networking.GridServices.register(
                dev.recursivecraft.content.InventoryTradeGridService.class,
                dev.recursivecraft.content.InventoryTradeGridService.class));
    }
}
