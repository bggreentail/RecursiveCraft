package dev.recursivecraft.content;

import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/** Keep the registered data carrier for old saves, but retire its acquisition entries. */
@EventBusSubscriber(modid = "recursivecraft", bus = EventBusSubscriber.Bus.MOD)
public final class RetiredToolBag {
    private RetiredToolBag() { }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hide(BuildCreativeModeTabContentsEvent event) {
        event.remove(ModContent.TOOL_BAG.get().getDefaultInstance(),
                CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
    }
}
