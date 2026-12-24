package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.client.CraftlineTerminalScreen;
import dev.recursivecraft.content.ModContent;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.registration.IAdvancedRegistration;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.registration.IRecipeCategoryRegistration;
import mezz.jei.api.registration.IRecipeRegistration;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.api.constants.RecipeTypes;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import mezz.jei.api.recipe.advanced.IRecipeButtonControllerFactory;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.handlers.IGuiProperties;
import mezz.jei.api.gui.handlers.IScreenHandler;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;
import java.util.Optional;

@JeiPlugin
public final class RecursiveCraftJeiPlugin implements IModPlugin {
    private static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath(RecursiveCraftMod.MOD_ID, "jei_plugin");

    @Override
    public ResourceLocation getPluginUid() {
        return UID;
    }

    @Override
    public void registerCategories(IRecipeCategoryRegistration registration) {
        if(net.neoforged.fml.ModList.get().isLoaded("ae2lt")) registration.addRecipeCategories(new LightningGenerationJeiCategory(registration.getJeiHelpers().getGuiHelper()));
        if(net.neoforged.fml.ModList.get().isLoaded("occultism")) registration.addRecipeCategories(new PentaclePackageJeiCategory(registration.getJeiHelpers().getGuiHelper()));
        registration.addRecipeCategories(new MimeticUpgradeJeiCategory(registration.getJeiHelpers().getGuiHelper()),
                new LinkerUpgradeJeiCategory(registration.getJeiHelpers().getGuiHelper()),
                new HeatSourceJeiCategory(registration.getJeiHelpers().getGuiHelper()),
                new CrystalGrowingJeiCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(IRecipeRegistration registration) {
        if(net.neoforged.fml.ModList.get().isLoaded("ae2lt")) registration.addRecipes(LightningGenerationJeiCategory.TYPE, java.util.List.of(true));
        if(net.neoforged.fml.ModList.get().isLoaded("occultism")) {
            registration.addRecipes(PentaclePackageJeiCategory.TYPE,PentaclePackageJeiCategory.recipes());
            ModContent.PENTACLE_PACKAGES.values().forEach(item -> registration.addItemStackInfo(item.get().getDefaultInstance(),
                    net.minecraft.network.chat.Component.translatable("tooltip.recursivecraft.pentacle_tree"),
                    net.minecraft.network.chat.Component.translatable("tooltip.recursivecraft.pentacle_tools"),
                    net.minecraft.network.chat.Component.translatable("tooltip.recursivecraft.pentacle_place")));
        }
        registration.addRecipes(CrystalGrowingJeiCategory.TYPE, CrystalGrowingJeiCategory.recipes());
        registration.addRecipes(LinkerUpgradeJeiCategory.TYPE, LinkerUpgradeJeiCategory.displays());
        registration.addRecipes(MimeticUpgradeJeiCategory.TYPE, MimeticUpgradeJeiCategory.displays());
        registration.addRecipes(HeatSourceJeiCategory.TYPE,java.util.List.of(HeatSourceJeiCategory.summary()));
    }

    @Override public void registerRecipeCatalysts(mezz.jei.api.registration.IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(ModContent.NETWORK_LINKER.get().getDefaultInstance(), LinkerUpgradeJeiCategory.TYPE);
        registration.addRecipeCatalyst(ModContent.MIMETIC_TOOL.get().getDefaultInstance(), MimeticUpgradeJeiCategory.TYPE);
        registration.addRecipeCatalyst(ModContent.AUTO_FARM_ITEM.get().getDefaultInstance(), CrystalGrowingJeiCategory.TYPE);
    }

    @Override
    public void registerAdvanced(IAdvancedRegistration registration) {
        var icon = registration.getJeiHelpers().getGuiHelper()
                .createDrawableItemStack(ModContent.NETWORK_LINKER.get().getDefaultInstance());
        registration.addRecipeButtonFactory(new IRecipeButtonControllerFactory() {
            @Override
            public <T> IIconButtonController createButtonController(IRecipeLayoutDrawable<T> layout) {
                return JeiPlanButtonController.create(layout, icon);
            }
        });
    }

    @Override
    public void registerRecipeTransferHandlers(IRecipeTransferRegistration registration) {
        var helper = registration.getTransferHelper();
        registration.addRecipeTransferHandler(new LinkerJeiTransferHandler<>(RecipeTypes.SMITHING,
                NetworkLinkerUpgradeData.Upgrade.SMITHING, helper), RecipeTypes.SMITHING);
        // 切石升级已下线：不注册它的 JEI 转移箭头，否则点下去只会提示「需要切石升级」，
        // 而那个升级已经合不出来了（对照：铁砧 / 锻造台两条现在也提示不出结果，见 available()）。
        registration.addRecipeTransferHandler(new LinkerJeiTransferHandler<>(RecipeTypes.SMELTING,
                NetworkLinkerUpgradeData.Upgrade.SMELTING, helper), RecipeTypes.SMELTING);
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(dev.recursivecraft.client.MossInterfaceScreen.class, new MossInterfaceGhostHandler());
        registration.addGuiContainerHandler(dev.recursivecraft.client.MossInterfaceScreen.class, new mezz.jei.api.gui.handlers.IGuiContainerHandler<dev.recursivecraft.client.MossInterfaceScreen>() {
            @Override public java.util.List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(dev.recursivecraft.client.MossInterfaceScreen screen){return screen.extraAreas();}
        });
        registration.addGhostIngredientHandler(dev.recursivecraft.client.MossIOBusScreen.class, new MossIOBusGhostHandler());
        registration.addGuiContainerHandler(dev.recursivecraft.client.MossIOBusScreen.class, new mezz.jei.api.gui.handlers.IGuiContainerHandler<dev.recursivecraft.client.MossIOBusScreen>() {
            @Override public java.util.List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(dev.recursivecraft.client.MossIOBusScreen screen){return screen.extraAreas();}
        });
        registration.addGhostIngredientHandler(dev.recursivecraft.client.RecipeEditorScreen.class, new RecipeEditorGhostHandler());
        registration.addGuiScreenHandler(dev.recursivecraft.client.RecipeEditorScreen.class, new IScreenHandler<dev.recursivecraft.client.RecipeEditorScreen>() {
            @Override public IGuiProperties apply(dev.recursivecraft.client.RecipeEditorScreen screen) { return screen.jeiGuiProperties(); }
            @Override public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(IClickableIngredientFactory factory, dev.recursivecraft.client.RecipeEditorScreen screen, double x, double y) {
                var stack = screen.ingredientAt(x, y);
                return stack.isEmpty() ? Optional.empty() : factory.createBuilder(stack).buildWithArea((int)x, (int)y, 16, 16);
            }
        });
        // AE 终端只注册**一份** ghost 处理器：工具标记 + 磁铁面板的过滤框都在里面出落点。
        // （JEI 同一个屏幕类只能挂一份，注册两次会互相顶掉 —— 磁铁面板的 JEI 拖放就这么丢过一次。）
        registration.addGhostIngredientHandler((Class)appeng.client.gui.me.common.MEStorageScreen.class,
                new TerminalGhostHandler());
        registration.addGhostIngredientHandler(dev.recursivecraft.client.MiningRegionScreen.class,new MiningRegionGhostHandler());
        registration.addGhostIngredientHandler(dev.recursivecraft.client.ChunkMinerScreen.class,
                new dev.recursivecraft.client.integration.jei.ChunkMinerFilterGhostHandler());
        registration.addGhostIngredientHandler(dev.recursivecraft.client.MimeticToolScreen.class,
                new MimeticSilkGhostHandler());
        registration.addGuiScreenHandler(dev.recursivecraft.client.MimeticToolScreen.class,
                new IScreenHandler<dev.recursivecraft.client.MimeticToolScreen>() {
                    @Override public IGuiProperties apply(dev.recursivecraft.client.MimeticToolScreen screen) {
                        return screen.jeiGuiProperties();
                    }
                });
        // 蜜蜂工厂：鼠标压在蜜蜂格上时把**那只蜂**报给 JEI，于是 R/U 直接查它的繁殖 / 小食 / 产出 / 离心
        if (net.neoforged.fml.ModList.get().isLoaded("productivebees")) {
            registration.addGuiContainerHandler(
                    dev.recursivecraft.client.BeeBreedingFactoryScreen.class,
                    new dev.recursivecraft.client.integration.jei.BeeFactoryJeiHandler());
        }
        registration.addGuiContainerHandler((Class)appeng.client.gui.me.common.MEStorageScreen.class,
                new mezz.jei.api.gui.handlers.IGuiContainerHandler<appeng.client.gui.me.common.MEStorageScreen<?>>() {
                    @Override public java.util.List<net.minecraft.client.renderer.Rect2i> getGuiExtraAreas(
                            appeng.client.gui.me.common.MEStorageScreen<?> screen) {
                        var areas = new java.util.ArrayList<net.minecraft.client.renderer.Rect2i>();
                        dev.recursivecraft.client.AeTerminalButtons.addUpgradeAreas(screen, areas);
                        // 磁铁附加面板（352 宽、贴在终端右边）：也报给 JEI，别让它的物品列表压上来
                        var magnet = dev.recursivecraft.client.JoinedUpgradeSidecar.panelArea(screen);
                        if (magnet != null) areas.add(magnet);
                        var acceleration = dev.recursivecraft.client.AccelerationUpgradePanel.panelArea(screen);
                        if (acceleration != null) areas.add(acceleration);
                        var power = dev.recursivecraft.client.PowerInfoPanel.panelArea(screen);
                        if (power != null) areas.add(power);
                        if (screen instanceof dev.recursivecraft.client.NativeSmeltingTerminal terminal
                                && terminal.recursivecraft$isUpgradeOpen()) {
                            var layout=dev.recursivecraft.client.NativeSmeltingTerminalPanel.layout(screen,terminal);
                            areas.add(new net.minecraft.client.renderer.Rect2i(
                                    layout.x(),layout.y(),layout.width()+4,layout.height()+4));
                        }
                        return areas;
                    }
                });
        registration.addGuiScreenHandler(CraftlineTerminalScreen.class,
                new IScreenHandler<CraftlineTerminalScreen>() {
                    @Override
                    public IGuiProperties apply(CraftlineTerminalScreen screen) {
                        return screen.jeiGuiProperties();
                    }

                    @Override
                    public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(
                            IClickableIngredientFactory factory,
                            CraftlineTerminalScreen screen,
                            double mouseX,
                            double mouseY) {
                        return screen.jeiClickableIngredient(factory, mouseX, mouseY);
                    }
                });
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime jeiRuntime) {
        RecipeEditorJeiBridge.runtime(jeiRuntime);
        dev.recursivecraft.client.JeiSelectionOverlay.install(jeiRuntime);
        LightningGenerationJeiCategory.exposeIngredients(jeiRuntime);
        JeiCatalystIndex.rebuild(jeiRuntime);
        JeiBookmarkBridge.setRuntime(jeiRuntime);
    }

    @Override
    public void onRuntimeUnavailable() {
        RecipeEditorJeiBridge.runtime(null);
        dev.recursivecraft.client.JeiSelectionOverlay.uninstall();
        JeiCatalystIndex.clear();
        JeiBookmarkBridge.setRuntime(null);
    }
}
