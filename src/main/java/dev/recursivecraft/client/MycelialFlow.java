package dev.recursivecraft.client;

import dev.recursivecraft.mycelium.SurfaceRoutes;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Face ranges are built once on the mesh worker. Pulses visit just the faces intersecting their
 * moving window, never the complete polyline or the complete scene. No particle entities. */
final class MycelialFlow {
    static final int MAX_PULSES=512,MAX_GLOW=8192;
    static final double SPEED=.12,TAIL=1.12;
    record Span(int from,int to,boolean machine,AABB bounds){}
    static final class Pulse {
        final Face[] faces;
        final byte[] ports;
        final boolean returning,connected;
        final double start,length;
        Pulse(List<Face> path,boolean returning,boolean connected,double start){
            this.returning=returning;this.connected=connected;this.start=start;
            faces=path.toArray(Face[]::new);
            length=connected?faces.length-1:0;
            ports=new byte[faces.length*2];
            if(connected)for(int i=1;i<faces.length;i++){
                var a=faces[i-1];var b=faces[i];var seam=SurfaceRoutes.edge(a,b);
                ports[2*i-1]=port(a,seam);ports[2*i]=port(b,seam);
            }
        }
        private static byte port(Face f,Vec3 seam){
            var v=seam.subtract(f.center());var n=f.normal();
            double u=n.getAxis()==Direction.Axis.X?v.z:v.x;
            if(Math.abs(u)>.25)return (byte)(u>0?1:-1);
            double w=switch(n.getAxis()){
                case X -> -v.y*n.getStepX();
                case Y -> -v.z*n.getStepY();
                case Z -> v.y*n.getStepZ();
            };
            return (byte)(w>0?2:-2);
        }
        boolean expired(double now){return now-start>(connected?length/SPEED+14:18);}
    }
    private final Map<Face,Span> spans=new HashMap<>();
    private int[] ids=new int[512];
    private float[] u=new float[512],v=new float[512];
    private int samples,first;
    void sample(int piece,double x,double y){
        if(samples==ids.length){
            int n=samples*2;ids=Arrays.copyOf(ids,n);u=Arrays.copyOf(u,n);v=Arrays.copyOf(v,n);
        }
        ids[samples]=piece;u[samples]=(float)x;v[samples]=(float)y;samples++;
    }
    void finishFace(Face f,boolean machine){
        if(first<samples)spans.put(f,new Span(first,samples,machine,new AABB(f.block()).inflate(.06)));
        first=samples;
    }
    private List<MycelialRenderer.Piece> geometry=List.of();
    private float[] power=new float[0];
    private int[] touched=new int[0];
    int size;
    void seal(List<MycelialRenderer.Piece> pieces){
        geometry=pieces;power=new float[samples];touched=new int[Math.min(MAX_GLOW,samples)];
    }
    MycelialRenderer.Piece piece(int i){return geometry.get(ids[touched[i]]);}
    float intensity(int i){return power[touched[i]];}
    static int color(float strength){
        return strength<0?(strength<-.87f?0xffefb1:0xffb130):(strength>.87f?0xbffff2:0x24fdd9);
    }
    static float alpha(float strength){return Math.min(1,Math.abs(strength)*1.62f);}
    private static float along(byte port,float u,float v){
        return switch(port){case 1->u;case -1->-u;case 2->v;case -2->-v;default->0;};
    }
    void collect(List<Pulse> pulses,Vec3 camera,double now,Frustum frustum){
        for(int i=0;i<size;i++)power[touched[i]]=0;
        size=0;
        // Keep samples spatially stable: on overload thin the light, not the route list.
        // Otherwise early paths can exhaust the entire glow budget before the last host.
        int stride=1+(pulses.size()-1)/160;
        for(int pi=0;pi<pulses.size();pi++){
            var pulse=pulses.get(pi);
            double elapsed=now-pulse.start,head=elapsed*SPEED;
            if(elapsed<0||pulse.expired(now))continue;
            double center=pulse.returning?head:pulse.length-head;
            int lo=0,hi=pulse.faces.length-1;
            if(pulse.connected){
                lo=Math.max(0,(int)Math.ceil(center-(pulse.returning?TAIL:0)-.5));
                hi=Math.min(hi,(int)Math.floor(center+(pulse.returning?0:TAIL)+.5));
            }
            for(int k=lo;k<=hi;k++){
                var f=pulse.faces[k];var span=spans.get(f);
                if(span==null||!f.block().closerToCenterThan(camera,96)||(frustum!=null&&!frustum.isVisible(span.bounds)))continue;
                float local=(float)(pulse.connected?0:Math.sin(Math.min(1,elapsed/18)*Math.PI)*.65);
                boolean endpoint=span.machine&&(k==0||k==pulse.faces.length-1);
                int step=span.to-span.from<12?1:stride;
                for(int i=span.from;i<span.to;i+=step){
                    var p=geometry.get(ids[i]);if(p.born()>now)continue;
                    float value=local;
                    if(pulse.connected){
                        double before=Math.max(0,along(pulse.ports[2*k],u[i],v[i]));
                        double after=Math.max(0,along(pulse.ports[2*k+1],u[i],v[i]));
                        double axis=Math.max(before,after);
                        double t=endpoint?k:k+(before>after?-before:after);
                        double age=head-(pulse.returning?t:pulse.length-t);
                        if(age<0||age>=TAIL)continue;
                        double dist=span.machine?0:Math.sqrt(Math.max(0,u[i]*u[i]+v[i]*v[i]-axis*axis));
                        double fade=1-age/TAIL;
                        value=(float)Math.min(1,Math.max(0,1-dist/.515)*fade*fade*1.72);
                    }
                    if(value<(pulses.size()>6?.28f:.055f)||value<=Math.abs(power[i]))continue;
                    if(power[i]==0){
                        if(size==touched.length)continue;
                        touched[size++]=i;
                    }
                    power[i]=pulse.returning?-value:value;
                }
            }
        }
    }
}
