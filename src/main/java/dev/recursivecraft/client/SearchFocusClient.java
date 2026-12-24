package dev.recursivecraft.client;

import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Clear search focus before a button can consume an outside click. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class SearchFocusClient {
    private SearchFocusClient() {}
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!event.getScreen().getClass().getName().startsWith("dev.recursivecraft.")) return;
        clear(event.getScreen(), event.getMouseX(), event.getMouseY());
    }
    private static void clear(ContainerEventHandler parent, double x, double y) {
        for (GuiEventListener child : parent.children()) {
            if (child instanceof EditBox box) {
                String label = box.getMessage().getString().toLowerCase(java.util.Locale.ROOT);
                boolean search = label.contains("搜索") || label.contains("筛选") || label.contains("search") || label.contains("filter");
                if (search && box.isFocused() && !box.isMouseOver(x, y)) {
                    box.setFocused(false);
                    if (parent.getFocused() == box) parent.setFocused(null);
                }
            } else if (child instanceof ContainerEventHandler nested) clear(nested, x, y);
        }
    }
}
