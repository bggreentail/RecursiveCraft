package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.SpawnerLootTooltip;
import dev.recursivecraft.network.EntityScanPayloads.LootView;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;

/** Native tooltip sizing and positioning, with one real drop icon per probability row. */
@EventBusSubscriber(modid=RecursiveCraftMod.MOD_ID,value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class SpawnerLootClientTooltip implements ClientTooltipComponent {
    private final SpawnerLootTooltip tooltip;
    public SpawnerLootClientTooltip(SpawnerLootTooltip tooltip) {this.tooltip=tooltip;}
    @SubscribeEvent public static void register(RegisterClientTooltipComponentFactoriesEvent event) {
        event.register(SpawnerLootTooltip.class,SpawnerLootClientTooltip::new);
    }
    @Override public int getHeight() {return tooltip.drops().size()*18;}
    @Override public int getWidth(Font font) {
        return tooltip.drops().stream().mapToInt(d->20+font.width(label(d))).max().orElse(0);
    }
    @Override public void renderImage(Font font,int x,int y,GuiGraphics g) {
        for(var drop:tooltip.drops()) {
            g.renderItem(drop.stack(),x,y);
            g.drawString(font,label(drop),x+20,y+4,0xFFFFFFFF,false);y+=18;
        }
    }
    static String label(LootView drop) {
        return drop.stack().getHoverName().getString()+" · "+String.format(Locale.ROOT,"%.1f%%",drop.probabilityPpm()/10000f);
    }
}
