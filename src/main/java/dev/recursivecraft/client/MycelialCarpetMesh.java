package dev.recursivecraft.client;

import dev.recursivecraft.mycelium.SurfaceRoutes;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;
import dev.recursivecraft.mycelium.MycelialSurfaceSupport;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** Restored 0.25.260 flat carpet on the current arrival wave; protected hosts keep corner brackets. */
final class MycelialCarpetMesh {
    static final int GRID=32, MAX_FACES=8192;
    static final double BODY_HEIGHT=.00525, CORNER_HEIGHT=.125/16;
    static final double HEIGHT=CORNER_HEIGHT+.001; // maximum of unchanged corner marks and old flat tissue
    private static final int MACHINE_CORNER_COLOR=0xCDE181; // preserve 0.25.265 corner palette
    private static final Comparator<Face> FACE_ORDER=Comparator.comparingLong((Face f)->f.block().asLong()).thenComparingInt(f->f.normal().ordinal());
    private record Seed(long born,double reach){}
    private record Frame(Face face,Vec3 normal,Vec3 u,Vec3 v) {
        Frame(Face f){this(f,Vec3.atLowerCornerOf(f.normal().getNormal()),u(f.normal()),v(f.normal()));}
        private static Vec3 u(Direction n){return n.getAxis()==Direction.Axis.X?new Vec3(0,0,1):new Vec3(1,0,0);}
        private static Vec3 v(Direction n){return Vec3.atLowerCornerOf(n.getNormal()).cross(u(n));}
        Vec3 point(double x,double y){return face.center().add(u.scale(x/GRID-.5)).add(v.scale(y/GRID-.5));}
        int x(Vec3 p){return Math.clamp((int)Math.floor(p.subtract(face.center()).dot(u)*GRID+GRID/2.0),0,GRID-1);}
        int y(Vec3 p){return Math.clamp((int)Math.floor(p.subtract(face.center()).dot(v)*GRID+GRID/2.0),0,GRID-1);}
    }
    private record Pixel(int face,int x,int y){}
    private record Wave(Pixel pixel,double score,double arrival){}
    private record Tissue(double score,long born,int color,double height,int side){}
    private static long birth(double arrival){return Math.max(0,(long)Math.ceil(arrival/2)*2);}
    private final ClientLevel level;
    private final Predicate<Face> support;
    private final Map<Face,Seed> seeds=new HashMap<>();
    private final Set<BlockPos> hosts=new HashSet<>();
    private final Set<BlockPos> nodeHosts=new HashSet<>();
    private final Map<Face,Boolean> allowed=new LinkedHashMap<>();
    private final Map<Face,Integer> supportStates=new HashMap<>();
    private final List<Frame> frames=new ArrayList<>();
    private final Map<Face,Integer> faceIds=new HashMap<>();
    private int[][] neighbors;
    private boolean frozen;

