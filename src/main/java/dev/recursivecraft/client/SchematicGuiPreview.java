package dev.recursivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.math.Axis;
import dev.recursivecraft.schematic.Schematic;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/** Upright turntable. Yaw alone is interactive; geometry is built once in bounded batches. */
public final class SchematicGuiPreview {
    private static float zoom=1, yaw=45;
    private static long previousFrame, manualUntil;
    private static SchematicMesh mesh;
    private SchematicGuiPreview() {}
    public static void zoomBy(float delta) { zoom=Mth.clamp(zoom+delta*.08f,.15f,4); }
    public static void rotate(float yawDelta,float ignoredPitch) {
        yaw=(yaw+yawDelta)%360;manualUntil=Util.getMillis()+1200;
    }
    public static void release() { if(mesh!=null)mesh.close();mesh=null;previousFrame=0; }
    public static void render(GuiGraphics g,Schematic schematic,int x,int y,int w,int h) {
        if(w<=0||h<=0)return;
        if(mesh==null||mesh.schematic!=schematic) { release();zoom=1;mesh=new SchematicMesh(schematic,i->false); }
        long now=Util.getMillis();
        if(previousFrame>0&&now>manualUntil)yaw=(yaw+Math.min(100,now-previousFrame)*.012f)%360;
        previousFrame=now;
        g.flush();mesh.advance();
        // The GUI shares a depth buffer with the HUD, held item and previous screens.
        // Clear depth only inside the caller's preview scissor; keep its colour and all
        // neighbouring widgets intact. Otherwise their old depth cuts rectangular holes.
        RenderSystem.depthMask(true);
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, net.minecraft.client.Minecraft.ON_OSX);
        float horizontal=(float)Math.hypot(schematic.width(),schematic.length());
        float scale=Math.min(w/(horizontal+2),h/(schematic.height()+horizontal*.35f+2))*zoom;
        var pose=g.pose();pose.pushPose();
        pose.translate(x+w/2f,y+h/2f,350);pose.scale(scale,-scale,scale);
        // Fixed camera elevation is applied before yaw: the building always rotates about its own upright Y axis.
        pose.mulPose(Axis.XP.rotationDegrees(18));pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.translate(-schematic.width()/2f,-schematic.height()/2f,-schematic.length()/2f);
        RenderSystem.enableDepthTest();
        mesh.draw(pose,false,b->true);
        pose.popPose();RenderSystem.disableDepthTest();
    }
}
