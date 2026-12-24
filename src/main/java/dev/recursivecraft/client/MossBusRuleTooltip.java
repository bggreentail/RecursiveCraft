package dev.recursivecraft.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;

/** Native tooltip positioning and background with a bounded icon preview. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class MossBusRuleTooltip implements ClientTooltipComponent {
    public record Data(MossBusSearchSnapshot.Preview preview) implements TooltipComponent { }
    private final MossBusSearchSnapshot.Preview preview;
    public MossBusRuleTooltip(Data data){preview=data.preview();}
    @SubscribeEvent public static void register(RegisterClientTooltipComponentFactoriesEvent event){event.register(Data.class,MossBusRuleTooltip::new);}
    @Override public int getHeight(){return (preview.icons().size()+8)/9*18+(preview.count()>27?12:0);}
    @Override public int getWidth(Font font){return Math.min(9,preview.icons().size())*18;}
    @Override public void renderImage(Font font,int x,int y,GuiGraphics graphics){
        for(int i=0;i<preview.icons().size();i++)preview.icons().get(i).render(graphics,x+i%9*18,y+i/9*18);
        if(preview.count()>27)graphics.drawString(font,"前 27 种 / 共 "+preview.count()+" 种",x,y+54,AeUi.MUTED,false);
    }
}