    MycelialCarpetMesh(ClientLevel level){this.level=level;this.support=this::valid;}
    MycelialCarpetMesh(ClientLevel level,Set<BlockPos> hosts){this(level);this.hosts.addAll(hosts);this.nodeHosts.addAll(hosts);}
    /** Same frozen generator with an explicit surface fixture for offline verification. */
    MycelialCarpetMesh(Predicate<Face> support){this.level=null;this.support=support;}
    MycelialCarpetMesh(Predicate<Face> support,Set<BlockPos> hosts){this(support);this.hosts.addAll(hosts);this.nodeHosts.addAll(hosts);}
    void seed(Face face,long born,double reach) {
        if(frozen)throw new IllegalStateException("Surface snapshot already frozen");
        seeds.merge(face,new Seed(born,reach),(a,b)->new Seed(Math.min(a.born,b.born),Math.max(a.reach,b.reach)));
    }
    private int state(Face face) {
        var outside=face.block().relative(face.normal());
        if(!level.hasChunkAt(face.block())||!level.hasChunkAt(outside))return -1;
        return 31*Block.getId(level.getBlockState(face.block()))+Block.getId(level.getBlockState(outside));
    }
    private boolean valid(Face face) {
        var pos=face.block();var outside=pos.relative(face.normal());
        return level.hasChunkAt(pos)&&level.hasChunkAt(outside)
            &&MycelialSurfaceSupport.supports(level,pos)
            &&level.getBlockState(outside).getCollisionShape(level,outside).isEmpty();
    }
    boolean supportsUnchanged() {
        if(level==null)return true;
        for(var entry:supportStates.entrySet()){
            int current=state(entry.getKey());if(current==entry.getValue())continue;
            if(valid(entry.getKey())!=allowed.get(entry.getKey()))return false;
            entry.setValue(current);
        }
        return true;
    }
    private boolean snapshot(Face face) {
        return allowed.computeIfAbsent(face,f->{if(level!=null){supportStates.put(f,state(f));if(level.getBlockEntity(f.block())!=null)hosts.add(f.block());}return support.test(f);});
    }
    /** Only this method reads the level. Expansion and rasterization happen on the worker. */
    void freezeSupport() {
        if(frozen)return;
        var depth=new HashMap<Face,Integer>();var queue=new ArrayDeque<Face>();
        // Reserve authoritative seed faces before spending the bounded budget on surroundings.
        for(var face:seeds.keySet().stream().sorted(FACE_ORDER).toList()) {
            if(depth.size()>=MAX_FACES)break;
            if(snapshot(face)){depth.put(face,0);queue.add(face);}
        }
        while(!queue.isEmpty()){
            var face=queue.removeFirst();int distance=depth.get(face);if(distance>=3)continue;
            for(var next:SurfaceRoutes.neighbors(face,this::snapshot)){
                if(depth.containsKey(next)||depth.size()>=MAX_FACES)continue;
                depth.put(next,distance+1);queue.addLast(next);
            }
        }
        for(var face:depth.keySet().stream().sorted(FACE_ORDER).toList()){
            faceIds.put(face,frames.size());frames.add(new Frame(face));
        }
        neighbors=new int[frames.size()][4];
        for(int i=0;i<frames.size();i++){
            Arrays.fill(neighbors[i],-1);var frame=frames.get(i);
            for(int edge=0;edge<4;edge++){
                var vector=(edge<2?frame.u:frame.v).scale((edge&1)==0?1:-1);
                var tangent=Direction.getNearest(vector.x,vector.y,vector.z);
                var face=frame.face;
                for(var next:List.of(new Face(face.block().relative(tangent),face.normal()),new Face(face.block(),tangent),
                        new Face(face.block().relative(tangent).relative(face.normal()),tangent.getOpposite()))) {
                    var id=faceIds.get(next);if(id!=null){neighbors[i][edge]=id;break;}
                }
            }
        }
        frozen=true;
    }
    private static void checkCancelled(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();}
    private Pixel step(Pixel p,int dx,int dy) {
        int x=p.x+dx,y=p.y+dy;if(x>=0&&x<GRID&&y>=0&&y<GRID)return new Pixel(p.face,x,y);
        if(dx!=0&&dy!=0)return null;
        int edge=x>=GRID?0:x<0?1:y>=GRID?2:3,next=neighbors[p.face][edge];if(next<0)return null;
        var from=frames.get(p.face);var to=frames.get(next);
        var seam=from.point(p.x+.5+dx*.5,p.y+.5+dy*.5);
        return new Pixel(next,to.x(seam),to.y(seam));
    }
    private static final int[][] STEPS={{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private static void offer(Wave wave,Map<Pixel,List<Wave>> arrivals,Map<Pixel,Tissue> tissue,PriorityQueue<Wave> queue){
        var alternatives=arrivals.computeIfAbsent(wave.pixel,ignored->new ArrayList<>());
        // A late, long-reach wave and an early, short-reach wave must both survive until
        // one dominates the other in BOTH remaining reach and arrival time.
        for(var old:alternatives)if(old.score<=wave.score&&old.arrival<=wave.arrival)return;
        alternatives.removeIf(old->wave.score<=old.score&&wave.arrival<=old.arrival);
        alternatives.add(wave);var old=tissue.get(wave.pixel);long born=birth(wave.arrival);
        tissue.put(wave.pixel,new Tissue(old==null?wave.score:Math.min(wave.score,old.score),old==null?born:Math.min(born,old.born),0,0,0));queue.add(wave);
    }
    List<MycelialRenderer.Piece> build() {
        if(!frozen)throw new IllegalStateException("Freeze the support snapshot before generating");
        var tissue=new HashMap<Pixel,Tissue>();
        var arrivals=new HashMap<Pixel,List<Wave>>();
        var queue=new PriorityQueue<Wave>(Comparator.comparingDouble(Wave::score).thenComparingInt(w->w.pixel.face).thenComparingInt(w->w.pixel.y).thenComparingInt(w->w.pixel.x).thenComparingDouble(Wave::arrival));
        for(var entry:seeds.entrySet()){
            var id=faceIds.get(entry.getKey());if(id==null)continue;var seed=entry.getValue();
            var pos=entry.getKey().center();double reach=seed.reach*(.88+.24*MycelialCarpetPattern.noise(pos.x*1.3,pos.y*1.3,pos.z*1.3));
            // A small area nucleus, rather than a line between route endpoints.
            for(int y=GRID/2-2;y<GRID/2+2;y++)for(int x=GRID/2-2;x<GRID/2+2;x++){
                var p=new Pixel(id,x,y);double score=-reach;
                double arrival=seed.born==0?-100000:seed.born;
                offer(new Wave(p,score,arrival),arrivals,tissue,queue);
            }
        }
        int iterations=0;
        while(!queue.isEmpty()){
            if((++iterations&2047)==0)checkCancelled();
            var wave=queue.remove();
            if(!arrivals.get(wave.pixel).contains(wave))continue;
            for(var delta:STEPS){
                var next=step(wave.pixel,delta[0],delta[1]);if(next==null)continue;
                var point=frames.get(next.face).point(next.x+.5,next.y+.5);
                double cost=(delta[0]!=0&&delta[1]!=0?Math.sqrt(2):1)/GRID*MycelialCarpetPattern.cost(point.x,point.y,point.z);
                double score=wave.score+cost;if(score>0)continue;
                double arrival=wave.arrival<0?wave.arrival:wave.arrival+cost*36;
                offer(new Wave(next,score,arrival),arrivals,tissue,queue);
            }
        }
        var tiles=new Tissue[frames.size()][GRID*GRID];
        for(var entry:tissue.entrySet()){
            var pixel=entry.getKey();var t=entry.getValue();var point=frames.get(pixel.face).point(pixel.x+.5,pixel.y+.5);
            var frame=frames.get(pixel.face);
            long plane=Math.round(point.dot(frame.normal))*7+frame.face.normal().ordinal();
            if(hosts.contains(frame.face.block()))continue;
            int color=MycelialCarpetPattern.material(point.dot(frame.u),point.dot(frame.v),plane,point.x,point.y,point.z,t.score);
            if(color==0)continue;
            tiles[pixel.face][pixel.y*GRID+pixel.x]=new Tissue(t.score,t.born,color,BODY_HEIGHT,color);
        }
        // Same face-local accents as 0.25.260. Protected hosts have no tissue to decorate.
        for(int face=0;face<frames.size();face++){checkCancelled();decorate(face,tiles[face]);}
        var result=new ArrayList<MycelialRenderer.Piece>();
        cornerMarkers(tissue,result);
        for(int face=0;face<frames.size();face++)rectangles(frames.get(face),tiles[face],result);
        return List.copyOf(result);
    }
    private void cornerMarkers(Map<Pixel,Tissue> tissue,List<MycelialRenderer.Piece> result){
        var births=new HashMap<Integer,Long>();
        tissue.forEach((pixel,t)->{if(nodeHosts.contains(frames.get(pixel.face).face.block()))births.merge(pixel.face,t.born,Math::min);});
        var field=new Tissue[frames.size()][GRID*GRID];
        for(var entry:births.entrySet()){
            int face=entry.getKey();var f=frames.get(face);long born=entry.getValue();
            for(int cy=0;cy<2;cy++)for(int cx=0;cx<2;cx++){
                long key=BlockPos.containing(f.point(cx*GRID,cy*GRID)).asLong();
                double sx=cx==0?1:-1,sy=cy==0?1:-1;
                // Align the corner strokes to pixel centres: one slender leg, not a doubled border.
                double x=cx==0?.5/GRID:1-.5/GRID,y=cy==0?.5/GRID:1-.5/GRID;
                double lu=.18+.08*MycelialCarpetPattern.random(key,3,151),lv=.18+.08*MycelialCarpetPattern.random(key,7,151),r=1.0/GRID;
                var a=f.point((x+sx*lu)*GRID,y*GRID);var b=f.point((x+sx*r)*GRID,y*GRID);
                var corner=f.point(x*GRID,y*GRID);var c=f.point(x*GRID,(y+sy*r)*GRID);var d=f.point(x*GRID,(y+sy*lv)*GRID);
                stroke(face,a,a.lerp(b,.5),b,born,born==0?0:born+3,field,.65);
                stroke(face,b,corner,c,born==0?0:born+3,born==0?0:born+6,field,.65);
                stroke(face,c,c.lerp(d,.5),d,born==0?0:born+6,born==0?0:born+9,field,.65);
            }
        }
        for(int face=0;face<frames.size();face++)rectangles(frames.get(face),field[face],result);
    }
    private void stroke(int face,Vec3 start,Vec3 control,Vec3 end,long startBorn,long endBorn,Tissue[][] field,double width){
        var f=frames.get(face);int samples=Math.max(16,(int)Math.ceil((start.distanceTo(control)+control.distanceTo(end))*GRID*3));
        for(int i=0;i<=samples;i++){
            double t=i/(double)samples;
            var p=start.scale((1-t)*(1-t)).add(control.scale(2*t*(1-t))).add(end.scale(t*t));
            double px=p.subtract(f.face.center()).dot(f.u)*GRID+GRID*.5,py=p.subtract(f.face.center()).dot(f.v)*GRID+GRID*.5;
            double radius=(.80+.20*MycelialCarpetPattern.noise(p.x*1.3,p.y*1.3+7,p.z*1.3))*width;
            long born=startBorn==0&&endBorn==0?0:birth(startBorn+(endBorn-startBorn)*t);
            int color=MACHINE_CORNER_COLOR;
            for(int y=Math.max(0,(int)Math.floor(py-radius));y<=Math.min(GRID-1,(int)Math.floor(py+radius));y++)
                for(int x=Math.max(0,(int)Math.floor(px-radius));x<=Math.min(GRID-1,(int)Math.floor(px+radius));x++){
                    if((x+.5-px)*(x+.5-px)+(y+.5-py)*(y+.5-py)>radius*radius)continue;
                    int at=y*GRID+x;var old=field[face][at];
                    field[face][at]=new Tissue(-1,old==null?born:Math.min(old.born,born),color,CORNER_HEIGHT,color);
                }
        }
    }
   private void decorate(int face, Tissue[] tile) {
      Face f = this.frames.get(face).face;
      Random random = new Random(MycelialCarpetPattern.hash(f.block().asLong(), (long)f.normal().ordinal(), 9187L));
      ArrayList<Integer> candidates = new ArrayList<>();

      for (int y = 5; y < 27; y++) {
         for (int x = 5; x < 27; x++) {
            Tissue t = tile[y * 32 + x];
            if (t != null && t.score < -0.48) {
               candidates.add(y * 32 + x);
            }
         }
      }

      if (!candidates.isEmpty()) {
         if (random.nextDouble() < 0.2) {
            int root = candidates.get(random.nextInt(candidates.size()));
            int xx = root % 32;
            int y = root / 32;

            for (int j = 0; j < 3 + random.nextInt(3); j++) {
               accent(tile, xx + random.nextInt(5) - 2, y + random.nextInt(5) - 2, j % 2 == 0 ? 14469262 : 15725273);
            }
         }

         if (random.nextDouble() < 0.48) {
            Frame frame = this.frames.get(face);
            long plane = Math.round(frame.face.center().dot(frame.normal)) * 7L + (long)f.normal().ordinal();

            for (int y = 0; y < 32; y++) {
               for (int xx = 0; xx < 32; xx++) {
                  Vec3 point = frame.point((double)xx + 0.5, (double)y + 0.5);
                  int color = MycelialCarpetPattern.accent(point.dot(frame.u), point.dot(frame.v), plane);
                  if (color != 0) {
                     Tissue t = tile[y * 32 + xx];
                     if (t == null) {
                        label97:
                        for (int dy = -2; dy <= 2; dy++) {
                           for (int dx = -2; dx <= 2; dx++) {
                              int nx = xx + dx;
                              int ny = y + dy;
                              if (nx >= 0 && nx < 32 && ny >= 0 && ny < 32) {
                                 Tissue neighbor = tile[ny * 32 + nx];
                                 if (neighbor != null && neighbor.score < -0.48) {
                                    t = neighbor;
                                    break label97;
                                 }
                              }
                           }
                        }
                     }

                     if (t != null && t.score < -0.48) {
                        tile[y * 32 + xx] = new Tissue(t.score, t.born, color, BODY_HEIGHT, color);
                     }
                  }
               }
            }
         }

         for (int attempt = 0; attempt < 5; attempt++) {
            int xxx = 2 + random.nextInt(28);
            int y = 2 + random.nextInt(28);
            Tissue tx = tile[y * 32 + xxx];
            if (tx != null && tx.score > -0.3 && tx.score < -0.08) {
               accent(tile, xxx, y, 14476973);
               accent(tile, xxx + 1, y - 1, 14476973);
            }
         }
      }
   }

   private static void accent(Tissue[] tile, int x, int y, int color) {
      if (x >= 0 && x < 32 && y >= 0 && y < 32) {
         int index = y * 32 + x;
         Tissue old = tile[index];
         if (old != null) {
            tile[index] = new Tissue(old.score, old.born, color, BODY_HEIGHT, color);
         }
      }
   }

    private static boolean same(Tissue a,Tissue b){return b!=null&&a.color==b.color&&a.born==b.born&&a.height==b.height;}
    /** Merge matching tissue tops; fine crowns keep a separate, thin plane. */
    private static void rectangles(Frame frame,Tissue[] tile,List<MycelialRenderer.Piece> result){
        for(int y=0;y<GRID;y++)for(int x=0;x<GRID;x++){
            int at=y*GRID+x;var t=tile[at];if(t==null)continue;
            int width=1;while(x+width<GRID&&same(t,tile[at+width]))width++;
            int height=1;
            outer:while(y+height<GRID){for(int dx=0;dx<width;dx++)if(!same(t,tile[(y+height)*GRID+x+dx]))break outer;height++;}
            var a=frame.point(x,y+height*.5);var b=frame.point(x+width,y+height*.5);
            result.add(new MycelialRenderer.Piece(a,b,frame.normal,height*.5/GRID,t.height,t.color,t.born,1));
            for(int dy=0;dy<height;dy++)Arrays.fill(tile,(y+dy)*GRID+x,(y+dy)*GRID+x+width,null);
        }
    }
}
