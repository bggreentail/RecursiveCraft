package dev.recursivecraft.client;

import dev.recursivecraft.mycelium.SurfaceRoutes;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;
import dev.recursivecraft.mycelium.MycelialSurfaceSupport;
import java.util.*;
import java.util.concurrent.CancellationException;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Tide III. Only snapshot() touches the world. Each route arm belongs to one exposed face.
 * A face-local height union replaces the old 32²-pixel flood of the surrounding volume. */
final class MycelialWeave {
    private static final int N=32;
    static final double HOST_LIFT=1.0/128;
    private static final int[] PALETTE={0,0x22585a,0x4c9789,0x85c3b8,0xb4dacc,0xe5e8cb,0xfcf6de,0xfffef0};
    private static final double[] LIFT={0,.004,.007,.011,.016,.023,.033};
    private static final Comparator<Face> ORDER=Comparator.comparingLong((Face f)->f.block().asLong()).thenComparingInt(f->f.normal().ordinal());
    private static final class Panel {
        final Face face;
        final Vec3 center,normal,u,v;
        final long[] when={Long.MAX_VALUE,Long.MAX_VALUE,Long.MAX_VALUE,Long.MAX_VALUE};
        final int[] strength=new int[4];
        long born=Long.MAX_VALUE;
        Panel(Face f){
            face=f;center=f.center();normal=Vec3.atLowerCornerOf(f.normal().getNormal());
            u=f.normal().getAxis()==Direction.Axis.X?new Vec3(0,0,1):new Vec3(1,0,0);
            v=normal.cross(u);
        }
        Vec3 at(double x,double y){return center.add(u.scale(x/N-.5)).add(v.scale(y/N-.5));}
        void port(Vec3 seam,long birth,int weight){
            var d=seam.subtract(center);
            double a=d.dot(u),b=d.dot(v);
            int k=Math.abs(a)>.25?(a>0?0:1):(b>0?2:3);
            when[k]=Math.min(when[k],birth);strength[k]=Math.max(strength[k],weight);
            born=Math.min(born,birth);
        }
    }
    private final Set<Face> supported;
    private final Set<BlockPos> hosts;
    private final Map<Face,Panel> panels=new HashMap<>();
    private final Map<Face,Long> states=new HashMap<>();
    private final Set<BlockPos> protectedBlocks=new HashSet<>();
    final MycelialFlow flow=new MycelialFlow();
    MycelialWeave(Set<Face> faces,Set<BlockPos> hosts){supported=faces;this.hosts=hosts;}
    private static long state(ClientLevel level,Face f){
        var pos=f.block();var outside=pos.relative(f.normal());
        if(!level.hasChunkAt(pos)||!level.hasChunkAt(outside))return -1;
        return ((long)Block.getId(level.getBlockState(pos))<<32)|(Block.getId(level.getBlockState(outside))&0xffffffffL);
    }
    private static boolean usable(ClientLevel l,Face f){
        var out=f.block().relative(f.normal());
        return MycelialSurfaceSupport.supports(l,f.block())&&l.getBlockState(out).getCollisionShape(l,out).isEmpty();
    }
    boolean unchanged(ClientLevel l){
        for(var e:states.entrySet()){
            var f=e.getKey();long s=state(l,f);
            if(s==e.getValue())continue;
            if((s!=-1&&usable(l,f))!=supported.contains(f))return false;
            if(s!=-1&&l.getBlockState(f.block()).hasBlockEntity()!=protectedBlocks.contains(f.block()))return false;
            e.setValue(s);
        }
        return true;
    }
    void snapshot(ClientLevel l,Face f){
        if(states.containsKey(f))return;
        long s=state(l,f);states.put(f,s);
        if(s==-1)return;
        if(l.getBlockState(f.block()).hasBlockEntity())protectedBlocks.add(f.block());
        if(usable(l,f))supported.add(f);
    }
    void node(Face f,long born){
        if(!supported.contains(f))return;
        var p=panels.computeIfAbsent(f,Panel::new);p.born=Math.min(p.born,born);
    }
    void link(Face a,Face b,long born,boolean connected,int uses){
        if(!supported.contains(a)||!supported.contains(b))return;
        var seam=SurfaceRoutes.edge(a,b);int w=connected?Math.clamp(uses,1,4):0;
        panels.computeIfAbsent(a,Panel::new).port(seam,born,w);
        panels.computeIfAbsent(b,Panel::new).port(seam,born,w);
    }
    private static long delay(long born,int tick){return born==0?0:born+tick;}
    // Reused scratch for one face. Top and side masks use CarpetReliefGeometry's winding.
    private static final class Raster {
        final int[] cell=new int[N*N],mask=new int[N*N],offsets=new int[16];
        final long[] arrival=new long[N*N];
        boolean machine;
        void dot(int x,int y,int color,int height,long tick,boolean live){
            if(x<0||x>=N||y<0||y>=N)return;
            if(machine&&x>=6&&x<26&&y>=6&&y<26)return;
            int i=y*N+x,old=cell[i],v=(height<<5)|(color<<1)|(live?1:0);
            arrival[i]=old==0?tick:Math.min(arrival[i],tick);
            cell[i]=Math.max(old,v);
        }
        void local(int port,int outward,int sideways,int color,int h,long tick,boolean live){
            int x=port==0?16+outward:port==1?15-outward:16+sideways;
            int y=port==2?16+outward:port==3?15-outward:16+sideways;
            dot(x,y,color,h,tick,live);
        }
        void arm(int port,long t,int weight,long salt){
            int width=3+(int)(salt&1)+(weight>=3?1:0),bend=(int)((salt>>>3)%5)-2;
            int orientation=(port&1)==0?1:-1;
            int oldA=0,oldB=0,oldC=0;
            for(int i=0;i<16;i++){
                // Unequal, stepped openings. Ivory crosses above at the junction,
                // sea-glass crosses above at the shared edge, on both adjacent panels.
                int gap=orientation*Math.min(width,Math.min(i,15-i));
                int drift=bend*Math.min(i,15-i)/7;
                int a=drift+gap,b=drift-gap;
                int c=drift+orientation*Math.clamp(i-7,-Math.min(2,i),Math.min(2,15-i));
                offsets[i]=b;
                long tick=delay(t,Math.min(i,15-i)/2*2);
                int h=i<4?6:i<9?5:i<13?4:3;
                for(int q=Math.min(a,oldA);q<=Math.max(a,oldA);q++){
                    local(port,i,q,weight==0?4:6,h,tick,true);
                    if(weight>0)local(port,i,q+orientation,5,h-1,tick,false);
                }
                for(int q=Math.min(b,oldB);q<=Math.max(b,oldB);q++)
                    local(port,i,q,i<9?3:5,8-h,tick,true);
                if(weight>0)for(int q=Math.min(c,oldC);q<=Math.max(c,oldC);q++)
                    local(port,i,q,2,2,tick,false);
                oldA=a;oldB=b;oldC=c;
                if(i>2&&i<13&&((salt>>>i)&3)==0)local(port,i,b-1,1,1,tick,false);
            }
            int side=(salt&128)==0?1:-1;
            int n=weight==0?1:2;
            for(int j=0;j<n;j++,side=-side){
                int x=4+(int)((salt>>>(12+3*j))&3)+j*4;
                int len=5+(int)((salt>>>(25+4*j))&7),base=offsets[x];
                for(int k=0;k<len;k++){
                    int along=x+(k/3)*(j==0?1:-1);
                    long born=delay(t,6+2*k);
                    local(port,along,base+side*k,k<5?4:2,k<5?2:1,born,false);
                    if(k==4)for(int m=1;m<5;m++)local(port,along-m,base+side*(k+m/2),3,1,delay(born,2*m),false);
                }
            }
        }
        void bracket(long t,long salt){
            for(int x:new int[]{0,31})for(int y:new int[]{0,31}){
                int len=5+(int)((salt>>>(x/2+y/4))&1);
                for(int i=0;i<=len;i++){
                    long tick=delay(t,i);
                    int tone=i<2?5:3;
                    dot(x==0?i:31-i,y,tone,2,tick,true);
                    dot(x,y==0?i:31-i,tone,2,tick,true);
                }
            }
        }
        void graft(int port,long t,long salt){
            int sign=(salt&1)==0?1:-1;
            for(int i=0;i<=15;i++){
                int depth=i<4?0:i<9?1:i<12?2:1;
                local(port,15-depth,i*sign,6,3,delay(t,i/2),true);
                local(port,14-depth,i*sign,2,2,delay(t,i/2),false);
                if(i<9)local(port,15-i/4,-i*sign,4,2,delay(t,i),true);
            }
            int length=9+(int)((salt>>>5)&15);
            for(int i=0;i<length;i++){
                int side=sign*(14-(i/4)%3);
                local(port,15-i,side,i<8?5:4,3,delay(t,8+i/2),true);
                if(i%4!=0)local(port,15-i,side-sign,2,1,delay(t,9+i/2),false);
                if(i>4&&i<10)local(port,15-i,sign*(13-(i-5)/2),3,2,delay(t,i+8),false);
            }
        }
        private boolean same(int i,int j){return cell[i]==cell[j]&&arrival[i]==arrival[j]&&mask[i]==mask[j];}
        void emit(Panel p,ArrayList<MycelialRenderer.Piece> pieces,MycelialFlow flow){
            int start=pieces.size();
            for(int i=0;i<cell.length;i++)if(cell[i]!=0){
                int h=cell[i]>>>5,x=i%N,y=i/N,m=1;
                // Only raised crowns have visible risers at this scale.
                if(!machine&&h==6){
                    if(x==0||cell[i-1]>>>5<h-3)m|=2;
                    if(x==31||cell[i+1]>>>5<h-3)m|=4;
                    if(y==31||cell[i+N]>>>5<h-3)m|=8;
                    if(y==0||cell[i-N]>>>5<h-3)m|=16;
                }
                mask[i]=m;
            }
            for(int i=0;i<cell.length;i++)if(cell[i]!=0){
                int x=i%N,y=i/N,w=1,h=1;
                while(x+w<N&&same(i,i+w))w++;
                next:while(y+h<N){
                    for(int j=0;j<w;j++)if(!same(i,i+h*N+j))break next;
                    h++;
                }
                int code=cell[i],k=pieces.size();
                var piece=new MycelialRenderer.Piece(p.at(x,y+h*.5),p.at(x+w,y+h*.5),p.normal,
                        h*.5/N,machine?HOST_LIFT:LIFT[code>>>5],PALETTE[(code>>>1)&15],arrival[i],mask[i]);
                pieces.add(piece);
                if((code&1)!=0)flow.sample(k,(x+w*.5)/N-.5,(y+h*.5)/N-.5);
                for(int j=0;j<h;j++)Arrays.fill(cell,i+j*N,i+j*N+w,0);
            }
            if(pieces.size()>start)flow.finishFace(p.face,machine);
        }
    }
    List<MycelialRenderer.Piece> build(){
        var pieces=new ArrayList<MycelialRenderer.Piece>();var r=new Raster();
        var order=new ArrayList<>(panels.keySet());order.sort(ORDER);
        for(var f:order){
            if(Thread.currentThread().isInterrupted())throw new CancellationException();
            var p=panels.get(f);r.machine=hosts.contains(f.block());
            if(!r.machine&&protectedBlocks.contains(f.block()))continue;
            long salt=MycelialCarpetPattern.hash(f.block().asLong(),f.normal().ordinal(),1943);
            if(r.machine)r.bracket(p.born,salt);
            for(int port=0;port<4;port++)if(p.when[port]!=Long.MAX_VALUE){
                long seed=MycelialCarpetPattern.hash(salt,port,528) & Long.MAX_VALUE;
                if(r.machine)r.graft(port,p.when[port],seed);
                else r.arm(port,p.when[port],p.strength[port],seed);
            }
            r.emit(p,pieces,flow);
        }
        flow.seal(pieces);
        return pieces;
    }
}
