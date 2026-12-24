package dev.recursivecraft.client;
import appeng.client.gui.me.common.MEStorageScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
public final class MiningUpgradePanel extends TerminalSidecarPanel {
    private MiningUpgradePanel(MEStorageScreen<?> screen){super(screen,"mining",104);}
    static void attach(Screen screen){if(screen instanceof MEStorageScreen<?> terminal)new MiningUpgradePanel(terminal).show();}
    @Override void draw(GuiGraphics g,int mx,int my,float partial){for(int i=0;i<2;i++)ProjectionUi.drawButton(g,24,42+i*27,128,22,i==0?"创建选区":"管理选区",hit(mx,my,24,42+i*27,128,22),true);}
    @Override void click(double x,double y,int button){if(button!=0)return;for(int i=0;i<2;i++)if(hit(x,y,24,42+i*27,128,22)){UpgradeClickSound.play();if(i==0)TerminalFeaturesClient.send("mining_region","begin","",0);else TerminalFeaturesClient.open("mining_region");return;}}
}
