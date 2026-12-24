package dev.recursivecraft.client;

import dev.recursivecraft.network.ScannerViewPayload;
import dev.recursivecraft.runtime.ScannerService;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ScannerOverlay {
    private record Notice(String name,boolean success) {}
    private static final java.util.ArrayDeque<Notice> notices=new java.util.ArrayDeque<>();
    private static long noticeStart;
    private static Object noticeWorld;
    public static void receiveResult(dev.recursivecraft.network.ScannerResultPayload value) {
        var mc=Minecraft.getInstance();
        if(mc.level==null || !mc.level.dimension().location().equals(value.dimension()))return;
        if(noticeWorld!=mc.level){notices.clear();noticeStart=0;noticeWorld=mc.level;}
        String name=value.name().startsWith("entity.")?Component.translatable(value.name()).getString():value.name();
        notices.addLast(new Notice(name,value.success()));
    }
    private static void renderNotices(net.minecraft.client.gui.GuiGraphics g) {
        var mc=Minecraft.getInstance();
        if(mc.level!=noticeWorld){notices.clear();noticeStart=0;return;}
        if(notices.isEmpty())return;
        long now=Util.getMillis();
        if(noticeStart==0)noticeStart=now;
        float age=(now-noticeStart)/1000F;
        if(age>=3.2F){for(int i=0;i<4 && !notices.isEmpty();i++)notices.removeFirst();noticeStart=0;return;}
        float alpha=Math.min(1,Math.min(age/.25F,(3.2F-age)/.6F));
        int index=0;
        for(var notice:notices) {
            if(index>=4)break;
            String text=(notice.success()?"扫描完成：":"扫描失败：")+notice.name();
            text=mc.font.plainSubstrByWidth(text,Math.min(260,g.guiWidth()-32));
            int y=g.guiHeight()-100-index++*23;
            int x=12+(int)((1-alpha)*-8);
            g.fill(x-4,y-5,x+mc.font.width(text)+8,y+15,((int)(alpha*180)<<24)|0x12232c);
            if(alpha>.03F)g.drawString(mc.font,text,x,y,((int)(alpha*255)<<24)|(notice.success()?0x8ef0c0:0xffb090),false);
        }
    }
    private static ScannerViewPayload view;
    private static Object world;
    private static long expires, completed;
    public static void receive(ScannerViewPayload value) {
        var mc=Minecraft.getInstance();
        if (mc.level==null || !mc.level.dimension().location().equals(value.dimension())) return;
        if (view!=null && view.active() && !value.active()) completed=Util.getMillis();
        world=mc.level; view=value; expires=Util.getMillis()+1200;
    }
    static boolean valid() {
        var mc=Minecraft.getInstance();
        return mc.level!=null && mc.level==world && mc.player!=null && ScannerService.holding(mc.player)
                && view!=null && Util.getMillis()<expires;
    }
    static boolean active() { return valid() && view.active(); }
    static float flash() { return valid()?Math.max(0,1-(Util.getMillis()-completed)/650F):0; }
    static float progress() { return valid() && view.total()>0?view.done()/(float)view.total():0; }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post e) {
        var mc=Minecraft.getInstance();
        if (mc.level!=world || mc.player==null || !ScannerService.holding(mc.player)) {
            world=null; view=null; completed=0; expires=0;
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent e) {
        if (!valid() || e.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var mc=Minecraft.getInstance();
        if (mc.options.hideGui || mc.screen!=null) return;
        var pose=e.getPoseStack(); var camera=e.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource(); var lines=buffers.getBuffer(RenderType.lines());
        pose.pushPose(); pose.translate(-camera.x,-camera.y,-camera.z);
        float partial=e.getPartialTick().getGameTimeDeltaPartialTick(false);
        int shown = 0;
        for (var target:view.targets()) {
            var entity=mc.level.getEntity(target.id());
            if (!(entity instanceof net.minecraft.world.entity.LivingEntity living)
                    || !entity.getUUID().equals(target.uuid()) || !living.isAlive()
                    || mc.player.distanceToSqr(living)>ScannerService.RANGE*ScannerService.RANGE) continue;
            if (shown++ >= 64) break;
            var position=entity.getPosition(partial);
            AABB box=entity.getBoundingBox().move(position.subtract(entity.position())).inflate(.09);
            float r=target.known()?.28F:.12F,g=target.known()?1:.80F,b=target.known()?.43F:1;
            double w=Math.min(.24,box.getXsize()*.23),h=Math.min(.25,box.getYsize()*.18),d=Math.min(.24,box.getZsize()*.23);
            for(int x=0;x<2;x++) for(int y=0;y<2;y++) for(int z=0;z<2;z++) {
                double px=x==0?box.minX:box.maxX,py=y==0?box.minY:box.maxY,pz=z==0?box.minZ:box.maxZ;
                double dx=x==0?w:-w,dy=y==0?h:-h,dz=z==0?d:-d;
                line(pose,lines,px,py,pz,dx,0,0,r,g,b);
                line(pose,lines,px,py,pz,0,dy,0,r,g,b);
                line(pose,lines,px,py,pz,0,0,dz,r,g,b);
            }
            if (active()) {
                double y=box.minY+box.getYsize()*((mc.level.getGameTime()+partial)%30/30.0);
                LevelRenderer.renderLineBox(pose,lines,new AABB(box.minX,y,box.minZ,box.maxX,y+.008,box.maxZ),r,g,b,.85F);
            }
        }
        buffers.endBatch(RenderType.lines()); pose.popPose();
    }
    private static void line(com.mojang.blaze3d.vertex.PoseStack pose,
            com.mojang.blaze3d.vertex.VertexConsumer out,double x,double y,double z,
            double dx,double dy,double dz,float r,float g,float b) {
        double length=Math.sqrt(dx*dx+dy*dy+dz*dz);
        if (length<1e-6) return;
        float nx=(float)(dx/length),ny=(float)(dy/length),nz=(float)(dz/length);
        out.addVertex(pose.last(),(float)x,(float)y,(float)z).setColor(r,g,b,1F).setNormal(pose.last(),nx,ny,nz);
        out.addVertex(pose.last(),(float)(x+dx),(float)(y+dy),(float)(z+dz)).setColor(r,g,b,1F).setNormal(pose.last(),nx,ny,nz);
    }
    @SubscribeEvent public static void hud(RenderGuiEvent.Post e) {
        var mc=Minecraft.getInstance();
        if(mc.options.hideGui || mc.screen!=null)return;
        renderNotices(e.getGuiGraphics());
        if (!valid()) return;
        var gui=e.getGuiGraphics(); int x=12,y=gui.guiHeight()-66;
        gui.drawString(mc.font,Component.translatable("gui.recursivecraft.scanner.unscanned"),x,y,0x40d5ff);
        gui.drawString(mc.font,Component.translatable("gui.recursivecraft.scanner.scanned"),x,y+12,0x62ff83);
        if (active() || (view.total()>0 && Util.getMillis()-completed<2000)) {
            gui.drawString(mc.font,Component.translatable("gui.recursivecraft.scanner.progress",view.done(),view.total()),x,y-15,0xffffff);
            gui.fill(x,y-4,x+112,y-2,0x804d576a);
            gui.fill(x,y-4,x+Math.round(112*progress()),y-2,0xff40d5ff);
        }
    }
}
