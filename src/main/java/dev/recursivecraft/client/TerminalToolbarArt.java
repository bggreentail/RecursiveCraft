package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/** Approved source images stay intact; UV slices preserve their design inside AE's icon box. */
public final class TerminalToolbarArt {
    private TerminalToolbarArt() { }
    public enum Art { POWER, REPLENISHMENT, CRAFTING, PLANNING }
    private static final ResourceLocation POWER = texture("terminal_power_approved.png");
    private static final ResourceLocation REPLENISHMENT = texture("terminal_replenishment_approved.png");
    private static final ResourceLocation ACTIONS = texture("terminal_action_glyphs.png");
    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "textures/gui/" + name);
    }
    record Slice(ResourceLocation texture, int u, int v, int width, int height, int textureWidth, int textureHeight) { }
    static Slice slice(Art art, boolean hover, boolean pressed) {
        if (art == Art.POWER) return new Slice(POWER,39,39,1176,1176,1254,1254);
        if (art == Art.REPLENISHMENT) return new Slice(REPLENISHMENT,40,39,1174,1167,1254,1254);
        int state = pressed ? 2 : hover ? 1 : 0;
        // The concept sheet includes its own button plate. Sample only the transparent
        // foreground atlas so AE2 remains the sole owner of the frame and bevel.
        return new Slice(ACTIONS,state*256,art == Art.CRAFTING ? 0 : 256,256,256,768,512);
    }
    static void draw(GuiGraphics graphics, Art art, int x, int y, boolean hover, boolean pressed) {
        var s = slice(art,hover,pressed);
        graphics.blit(s.texture(),x,y,16,16,s.u(),s.v(),s.width(),s.height(),s.textureWidth(),s.textureHeight());
    }
    static boolean drawUpgrade(GuiGraphics graphics, String page, int x, int y) {
        Art art = switch (page) { case "power" -> Art.POWER; case "replenishment" -> Art.REPLENISHMENT; default -> null; };
        if (art == null) return false;
        draw(graphics,art,x,y,false,false); return true;
    }
}
