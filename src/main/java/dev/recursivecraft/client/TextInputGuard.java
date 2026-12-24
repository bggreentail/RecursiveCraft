package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 本模组界面里的输入框在聚焦时独占按键，避免字母/数字被 JEI、背包或机器快捷键抢走
 * （拼音搜索依赖这一点）。文本域拥有所有按键，包括尚未提交字符的输入法按键。
 *
 * <p>作用域严格限定在本模组自己的界面上。原版聊天栏、创造模式搜索框、铁砧/告示牌等
 * 界面各有自己的回车/ESC 语义，一旦被拦截就会出现「聊天栏打不出指令、聊天框关不掉」
 * 这类全局性问题，因此本类绝不接管非本模组的界面。
 */
@EventBusSubscriber(modid=RecursiveCraftMod.MOD_ID,value=Dist.CLIENT)
public final class TextInputGuard {
    private TextInputGuard() { }

    /** 只接管本模组自己的界面；原版与其它模组的界面一律放行。 */
    private static boolean owned(Screen screen) {
        return screen != null && screen.getClass().getName().startsWith("dev.recursivecraft.");
    }

    private static EditBox find(GuiEventListener listener) {
        if(listener instanceof EditBox edit && edit.isFocused() && edit.visible && edit.active)return edit;
        if(listener instanceof ContainerEventHandler container)
            for(var child:container.children()){var edit=find(child);if(edit!=null)return edit;}
        return null;
    }

    public static EditBox focused(Screen screen) {
        var sidebar=MachineInferenceOverlay.focusedSearch(screen);
        return sidebar!=null?sidebar:find(screen);
    }

    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void key(ScreenEvent.KeyPressed.Pre event) {
        Screen screen=event.getScreen();
        if(!owned(screen))return;
        var edit=focused(screen);
        if(edit==null)return;
        int code=event.getKeyCode();
        if(code==GLFW.GLFW_KEY_ESCAPE){
            edit.setFocused(false);
            event.setCanceled(true);
            return;
        }
        // 回车交给界面自己处理（提交搜索等），不能在输入框里吃掉。
        if(code==GLFW.GLFW_KEY_ENTER||code==GLFW.GLFW_KEY_KP_ENTER)return;
        edit.keyPressed(code,event.getScanCode(),event.getModifiers());
        // 未消费的字母/数字不再透给 JEI、背包或机器快捷键。
        event.setCanceled(true);
    }
}
