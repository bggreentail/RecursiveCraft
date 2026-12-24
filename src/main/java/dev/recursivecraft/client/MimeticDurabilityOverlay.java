package dev.recursivecraft.client;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.network.MimeticToolPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** Short client hint for the actual delegated tool after a server-confirmed use. */
@EventBusSubscriber(modid="recursivecraft", value=Dist.CLIENT)
public final class MimeticDurabilityOverlay {
    private static ItemStack last = ItemStack.EMPTY;
    private static long until;
    private MimeticDurabilityOverlay() { }
    static void receive(MimeticToolPayloads.Used packet) {
        last = packet.tool();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) until = mc.level.getGameTime() + 40;
    }
    @SubscribeEvent public static void hud(RenderGuiEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.options.hideGui
                || !mc.player.getMainHandItem().is(ModContent.MIMETIC_TOOL.get())
                || last.isEmpty() || mc.level.getGameTime() > until) return;
        GuiGraphics g = event.getGuiGraphics();
        String durability = last.isDamageableItem()
                ? (last.getMaxDamage()-last.getDamageValue()) + " / " + last.getMaxDamage() : "∞";
        String label = last.getHoverName().getString() + "  " + durability;
        int w = mc.font.width(label)+34, x=(g.guiWidth()-w)/2, y=g.guiHeight()-76;
        AeUi.hintPanel(g,x,y,w,24,0xFF718456);
        g.renderItem(last,x+7,y+4);
        g.drawString(mc.font,label,x+27,y+8,AeUi.TEXT,false);
    }
}
