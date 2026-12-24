package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Pure vertex emitter shared by the native renderer and boundary regression checks. */
final class CarpetReliefGeometry {
    private static final int[][] FACES={{4,5,6,7},{0,1,5,4},{3,7,6,2},{0,4,7,3},{1,2,6,5}};
    static void emit(PoseStack pose,VertexConsumer out,MycelialRenderer.Piece p,int color,float alpha,boolean glow,int light){
        double dx=p.b().x-p.a().x,dy=p.b().y-p.a().y,dz=p.b().z-p.a().z,length=Math.sqrt(dx*dx+dy*dy+dz*dz);
        var n=p.normal();
        double sx=(n.y*dz-n.z*dy)/length*p.width(),sy=(n.z*dx-n.x*dz)/length*p.width(),sz=(n.x*dy-n.y*dx)/length*p.width();
        double base=glow?.0015:.001;var transform=pose.last();
        for(int f=0;f<(glow?1:5);f++)if((p.mask()&(1<<f))!=0){
            float shade=glow||f==0?1:f<3?.78f:.87f;
            int r=(int)((color>>16&255)*shade),g=(int)((color>>8&255)*shade),b=(int)((color&255)*shade),opacity=(int)(alpha*255);
            for(int index:FACES[f]){
                int corner=index&3;var anchor=corner<2?p.a():p.b();double sign=corner==0||corner==3?1:-1,height=base+(index>=4?p.height():0);
                out.addVertex(transform,(float)(anchor.x+sx*sign+n.x*height),(float)(anchor.y+sy*sign+n.y*height),(float)(anchor.z+sz*sign+n.z*height)).setColor(r,g,b,opacity);
                if(!glow){double nx=f==0?n.x:f==1?-dx/length:f==2?dx/length:f==3?sx/p.width():-sx/p.width();
                    double ny=f==0?n.y:f==1?-dy/length:f==2?dy/length:f==3?sy/p.width():-sy/p.width();
                    double nz=f==0?n.z:f==1?-dz/length:f==2?dz/length:f==3?sz/p.width():-sz/p.width();
                    out.setUv(0,0).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(transform,(float)nx,(float)ny,(float)nz);
                }
            }
        }
    }
    private CarpetReliefGeometry(){}
}
