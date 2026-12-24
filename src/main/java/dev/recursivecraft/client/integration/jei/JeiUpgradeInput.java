package dev.recursivecraft.client.integration.jei;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.function.Consumer;
import mezz.jei.api.gui.inputs.IJeiInputHandler;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import net.minecraft.client.gui.navigation.ScreenRectangle;

/** Only card headers select upgrades. Material and output slots keep JEI gestures. */
final class JeiUpgradeInput implements IJeiInputHandler {
    private final JeiUpgradeLayout.Rect header;
    private final Consumer<Boolean> toggle;

    JeiUpgradeInput(int index, Consumer<Boolean> toggle) {
        this.header = JeiUpgradeLayout.header(index);
        this.toggle = toggle;
    }

    @Override public ScreenRectangle getArea() {
        return new ScreenRectangle(header.x(), header.y(), header.width(), header.height());
    }

    @Override public boolean handleInput(double mouseX, double mouseY, IJeiUserInput input) {
        // JEI checks getArea(), then subtracts both the recipe origin and this area's origin.
        // The callback receives coordinates relative to the header itself.
        if (mouseX < 0 || mouseX >= header.width() || mouseY < 0 || mouseY >= header.height()
                || input.getKey().getType() != InputConstants.Type.MOUSE
                || input.getKey().getValue() != 0) return false;
        toggle.accept(input.isSimulate());
        return true;
    }
}
