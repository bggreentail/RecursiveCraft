package dev.recursivecraft.client;

import mezz.jei.api.gui.handlers.IGuiProperties;
import net.minecraft.client.gui.screens.Screen;

/** Immutable window geometry, also available before Screen.init during ScreenEvent.Opening. */
public record RecipeEditorGuiProperties(RecipeEditorLayout layout, int screenWidth, int screenHeight) implements IGuiProperties {
    public static RecipeEditorGuiProperties forSize(int width, int height) {
        return new RecipeEditorGuiProperties(RecipeEditorLayout.fit(width, height), width, height);
    }
    public Class<? extends Screen> screenClass() { return RecipeEditorScreen.class; }
    public int guiLeft() { return layout.x() - 28; }
    public int guiTop() { return layout.y(); }
    public int guiXSize() { return layout.width() + 28; }
    public int guiYSize() { return layout.height(); }
}
