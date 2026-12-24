package dev.recursivecraft.client;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.client.gui.Icon;
import appeng.client.gui.widgets.IconButton;
import appeng.menu.me.common.MEStorageMenu;
import net.minecraft.client.Minecraft;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.network.CraftlinePayloads;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * AE2 原生列负责定位四个常驻动作；左侧扩展列显示合成 CPU 和已安装的升级。
 * 所有入口使用同一种 IconButton（16×16 命中，18×20 底板，行距 22）。
 * 扩展列按钮、九宫格底板和 JEI 避让区共用本帧的布局。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class AeTerminalButtons {
    /** AE2 原图的本地副本：只修正切片边界，防止原版 left/right=0 把竖边重复平铺。 */
    private static final ResourceLocation TOOLBAR_STRIP =
            ResourceLocation.fromNamespaceAndPath("recursivecraft", "terminal_toolbar_bg");
    private static final ResourceLocation UPGRADE_GLYPHS =
            ResourceLocation.fromNamespaceAndPath("recursivecraft", "textures/gui/upgrade_toolbar_icons.png");

    /** 一个屏幕的挂载状态：进工具条的那几颗 + 需要我们自己换列摆的溢出部分。 */
    private static final java.util.Map<AbstractContainerScreen<?>, State> STATES =
            new java.util.WeakHashMap<>();
    private static final java.util.Map<Object, java.lang.ref.WeakReference<AbstractContainerScreen<?>>> TOOLBAR_SCREENS =
            new java.util.WeakHashMap<>();

    private static final class State {
        /** 已经交给 AE2 工具条的（**一次就够**：resize 会重新 init，但工具条本身不会清空）。 */
        final java.util.List<Button> inToolbar = new java.util.ArrayList<>();
        // Register the candidates once per init. Only unlocked buttons enter the layout.
        final java.util.List<ToolbarButton> candidates = new java.util.ArrayList<>();
        final java.util.List<ToolbarButton> overflow = new java.util.ArrayList<>();
        AeTerminalToolbarLayout layout;
        Object component;
        int mask = -1;

        void refresh(ItemStack opened) {
            boolean bag = opened.is(ModContent.TOOL_BAG.get());
            Object current = bag ? opened.get(net.minecraft.core.component.DataComponents.CONTAINER)
                    : opened.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            if (mask != -1 && current == component) return;
            component = current;
            ItemStack stack = bag ? ToolBagData.selectedShadow(opened) : opened;
            int flags = stack.is(ModContent.NETWORK_LINKER.get()) ? NetworkLinkerUpgradeData.load(stack).flags() : 0;
            if (flags == mask) return;
            mask = flags;
            overflow.clear();
            for (var button : candidates) {
                boolean show = button.required == null || (flags & button.required.mask()) != 0;
                button.visible = button.active = show;
                if (show) overflow.add(button);
                else button.setFocused(false);
            }
        }
    }

    private AeTerminalButtons() {
    }

    /**
     * ★ 挂在 <b>{@code Init.Pre}</b>：AE2 的 {@code init()} 里会把工具条里的按钮
     * "灌"进屏幕的组件列表（{@code WidgetContainer#populateScreen}），
     * 所以我们的按钮必须在那之前进工具条 —— 挂在 Post 会发现按钮根本没有渲染列表，
     * 位置算得再对也画不出来。
     */
    @SubscribeEvent
    public static void onScreenInitPre(ScreenEvent.Init.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        if (!(screen.getMenu() instanceof MEStorageMenu menu)) return;
        ItemStack openedStack=menu.getHost() instanceof ItemMenuHost<?> host ? host.getItemStack()
                : menu.getHost() instanceof dev.recursivecraft.content.ContainerPlannerBlockEntity planner ? planner.shadowLinker() : ItemStack.EMPTY;
        if(!openedStack.is(ModContent.NETWORK_LINKER.get())
                && !(openedStack.is(ModContent.TOOL_BAG.get())&&ToolBagData.selectedShadow(openedStack).is(ModContent.NETWORK_LINKER.get())))return;
        State state = STATES.computeIfAbsent(screen, ignored -> new State());
        if (screen instanceof dev.recursivecraft.mixin.AeBaseScreenAccessor accessor) {
            TOOLBAR_SCREENS.put(accessor.recursivecraft$getVerticalToolbar(), new java.lang.ref.WeakReference<>(screen));
        }
        state.layout = null;
        if (state.inToolbar.isEmpty()) {
            state.inToolbar.add(new ApprovedArtButton(TerminalToolbarArt.Art.PLANNING,
                    Component.translatable("gui.recursivecraft.open_tree"), null,
                    button -> RecursiveCraftClient.openModTerminal("tree")));
            state.inToolbar.add(new ApprovedArtButton(TerminalToolbarArt.Art.CRAFTING,
                    Component.translatable("gui.recursivecraft.open_orders"), null,
                    button -> RecursiveCraftClient.openModTerminal("orders")));
            state.inToolbar.add(new RegionButton());
            state.inToolbar.add(new PowerInfoButton(button -> PowerInfoPanel.toggle(Minecraft.getInstance().screen)));
            for (Button button : state.inToolbar) addToNativeToolbar(screen, button);
            state.candidates.add(new UpgradeGlyphButton(0, "growth", Component.literal("合成 CPU"), null,
                    button -> NetworkLinkerUpgradeClient.open("growth")));
            for (var upgrade : NetworkLinkerUpgradeData.Upgrade.values()) {
                if (!upgrade.available() || upgrade == NetworkLinkerUpgradeData.Upgrade.CHISEL) continue;
                var title = Component.translatable("gui.recursivecraft.linker_upgrade." + upgrade.id());
                Button.OnPress open = button -> NetworkLinkerUpgradeClient.open(upgrade.id());
                state.candidates.add(switch (upgrade) {
                    case POWER -> new ApprovedArtButton(TerminalToolbarArt.Art.POWER, title, upgrade, open);
                    case REPLENISHMENT -> new ApprovedArtButton(TerminalToolbarArt.Art.REPLENISHMENT, title, upgrade, open);
                    default -> new UpgradeGlyphButton(upgradeGlyphIndex(upgrade), upgrade.id(), title, upgrade, open);
                });
            }
        }
        state.refresh(openedStack);
    }

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)) return;
        State state = STATES.get(screen);
        if (state != null) {
            // 屏幕每次 init 都会清空组件列表，溢出那些要重新挂；位置在工具条背景绘制时统一算
            for (Button button : state.candidates) event.addListener(button);
        }
        if (screen.getMenu() instanceof EnchantmentMenu) {
            int x = sideButtonX(screen, 88);
            int y = Math.max(4, screen.getGuiTop());
            event.addListener(AeLightButton.create(x, y, 88, 20,
                    Component.translatable("gui.recursivecraft.enchantment_exchanger.return_item"), button ->
                            PacketDistributor.sendToServer(new CraftlinePayloads.RefillVanillaStation(
                                    screen.getMenu().containerId, "enchanting_return"))));
        }

        MachineInferenceOverlay.attach(screen);
    }

    /** 把一颗按钮挂进 AE2 的原生左侧工具条（位置/底图/行距全归 AE2 管）。 */
    private static void addToNativeToolbar(AbstractContainerScreen<?> screen, Button button) {
        if (!(screen instanceof dev.recursivecraft.mixin.AeBaseScreenAccessor accessor)) return;
        accessor.recursivecraft$addToLeftToolbar(button);
    }

    /** 夹具用：拿到"信息总览"那一颗真按钮（让它真点，而不是绕过按钮直接开面板）。 */
    public static Button powerInfoButton(AbstractContainerScreen<?> screen) {
        State state = STATES.get(screen);
        if (state != null) {
            for (Button button : state.inToolbar) if (button instanceof PowerInfoButton) return button;
        }
        for (var child : screen.children()) if (child instanceof PowerInfoButton button) return button;
        return null;
    }

    public static void addUpgradeAreas(AbstractContainerScreen<?> screen,
                                       java.util.List<net.minecraft.client.renderer.Rect2i> areas) {
        State state = STATES.get(screen);
        if (state == null || state.layout == null) return;
        var layout = state.layout;
        // AE2 already reserves the original strip, but not the extension below INFO.
        int extension = layout.columnHeight(0) - layout.nativeHeight();
        if (extension > 0) {
            areas.add(new net.minecraft.client.renderer.Rect2i(layout.columnX(0), layout.y() + layout.nativeHeight(),
                    layout.columnPitch(), extension));
        }
        for (int column = 1; column < layout.columns(); column++) {
            areas.add(new net.minecraft.client.renderer.Rect2i(layout.columnX(column), layout.y(),
                    layout.columnPitch(), layout.columnHeight(column)));
        }
    }

    /**
     * AE2 更新原生按钮后，使用本次绘制的 rect + bounds 统一定位背景和按钮。
     * 返回 true 时替换原生单列绘制；没有溢出则完整保留 AE2 的原生路径。
     */
    public static boolean drawOverflowStrips(Object bar, GuiGraphics graphics, net.minecraft.client.renderer.Rect2i rect) {
        var reference = TOOLBAR_SCREENS.get(bar);
        AbstractContainerScreen<?> screen = reference == null ? null : reference.get();
        State state = STATES.get(screen);
        if (state == null) return false;
        if (screen.getMenu() instanceof MEStorageMenu menu && menu.getHost() instanceof ItemMenuHost<?> host)
            state.refresh(host.getItemStack());
        if (state.overflow.isEmpty()) return false;
        if (!(bar instanceof appeng.client.gui.widgets.VerticalButtonBar self)) return false;
        var bounds = self.getBounds();
        if (bounds == null || bounds.getWidth() <= 0) return false;
        int baseX = rect.getX() + bounds.getX() - 2;
        int baseY = rect.getY() + bounds.getY() - 1;
        Button first = null;
        if (bar instanceof dev.recursivecraft.mixin.VerticalButtonBarAccessor buttons) {
            for (Button button : buttons.recursivecraft$getButtons()) {
                if (!button.visible) continue;
                first = button;
                break;
            }
        }
        if (first == null) return false;
        var layout = AeTerminalToolbarLayout.of(baseX, baseY, bounds.getWidth() + 1,
                bounds.getHeight() + 4, first.getX(), first.getY(), screen.height, state.overflow.size());
        state.layout = layout;
        for (int index = 0; index < state.overflow.size(); index++) {
            state.overflow.get(index).setPosition(layout.buttonX(index), layout.buttonY(index));
        }
        // Inner columns are never shorter: cover only the adjacent two-pixel bevel.
        for (int column = 0; column < layout.columns(); column++) {
            int extra = column == 0 ? 0 : 2;
            graphics.blitSprite(TOOLBAR_STRIP, layout.columnX(column), baseY, 1,
                    layout.columnPitch() + extra, layout.columnHeight(column));
        }
        return true;
    }

    /** Upgrade item fallback for sidecar headers; approved toolbar art is mapped separately. */
    static ItemStack upgradeIcon(NetworkLinkerUpgradeData.Upgrade upgrade) {
        return switch (upgrade) {
            case REPLENISHMENT -> Items.CHEST.getDefaultInstance();
            case FLUID -> Items.BUCKET.getDefaultInstance();
            case EXPERIENCE -> Items.EXPERIENCE_BOTTLE.getDefaultInstance();
            case ACCELERATION -> ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance();
            case ANVIL -> Items.ANVIL.getDefaultInstance();
            case SMITHING -> Items.SMITHING_TABLE.getDefaultInstance();
            case STONECUTTING -> Items.STONECUTTER.getDefaultInstance();
            case SMELTING -> Items.FURNACE.getDefaultInstance();
            case MAGNET -> ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance();
            case FEEDING -> Items.GOLDEN_APPLE.getDefaultInstance();
            case DETECTOR -> ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance();
            case PROJECTION -> ModContent.PROJECTION_HELPER.get().getDefaultInstance();
            case MINING -> net.minecraft.world.item.Items.NETHERITE_PICKAXE.getDefaultInstance();
            case TOOLS -> ModContent.TOOL_BAG_SHELL.get().getDefaultInstance();
            case LIGHTING -> Items.LANTERN.getDefaultInstance();
            case POWER -> dev.recursivecraft.content.PowerContent.INPUT_ITEM.get().getDefaultInstance();
            case CHISEL -> ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance();
        };
    }

    private static int sideButtonX(AbstractContainerScreen<?> screen, int width) {
        int x = screen.getGuiLeft() - width - 4;
        if (x < 4) x = Math.min(screen.width - width - 4,
                screen.getGuiLeft() + screen.getXSize() + 4);
        return x;
    }

    /** Row in the approved 48px OFF/ON art atlas; keep this separate from JEI item icons. */
    private static int upgradeGlyphIndex(NetworkLinkerUpgradeData.Upgrade upgrade) {
        return switch (upgrade) {
            case REPLENISHMENT -> 12;
            case FLUID -> 1;
            case EXPERIENCE -> 2;
            case ACCELERATION -> 3;
            case ANVIL -> 4;
            case SMITHING -> 5;
            case STONECUTTING -> 6;
            case SMELTING -> 7;
            case MAGNET -> 8;
            case FEEDING -> 9;
            case LIGHTING -> 10;
            case DETECTOR -> 11;
            case TOOLS -> 12;
            case PROJECTION -> 13;
            case MINING -> 14;
            case POWER -> 0;
            case CHISEL -> 5;
        };
    }

    /** One native hit box, button plate, hover displacement and depth for every mod action. */
    private abstract static class ToolbarButton extends IconButton {
        final NetworkLinkerUpgradeData.Upgrade required;
        final String page;

        ToolbarButton(String page, Component title, NetworkLinkerUpgradeData.Upgrade required, OnPress press) {
            super(press);
            this.page = page;
            this.required = required;
            setTooltip(Tooltip.create(title));
        }

        @Override protected Icon getIcon() { return Icon.BACKGROUND_UPGRADE; }

        boolean selected() {
            if (page == null) return false;
            var screen = Minecraft.getInstance().screen;
            if (TerminalSidecarPanel.isOpenOn(screen) && page.equals(TerminalSidecarPanel.active.page)) return true;
            return screen instanceof NativeSmeltingTerminal terminal && page.equals(terminal.recursivecraft$upgradePage());
        }

        @Override public final void renderWidget(GuiGraphics g, int mx, int my, float delta) {
            boolean hover = isHovered(), selected = selected();
            boolean down = hover && org.lwjgl.glfw.GLFW.glfwGetMouseButton(
                    Minecraft.getInstance().getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_MOUSE_BUTTON_LEFT)
                    == org.lwjgl.glfw.GLFW.GLFW_PRESS;
            int y = getY() + (hover ? 1 : 0);
            Icon plate = hover || selected ? Icon.TOOLBAR_BUTTON_BACKGROUND_HOVER
                    : isFocused() ? Icon.TOOLBAR_BUTTON_BACKGROUND_FOCUS : Icon.TOOLBAR_BUTTON_BACKGROUND;
            plate.getBlitter().dest(getX()-1, y, 18, 20).zOffset(2).blit(g);
            g.pose().pushPose();
            try {
                g.pose().translate(0,0,3);
                foreground(g, getX(), y + (down ? 2 : 1), hover, down, selected);
            } finally {
                g.pose().popPose();
            }
        }

        abstract void foreground(GuiGraphics g, int x, int y, boolean hover, boolean down, boolean selected);
    }

    private static final class ApprovedArtButton extends ToolbarButton {
        private final TerminalToolbarArt.Art art;
        private ApprovedArtButton(TerminalToolbarArt.Art art, Component title,
                                  NetworkLinkerUpgradeData.Upgrade required, OnPress press) {
            super(required == null ? null : required.id(), title, required, press);
            this.art = art;
        }
        @Override void foreground(GuiGraphics g, int x, int y, boolean hover, boolean down, boolean selected) {
            TerminalToolbarArt.draw(g, art, x, y, hover, down);
        }
    }

    private static final class UpgradeGlyphButton extends ToolbarButton {
        private final int glyphIndex;
        private UpgradeGlyphButton(int glyph, String page, Component title,
                                   NetworkLinkerUpgradeData.Upgrade required, OnPress press) {
            super(page, title, required, press);
            glyphIndex = glyph;
        }
        @Override void foreground(GuiGraphics g, int x, int y, boolean hover, boolean down, boolean selected) {
            g.blit(UPGRADE_GLYPHS, x, y, 16, 16, selected ? 48 : 0, glyphIndex*48, 48, 48, 96, 720);
        }
    }

    private static final class RegionButton extends ToolbarButton {
        private static Component title() {
            return Component.literal(RegionClientState.showAll() ? "隐藏全部选区" : "显示全部选区");
        }
        RegionButton() {
            super(null, title(), null, button -> {
                RegionClientState.setShowAll(!RegionClientState.showAll());
                button.setTooltip(Tooltip.create(title()));
            });
        }
        @Override boolean selected() { return RegionClientState.showAll(); }
        @Override protected Icon getIcon() { return selected() ? Icon.OVERLAY_ON : Icon.OVERLAY_OFF; }
        @Override void foreground(GuiGraphics g, int x, int y, boolean hover, boolean down, boolean selected) {
            getIcon().getBlitter().dest(x,y,16,16).blit(g);
        }
    }

    private static final class PowerInfoButton extends ToolbarButton {
        private PowerInfoButton(OnPress press) {
            super("info", Component.translatable("gui.recursivecraft.power_info"), null, press);
        }
        @Override boolean selected() { return PowerInfoPanel.isOpenOn(Minecraft.getInstance().screen); }
        @Override void foreground(GuiGraphics g, int x, int y, boolean hover, boolean down, boolean selected) {
            var font = Minecraft.getInstance().font;
            g.pose().translate(x+8, y+6, 0);
            g.pose().scale(.7F,.7F,1F);
            g.drawString(font, "INFO", -font.width("INFO")/2, 0, 0xFFFFFFFF, true);
        }
    }
}
