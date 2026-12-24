package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Replay JEI's own ghost rendering after the joined panel, in screen coordinates. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class JeiSidecarDragLayer {
    private static final List<Consumer<GuiGraphics>> targets = new ArrayList<>();
    private static final List<Consumer<GuiGraphics>> items = new ArrayList<>();
    private static Screen frameScreen;
    private static boolean replaying;

    private JeiSidecarDragLayer() { }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void begin(ScreenEvent.Render.Pre event) {
        targets.clear();
        items.clear();
        frameScreen = applies(event.getScreen()) ? event.getScreen() : null;
    }

    private static boolean applies(Screen screen) {
        return screen instanceof MiningRegionScreen || JoinedUpgradeSidecar.isOpenOn(screen);
    }

    public static boolean defer(Consumer<GuiGraphics> draw, boolean item) {
        if (replaying || frameScreen == null || !applies(frameScreen)) return false;
        (item ? items : targets).add(draw);
        return true;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void finish(ScreenEvent.Render.Post event) {
        try {
            if (event.getScreen() != frameScreen || !applies(frameScreen)) return;
            replaying = true;
            var graphics = event.getGuiGraphics();
            graphics.flush();
            for (var draw : targets) draw.accept(graphics);
            // guiOverlay has no depth test: submit it before the dragged ingredient.
            graphics.flush();
            for (var draw : items) draw.accept(graphics);
            graphics.flush();
        } finally {
            replaying = false;
            frameScreen = null;
            targets.clear();
            items.clear();
        }
    }
}
