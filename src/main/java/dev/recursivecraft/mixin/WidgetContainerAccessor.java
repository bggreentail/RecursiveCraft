package dev.recursivecraft.mixin;

import appeng.client.gui.WidgetContainer;
import java.util.Map;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = WidgetContainer.class, remap = false)
public interface WidgetContainerAccessor {
    @Accessor("widgets")
    Map<String, AbstractWidget> recursivecraft$getWidgets();

    @Accessor("compositeWidgets")
    Map<String, appeng.client.gui.ICompositeWidget> recursivecraft$getCompositeWidgets();
}
