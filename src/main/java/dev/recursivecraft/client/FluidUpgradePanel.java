package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compact joined fluid upgrade; native AE inventory remains interactive. */
@EventBusSubscriber(modid = dev.recursivecraft.RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class FluidUpgradePanel {
    static final int PANEL_W = 176;
    private static final int PANEL_H = 140;
    private static final int PAD = 8;
    private static final int TOGGLE_W = 34, TOGGLE_H = 24;

    private static Session current;

    private FluidUpgradePanel() {
    }

    static void attach(Screen screen, NetworkLinkerUpgradePayloads.State state) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"fluid");
        if (current == null || current.screen != container) current = new Session(container, state);
        else current.update(state);
        current.open = true;
        current.shell.show();
        installFilter(screen);
        syncReserve(current);
    }

    /** 流体页那支筛选会把 AE 库存筛成**非物品**（流体 / 化学品那些）；装它，收起时还回去。 */
    private static void installFilter(Screen screen) {
        if (screen instanceof NativeSmeltingTerminal terminal) {
            terminal.recursivecraft$openUpgrade("fluid");
        }
    }

    private static void releaseFilter(Session session) {
        session.shell.close();
        if (session.screen instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("fluid")) {
            terminal.recursivecraft$openUpgrade("");
        }
    }

    static void receive(NetworkLinkerUpgradePayloads.State state) {
        if (current == null) return;
        if (Minecraft.getInstance().screen != current.screen) return;
        current.update(state);
    }

    public static boolean isOpenOn(Screen screen) {
        return current != null && current.open && current.screen == screen;
    }

    public static void closeOn(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return;
        current.open = false;
        releaseFilter(current);
        syncReserve(current);
    }

    private static void syncReserve(Session session) {
        if (session.reserved == session.open) return;
        session.reserved = session.open;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.screen != session.screen) return;
        session.screen.resize(minecraft, session.screen.width, session.screen.height);
    }

    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mousePressed(current.shell.mouseX(x), current.shell.mouseY(y), button);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
        current.open = false;
        releaseFilter(current);
        syncReserve(current);
        return true;
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (current == null || !current.open || current.screen != event.getScreen()) return;
        current.render(event.getGuiGraphics(), (int) current.shell.mouseX(event.getMouseX()), (int) current.shell.mouseY(event.getMouseY()));
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) { current.shell.close(); current = null; }
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final JoinedUpgradeSidecar shell;
        NetworkLinkerUpgradePayloads.State state;
        boolean open, reserved;
        int left, top;

        Session(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
            this.screen = screen;
            this.shell = new JoinedUpgradeSidecar(screen, PANEL_H);
            this.state = state;
        }

        void update(NetworkLinkerUpgradePayloads.State next) {
            this.state = next;
        }

        void layout() {
            var geometry = shell.layout();
            left = geometry.x();
            top = geometry.y();
        }

        int fx(int x) {
            return left + 1 + x;
        }

        int fy(int y) {
            return top + 1 + y;
        }

        boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
            return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
        }

        boolean inside(double mouseX, double mouseY) {
            return shell.inside(mouseX, mouseY);
        }

        boolean mousePressed(double mx, double my, int button) {
            layout();
            if (!inside(mx, my)) return false;
            if (button != 0) return true;
            if (hit(mx, my, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                UpgradeClickSound.play();
                open = false;
                releaseFilter(this);
                syncReserve(this);
                return true;
            }
            if(hit(mx,my,PAD,110,80,20)) {UpgradeClickSound.play();BucketModeClient.begin();return true;}
            // ① 吸收液体开关：与筛选项一起提交（沿用老页面那一条 payload 口径）
            if (hit(mx, my, PANEL_W - PAD - TOGGLE_W, 38, TOGGLE_W, TOGGLE_H)) {
                UpgradeClickSound.play();
                configure(state.fluidFilter(), state.fluidEnabled() ? 0 : 1);
                return true;
            }
            // ② 筛选槽：空手 = 清空筛选；手上有带流体的容器 = 设成筛选（服务端会把手上的还回背包）
            if (hit(mx, my, PAD, 82, 18, 18)) {
                UpgradeClickSound.play();
                if (screen.getMenu().getCarried().isEmpty()) configure("", state.fluidEnabled() ? 1 : 0);
                else PacketDistributor.sendToServer(
                        new NetworkLinkerUpgradePayloads.PlaceCarried("fluid", "filter", 0));
                return true;
            }
            return true;
        }

        private void configure(String filter, int enabled) {
            PacketDistributor.sendToServer(
                    new NetworkLinkerUpgradePayloads.Configure("fluid", "fluid", filter, enabled));
        }

        private void separator(GuiGraphics g, int y) {
            g.fill(fx(PAD), fy(y), fx(PANEL_W - PAD), fy(y) + 1, AeUi.HILITE);
        }
        private void text(GuiGraphics g, String key, int x, int y, Object... args) {
            JoinedUpgradeSidecar.drawText(g, Component.translatable(key, args).getString(), fx(x), fy(y), AeUi.TEXT);
        }
        void render(GuiGraphics g, int mouseX, int mouseY) {
            layout();
            var font = Minecraft.getInstance().font;
            shell.begin(g);
            g.renderItem(new ItemStack(net.minecraft.world.item.Items.BUCKET), fx(PAD), fy(10));
            text(g, "gui.recursivecraft.linker_upgrade.fluid", PAD + 22, JoinedUpgradeSidecar.headerTextY(10));
            JoinedUpgradeSidecar.returnButton(g, fx(JoinedUpgradeSidecar.RETURN_X), fy(JoinedUpgradeSidecar.RETURN_Y),
                    hit(mouseX, mouseY, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            separator(g, 33);
            text(g, "gui.recursivecraft.compact.fluid_enabled", PAD, 44);
            JoinedUpgradeSidecar.toggleRow(g, fx(PANEL_W - PAD - TOGGLE_W), fy(38), state.fluidEnabled(),
                    hit(mouseX, mouseY, PANEL_W - PAD - TOGGLE_W, 38, TOGGLE_W, TOGGLE_H));
            separator(g, 66);
            text(g, "gui.recursivecraft.fluid.filter_title", PAD, 71);
            AeUi.slotFrame(g, fx(PAD), fy(82), AeUi.PANEL);
            drawResourceIcon(g, state.fluidFilter(), fx(PAD + 1), fy(83));
            String name = state.fluidFilter().isBlank() ? "" : displayName(state.fluidFilter());
            g.drawString(font, font.plainSubstrByWidth(name, PANEL_W - PAD * 2 - 24), fx(PAD + 24), fy(87), AeUi.TEXT, false);
            AeUi.button(g,fx(PAD),fy(110),80,20,hit(mouseX,mouseY,PAD,110,80,20));
            JoinedUpgradeSidecar.drawText(g,"桶模式",fx(PAD+22),fy(114),AeUi.buttonText(hit(mouseX,mouseY,PAD,110,80,20),true));
            shell.end(g);
        }

        private static String displayName(String wire) {
            CraftResource resource = CraftResource.parse(wire);
            if (resource == null) return wire;
            if (resource.kind() == CraftResource.Kind.ITEM) {
                return net.minecraft.core.registries.BuiltInRegistries.ITEM.get(resource.id())
                        .getDescription().getString();
            }
            var fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.get(resource.id());
            return fluid == null ? resource.id().toString() : fluid.getFluidType().getDescription().getString();
        }

        /**
         * 筛选项的图标：物品走 {@code renderItem}，流体走它的静止贴图 + tint。
         *
         * <p>与终端面板里 {@code drawResourceIcon} 同一套画法（那份是 private，这里照抄一份；
         * 两处口径要一起改的话记得同步）。
         */
        private void drawResourceIcon(GuiGraphics g, String wire, int x, int y) {
            CraftResource resource = CraftResource.parse(wire);
            if (resource == null) return;
            if (resource.kind() == CraftResource.Kind.ITEM) {
                var stack = resource.itemStack(screen.getMinecraft().level.registryAccess());
                if (!stack.isEmpty()) g.renderItem(stack, x, y);
                return;
            }
            if (resource.kind() != CraftResource.Kind.FLUID) return;
            var fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.get(resource.id());
            if (fluid == null) return;
            var stack = new net.neoforged.neoforge.fluids.FluidStack(fluid, 1000);
            var visual = net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions.of(fluid);
            var texture = visual.getStillTexture(stack);
            if (texture == null) return;
            int color = visual.getTintColor(stack);
            var sprite = screen.getMinecraft().getTextureAtlas(
                    net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).apply(texture);
            g.setColor((color >>> 16 & 255) / 255F, (color >>> 8 & 255) / 255F,
                    (color & 255) / 255F, (color >>> 24 & 255) / 255F);
            g.blit(x, y, 0, 16, 16, sprite);
            g.setColor(1, 1, 1, 1);
        }
    }
}
