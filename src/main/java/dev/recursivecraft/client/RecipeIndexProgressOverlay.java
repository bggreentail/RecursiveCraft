package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** AE-styled HUD progress bar shown while the server indexes recipes. */
public final class RecipeIndexProgressOverlay {
    private static int processed;
    private static int total;
    private static Object world;

    private RecipeIndexProgressOverlay() {
    }

    static void receive(CraftlinePayloads.RecipeIndexProgress progress) {
        Minecraft.getInstance().execute(() -> {
            processed = progress.processed();
            total = progress.total();
            world = Minecraft.getInstance().level;
        });
    }

    static boolean visible(Minecraft minecraft) {
        if (minecraft.player == null || minecraft.level!=world){processed=total=0;world=null;return false;}
        return !minecraft.options.hideGui && total > 0 && processed < total;
    }

    static void draw(GuiGraphics graphics,Minecraft minecraft,int bottom,int height) {
        BindingHudUi.indexing(graphics,minecraft.font,graphics.guiWidth(),bottom,height,processed,total,
                Component.translatable("gui.recursivecraft.recipe_index_title").getString());
    }
}
