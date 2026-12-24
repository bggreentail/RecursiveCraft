package dev.recursivecraft.mixin;

import appeng.client.gui.widgets.VerticalButtonBar;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 读 AE2 工具条里已有的按钮：换列时要用原生的按钮位置反推"按钮在底图里的内边距"。 */
@Mixin(value = VerticalButtonBar.class, remap = false)
public interface VerticalButtonBarAccessor {
    @Accessor("buttons")
    List<Button> recursivecraft$getButtons();
}
