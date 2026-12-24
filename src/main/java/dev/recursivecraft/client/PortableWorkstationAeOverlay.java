package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.AnvilScreen;
import net.minecraft.client.gui.screens.inventory.SmithingScreen;
import net.minecraft.client.gui.screens.inventory.StonecutterScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** A compact, filtered AE inventory shelf kept above portable vanilla workstation screens. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class PortableWorkstationAeOverlay {
    private static String expected = "";
    private static Session session;
    private PortableWorkstationAeOverlay() { }

    static void expect(String page) { expected = page; }

    static void receive(NetworkLinkerUpgradePayloads.State state) {
        if (session != null && session.page.equals(state.page())) session.state = state;
    }

    @SubscribeEvent public static void init(ScreenEvent.Init.Post event) {
        String page = page(event.getScreen());
        if (page.isEmpty() || !page.equals(expected)) { session = null; return; }
        expected = "";
        session = new Session((AbstractContainerScreen<?>) event.getScreen(), page);
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Request(page));
    }

    @SubscribeEvent public static void render(ScreenEvent.Render.Post event) {
        if (session == null || session.screen != event.getScreen() || session.state == null) return;
        session.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (session == null || session.screen != event.getScreen() || event.getButton() != 0) return;
        String resource = session.resourceAt(event.getMouseX(), event.getMouseY());
        if (resource.isEmpty()) return;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.TransferToWorkstation(
                session.screen.getMenu().containerId, resource));
        event.setCanceled(true);
    }

    @SubscribeEvent public static void scroll(ScreenEvent.MouseScrolled.Pre event) {
        if (session == null || session.screen != event.getScreen()
                || !session.contains(event.getMouseX(), event.getMouseY())) return;
        session.scrollRows(-(int) Math.signum(event.getScrollDeltaY()));
        event.setCanceled(true);
    }

    private static String page(Screen screen) {
        if (screen instanceof AnvilScreen) return "anvil";
        if (screen instanceof SmithingScreen) return "smithing";
        if (screen instanceof StonecutterScreen) return "stonecutting";
        return "";
    }

    private static final class Session {
        private final AbstractContainerScreen<?> screen;
        private final String page;
        private NetworkLinkerUpgradePayloads.State state;
        private int x, y, width, rows, cols, scrollRow;
        private Session(AbstractContainerScreen<?> screen, String page) { this.screen = screen; this.page = page; }

        private void render(GuiGraphics g, int mouseX, int mouseY) {
            int available = Math.max(54, screen.getGuiTop() - 6);
            int height = Math.min(84, available);
            x = screen.getGuiLeft();
            y = Math.max(4, screen.getGuiTop() - height - 4);
            width = screen.getXSize();
            cols = Math.max(1, (width - 18) / 20);
            g.fill(x, y, x + width, y + height, 0xFF555A70);
            g.fill(x + 2, y + 2, x + width - 2, y + height - 2, 0xFFD1D3DC);
            g.fill(x + 3, y + 18, x + width - 3, y + 21, 0xFFFFB51C);
            g.drawString(screen.getMinecraft().font,
                    Component.translatable("gui.recursivecraft.linker_upgrade.workstation_shelf"),
                    x + 6, y + 6, 0xFF343747, false);
            rows = Math.max(1, (height - 26) / 20);
            List<NetworkLinkerUpgradePayloads.ResourceView> values = state.resources();
            scrollRow = Math.min(scrollRow, maxScrollRow());
            for (int row = 0; row < rows; row++) for (int col = 0; col < cols; col++) {
                int index = (scrollRow + row) * cols + col;
                int sx = x + 6 + col * 20, sy = y + 24 + row * 20;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF666B80);
                g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0xFFAEB2C0);
                if (index >= values.size()) continue;
                g.renderItem(icon(values.get(index).resource()), sx + 1, sy + 1);
                if (mouseX >= sx && mouseX < sx + 18 && mouseY >= sy && mouseY < sy + 18) {
                    g.fill(sx + 1, sy + 1, sx + 17, sy + 17, 0x55FFFFFF);
                    g.renderTooltip(screen.getMinecraft().font,
                            Component.literal(values.get(index).name()), mouseX, mouseY);
                }
            }
            int railX = x + width - 7;
            int railY = y + 24;
            int railHeight = rows * 20;
            g.fill(railX, railY, railX + 3, railY + railHeight, 0xFF8D92A4);
            int max = maxScrollRow();
            if (max <= 0) g.fill(railX, railY, railX + 3, railY + railHeight, 0xFFC9CCD5);
            else {
                int totalRows = Math.max(rows, (values.size() + cols - 1) / cols);
                int thumbHeight = Math.max(8, railHeight * rows / totalRows);
                int thumbY = railY + Math.round((railHeight - thumbHeight) * (scrollRow / (float) max));
                g.fill(railX, thumbY, railX + 3, thumbY + thumbHeight, 0xFFFFB51C);
            }
        }

        private String resourceAt(double mouseX, double mouseY) {
            if (state == null || !contains(mouseX, mouseY)) return "";
            int col = ((int) mouseX - x - 6) / 20;
            int row = ((int) mouseY - y - 24) / 20;
            if (col < 0 || col >= cols || row < 0 || row >= rows) return "";
            int index = (scrollRow + row) * cols + col;
            return index < state.resources().size() ? state.resources().get(index).resource() : "";
        }

        private boolean contains(double mouseX, double mouseY) {
            return mouseX >= x + 6 && mouseX < x + 6 + cols * 20
                    && mouseY >= y + 24 && mouseY < y + 24 + rows * 20;
        }

        private int maxScrollRow() {
            if (state == null || cols <= 0) return 0;
            return Math.max(0, (state.resources().size() + cols - 1) / cols - rows);
        }

        private void scrollRows(int delta) {
            scrollRow = net.minecraft.util.Mth.clamp(scrollRow + delta, 0, maxScrollRow());
        }

        private ItemStack icon(String wire) {
            CraftResource resource = CraftResource.parse(wire);
            if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return Items.BARRIER.getDefaultInstance();
            return resource.itemStack(screen.getMinecraft().level.registryAccess());
        }
    }
}
