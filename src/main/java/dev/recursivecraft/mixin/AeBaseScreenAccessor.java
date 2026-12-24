package dev.recursivecraft.mixin;

import appeng.client.gui.AEBaseScreen;
import appeng.client.gui.WidgetContainer;
import appeng.client.gui.widgets.VerticalButtonBar;
import net.minecraft.client.gui.components.Button;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = AEBaseScreen.class, remap = false)
public interface AeBaseScreenAccessor {
    @Accessor("widgets")
    WidgetContainer recursivecraft$getWidgets();

    @Accessor("hiddenSlots")
    java.util.Set<appeng.menu.SlotSemantic> recursivecraft$getHiddenSlots();

    /** AE2 左栏那条工具条本体：它的 {@code getBounds()} 就是原生竖排底图的真实矩形 —— 我们换列时按它镜像。 */
    @Accessor("verticalToolbar")
    VerticalButtonBar recursivecraft$getVerticalToolbar();

    @Invoker("addToLeftToolbar")
    Button recursivecraft$addToLeftToolbar(Button button);

    @Invoker("setTextHidden")
    void recursivecraft$setTextHidden(String id, boolean hidden);
}
