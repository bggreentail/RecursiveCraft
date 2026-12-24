package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Read-only semantic glyphs; never expose virtual item slots or alter enchantment IDs. */
final class EnchantmentIcons {
    private static final ResourceLocation SHEET=ResourceLocation.parse("recursivecraft:textures/gui/enchantment_icons.png");
    static void draw(GuiGraphics g,String id,int x,int y) {
        int index=EnchantmentIconCatalog.index(id);
        try(var scope=MachineLayoutCapture.part(g,"icon","附魔图标 "+id,x,y,16,16)) {
            g.blit(SHEET,x,y,index%8*16,index/8*16,16,16,128,128);
        }
    }
}
