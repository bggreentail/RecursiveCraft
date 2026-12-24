package dev.recursivecraft.client;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Route-local spatial lookup once, ordered wave-window lookup each frame. */
final class MycelialPulseIndex {
    record Sample(int piece,double distance) {}
    private record Projection(double separation,double along) {}
    private record Route(List<Vec3> points,boolean connected,boolean returning) {}
    private final Map<Long,List<Integer>> buckets=new HashMap<>();
    private final Map<Route,List<Sample>> cache=new LinkedHashMap<>(16,.75f,true);
    private double[] x=new double[0],y=x,z=x;
    int revision;
    private final double connectedRadius;
    MycelialPulseIndex(){this(.10);}
    MycelialPulseIndex(double connectedRadius){this.connectedRadius=connectedRadius;}
    void rebuild(List<MycelialRenderer.Piece> pieces){
        revision++;buckets.clear();cache.clear();int size=pieces.size();x=new double[size];y=new double[size];z=new double[size];
        for(int i=0;i<size;i++){var p=pieces.get(i);x[i]=(p.a().x+p.b().x)*.5;y[i]=(p.a().y+p.b().y)*.5;z[i]=(p.a().z+p.b().z)*.5;
            buckets.computeIfAbsent(BlockPos.asLong((int)Math.floor(x[i]),(int)Math.floor(y[i]),(int)Math.floor(z[i])),k->new ArrayList<>()).add(i);}
    }
    List<Sample> bind(List<Vec3> points,boolean connected,boolean returning,double length){
        var key=new Route(points,connected,returning);var old=cache.get(key);if(old!=null)return old;
        var projections=new HashMap<Integer,Projection>();double offset=0;
        int segments=connected?points.size()-1:1;
        for(int segment=0;segment<segments;segment++){
            var a=points.get(connected?segment:0);var b=points.get(connected?segment+1:0);
            double dx=b.x-a.x,dy=b.y-a.y,dz=b.z-a.z,n2=dx*dx+dy*dy+dz*dz,n=Math.sqrt(n2),radius=connected?connectedRadius:Math.sqrt(.30);
            if(connected&&n<.0001)continue;
            for(int bx=(int)Math.floor(Math.min(a.x,b.x)-radius);bx<=Math.floor(Math.max(a.x,b.x)+radius);bx++)
                for(int by=(int)Math.floor(Math.min(a.y,b.y)-radius);by<=Math.floor(Math.max(a.y,b.y)+radius);by++)
                    for(int bz=(int)Math.floor(Math.min(a.z,b.z)-radius);bz<=Math.floor(Math.max(a.z,b.z)+radius);bz++){
                        var ids=buckets.get(BlockPos.asLong(bx,by,bz));if(ids==null)continue;
                        for(int i:ids){double t=connected?Math.clamp(((x[i]-a.x)*dx+(y[i]-a.y)*dy+(z[i]-a.z)*dz)/n2,0,1):0;
                            double ex=x[i]-a.x-t*dx,ey=y[i]-a.y-t*dy,ez=z[i]-a.z-t*dz,dist=ex*ex+ey*ey+ez*ez;
                            var previous=projections.get(i);
                            if(dist<radius*radius&&(previous==null||dist<previous.separation))projections.put(i,new Projection(dist,offset+n*t));
                        }
                    }
            offset+=n;
        }
        var samples=new ArrayList<Sample>();projections.forEach((i,p)->samples.add(new Sample(i,returning?p.along:length-p.along)));
        samples.sort(Comparator.comparingDouble(Sample::distance));var result=List.copyOf(samples);cache.put(key,result);
        if(cache.size()>64)cache.remove(cache.keySet().iterator().next());return result;
    }
    static int lowerBound(List<Sample> samples,double distance){
        int lo=0,hi=samples.size();while(lo<hi){int mid=(lo+hi)>>>1;if(samples.get(mid).distance<distance)lo=mid+1;else hi=mid;}return lo;
    }
}
