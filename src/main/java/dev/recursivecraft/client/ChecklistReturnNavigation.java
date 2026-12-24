package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ChecklistReturnNavigation {
    private static MissingMaterialScreen origin;
    static void begin(MissingMaterialScreen screen){origin=screen;}
    static boolean hasOrigin(){return origin!=null;}
    static void clearIfOrigin(MissingMaterialScreen screen){if(origin==screen)origin=null;}
    static void returnToOrigin(){
        var target=origin;origin=null;if(target==null)return;
        var mc=Minecraft.getInstance();
        if(mc.player!=null && mc.player.containerMenu!=mc.player.inventoryMenu)mc.player.closeContainer();
        mc.setScreen(target);target.refreshChecklist();
    }
    @SubscribeEvent public static void init(ScreenEvent.Init.Post event) {
        if(origin==null || event.getScreen() instanceof MissingMaterialScreen)return;
        Screen screen=event.getScreen();int x,y;
        if(screen instanceof CraftlineTerminalScreen) return; // Its header button owns this position.
        if(screen instanceof appeng.client.gui.AEBaseScreen<?> && screen instanceof AbstractContainerScreen<?> container) {
            x=container.getGuiLeft()+container.getXSize()-88;y=Math.max(2,container.getGuiTop()-22);
        } else return;
        event.addListener(AeLightButton.create(x,y,86,16,Component.literal("返回缺料清单"),
                ignored->returnToOrigin()));
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event){if(Minecraft.getInstance().player==null)origin=null;}
}
