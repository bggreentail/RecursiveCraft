package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** Standalone tool retains the same five actions as the installed upgrade. */
public final class ProjectionMainScreen extends ProjectionPage {
    public ProjectionMainScreen(){super(Component.literal("投影小帮手"));}
    @Override protected void init(){fit(176,ProjectionUpgradePanel.HEIGHT);backButton(this::onClose);
        helpButton(()->minecraft.setScreen(new ProjectionGuideScreen()));
        for(int i=0;i<ProjectionUpgradePanel.LABELS.length;i++){
            int action=i;String label=ProjectionUpgradePanel.LABELS[i];
            addRenderableWidget(ProjectionUi.create(ProjectionUpgradePanel.BUTTON_X,ProjectionUpgradePanel.BUTTON_Y+i*ProjectionUpgradePanel.BUTTON_PITCH,ProjectionUpgradePanel.BUTTON_W,ProjectionUpgradePanel.BUTTON_H,
                    Component.literal(label),b->ProjectionActions.open(action,false)));
        }
    }
    @Override protected void renderPage(GuiGraphics g,int mx,int my,float p){ProjectionUi.frame(g,0,0,176,ProjectionUpgradePanel.HEIGHT,"投影小帮手");super.renderPage(g,mx,my,p);}
}
