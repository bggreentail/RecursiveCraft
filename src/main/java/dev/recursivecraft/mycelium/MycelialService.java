package dev.recursivecraft.mycelium;

import java.util.*;
import appeng.blockentity.networking.ControllerBlockEntity;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;
import dev.recursivecraft.network.MycelialPayload;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="recursivecraft")
public final class MycelialService {
    private static final long GROWTH_STEP=12;
    public static void mother(ServerLevel level,BlockPos pos){
        if(!(level.getBlockEntity(pos) instanceof ControllerBlockEntity))return;
        var data=MycelialData.get(level);if(data.roots.add(pos.immutable())){
            data.rootBirths.put(pos.immutable(),level.getGameTime());data.setDirty();
        }
    }
    public static boolean valid(ServerLevel level,Face face){
        var outside=face.block().relative(face.normal());
        if(!level.hasChunkAt(face.block())||!level.hasChunkAt(outside))return false;
        return MycelialSurfaceSupport.supports(level,face.block())
                &&level.getBlockState(outside).getCollisionShape(level,outside).isEmpty();
    }
    private static List<Face> starts(ServerLevel level,BlockPos machine){
        var result=new ArrayList<Face>();
        for(var n:List.of(Direction.WEST,Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.UP,Direction.DOWN)){
            var f=new Face(machine,n);if(valid(level,f))result.add(f);
        }
        // Hollow hosts still have a supported root at their base perimeter.
        if(result.isEmpty())for(var n:Direction.Plane.HORIZONTAL){var f=new Face(machine.relative(n).below(),Direction.UP);if(valid(level,f))result.add(f);}
        return result;
    }
    public static void bound(ServerLevel level,GlobalPos anchor,BlockPos machine){
        if(!anchor.dimension().equals(level.dimension()))return;
        var data=MycelialData.get(level);if(!data.roots.contains(anchor.pos()))return;
        var key=new MycelialData.BranchKey(anchor.pos(),machine.immutable());
        var previous=data.branches.get(key);
        if(previous!=null&&previous.root.equals(anchor.pos()))return;
        var branch=new MycelialData.Branch(anchor.pos(),machine,level.getGameTime());
        data.branches.put(key,branch);data.invalidateBranchIndex();connect(level,data,branch);data.setDirty();
    }
    public static void unbound(ServerLevel level,BlockPos machine){var d=MycelialData.get(level);if(d.branches.keySet().removeIf(k->k.machine().equals(machine))){d.invalidateBranchIndex();d.setDirty();}}
    private static void connect(ServerLevel level,MycelialData data,MycelialData.Branch branch){
        if(!level.hasChunkAt(branch.root)||!(level.getBlockEntity(branch.root) instanceof ControllerBlockEntity))return;
        var tails=new LinkedHashMap<Face,List<Face>>();
        var center=Vec3.atCenterOf(branch.machine);
        var checked=new HashMap<Face,Boolean>();
        java.util.function.Predicate<Face> usable=f->checked.computeIfAbsent(f,k->valid(level,k));
        for(var root:starts(level,branch.root))tails.put(root,List.of(root));
        for(var other:data.branches.values())if(other!=branch&&other.connected&&other.root.equals(branch.root)){
            // Avoid allocating and validating suffixes for branches outside this search.
            boolean validated=false;
            for(int i=0;i<other.path.size();i++){
                var f=other.path.get(i);
                if(tails.containsKey(f)||f.center().distanceToSqr(center)>144)continue;
                if(!validated&&!other.path.stream().allMatch(usable))break;
                validated=true;
                tails.put(f,other.path.subList(i,other.path.size()));
            }
        }
        tails.keySet().removeIf(f->f.center().distanceToSqr(center)>144);
        var path=SurfaceRoutes.connect(starts(level,branch.machine),tails.keySet(),usable,branch.machine);
        if(!path.isEmpty()){
            var complete=new ArrayList<>(path);var tail=tails.get(path.getLast());complete.addAll(tail.subList(1,tail.size()));
            if(complete.size()<=1024){branch.path=complete;branch.probes.clear();branch.connected=true;branch.born=level.getGameTime();return;}
        }
        branch.connected=false;branch.path.clear();
        if(!branch.probes.isEmpty())return;
        var starts=starts(level,branch.machine);var random=new Random(branch.machine.asLong()^branch.root.asLong());
        var used=new HashSet<Face>();
        for(int i=0;i<2+random.nextInt(3)&&!starts.isEmpty();i++){
            var current=starts.get(i%starts.size());var probe=new ArrayList<Face>();probe.add(current);used.add(current);
            int reach=1+random.nextInt(3);
            for(int j=0;j<reach;j++){
                var options=SurfaceRoutes.neighbors(current,f->valid(level,f));options.removeIf(used::contains);
                if(options.isEmpty())break;current=options.get(random.nextInt(options.size()));probe.add(current);used.add(current);
            }branch.probes.add(probe);
        }
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){
        var server=event.getServer();if(server.getTickCount()%20!=0)return;
        var bindings=CraftlineSavedData.get(server);
        for(var level:server.getAllLevels()){
            var data=MycelialData.get(level);if(data.roots.isEmpty()&&data.branches.isEmpty())continue;
            if(data.roots.removeIf(p->level.hasChunkAt(p)&&!(level.getBlockEntity(p) instanceof ControllerBlockEntity))){
                data.rootBirths.keySet().retainAll(data.roots);data.setDirty();
            }
            // Observe successful binding changes including ritual-specific binding paths.
            for(var root:data.roots)for(var b:bindings.bindingsFor(GlobalPos.of(level.dimension(),root)))
                if(b.dimension().equals(level.dimension())&&level.hasChunkAt(b.position()))bound(level,b.networkAnchor(),b.position());
            var broken=new HashMap<Face,Boolean>();
            var it=data.branches.values().iterator();int attempts=0;
            for(;it.hasNext();){var b=it.next();
                if(!level.hasChunkAt(b.machine))continue;
                var binding=bindings.bindingAt(GlobalPos.of(level.dimension(),b.root),level.dimension(),b.machine);
                if(binding==null||!binding.networkAnchor().equals(GlobalPos.of(level.dimension(),b.root))
                        ||!data.roots.contains(b.root)||!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(b.machine).getBlock()).equals(binding.blockId())){
                    it.remove();data.invalidateBranchIndex();data.setDirty();continue;
                }
                if(b.connected&&b.path.stream().anyMatch(face->broken.computeIfAbsent(face,f->level.hasChunkAt(f.block())&&level.hasChunkAt(f.block().relative(f.normal()))&&!valid(level,f)))){
                    b.connected=false;b.path.clear();b.probes.clear();data.setDirty();
                }
            }
            // Rotate retries, so distant unreachable nodes cannot starve later additions.
            var pending=new ArrayList<>(data.branches.values());
            if(!pending.isEmpty())Collections.rotate(pending,-Math.floorMod(server.getTickCount()/20,pending.size()));
            for(var b:pending)if(!b.connected&&level.hasChunkAt(b.machine)&&attempts++<4){
                connect(level,data,b);data.setDirty();
            }
        }
        for(var player:server.getPlayerList().getPlayers())sync(player);
    }
    private static CompoundTag header(ServerLevel level,String kind){var t=new CompoundTag();t.putString("dimension",level.dimension().location().toString());t.putString("kind",kind);t.putLong("time",level.getGameTime());return t;}
    private record Edge(Face a,Face b){}
    private static void sync(ServerPlayer player){
        var level=player.serverLevel();var d=MycelialData.get(level);var t=header(level,"snapshot");
        var edges=new LinkedHashMap<Edge,CompoundTag>();var nodes=new ListTag();
        var checked=new HashMap<Face,Boolean>();
        int hostCount=0;
        for(var root:d.roots)if(hostCount<256&&root.distSqr(player.blockPosition())<96*96&&level.hasChunkAt(root)){
            hostCount++;
            for(var f:starts(level,root)){var n=f.save();n.putBoolean("mother",true);n.putLong("born",d.rootBirths.getOrDefault(root,0L));nodes.add(n);}
        }
        for(var b:d.branches.values()){
            if(hostCount<256&&b.machine.distSqr(player.blockPosition())<96*96&&level.hasChunkAt(b.machine)){
                hostCount++;
                for(var f:starts(level,b.machine)){
                    var n=f.save();n.putBoolean("connected",b.connected);n.putLong("born",b.born+(b.connected?b.path.size()*GROWTH_STEP:0));nodes.add(n);
                }
            }
            var paths=b.connected?List.of(b.path):b.probes;
            for(var path:paths)for(int i=0;i+1<path.size();i++){
                var a=path.get(i);var z=path.get(i+1);
                if(edges.size()>=4096)break;
                if(a.block().distSqr(player.blockPosition())>96*96)continue;
                var key=new Edge(a,z);var reverse=new Edge(z,a);var previous=edges.getOrDefault(key,edges.get(reverse));
                if(previous!=null){previous.putInt("uses",Math.min(4,previous.getInt("uses")+1));previous.putLong("born",Math.min(previous.getLong("born"),b.born));continue;}
                if(!checked.computeIfAbsent(a,f->valid(level,f))||!checked.computeIfAbsent(z,f->valid(level,f)))continue;
                var e=new CompoundTag();e.put("a",a.save());e.put("b",z.save());e.putInt("uses",1);e.putBoolean("connected",b.connected);
                // Existing shared edges keep their earlier birth; new segments grow from tree toward machine.
                e.putLong("born",b.born+(b.connected?path.size()-i-2:i)*GROWTH_STEP);edges.put(key,e);
            }
        }
        var list=new ListTag();edges.values().forEach(list::add);t.put("edges",list);t.put("nodes",nodes);
        PacketDistributor.sendToPlayer(player,new MycelialPayload(t));
    }
    private record PulseKey(BlockPos machine,boolean returning,GlobalPos anchor){}
    private static final Map<ServerLevel,Map<PulseKey,Long>> PULSES=new WeakHashMap<>();
    public static void pulse(ServerLevel level,BlockPos machine,boolean returning){
        pulse(level,machine,null,returning);
    }
    public static void pulse(ServerLevel level,BlockPos machine,GlobalPos anchor,boolean returning){
        try{sendPulse(level,machine,anchor,returning);}catch(RuntimeException failure){
            org.slf4j.LoggerFactory.getLogger(MycelialService.class).warn("Mycelial visual event failed; inventory transaction remains authoritative",failure);
        }
    }
    private static void sendPulse(ServerLevel level,BlockPos machine,GlobalPos anchor,boolean returning){
        if(level==null||level.players().isEmpty())return;
        var branches=MycelialData.get(level).branchesAt(machine);
        if(branches.isEmpty())return;
        var times=PULSES.computeIfAbsent(level,l->new HashMap<>());
        var key=new PulseKey(machine.immutable(),returning,anchor);
        long now=level.getGameTime();
        if(now-times.getOrDefault(key,-100L)<6)return;
        for(var branch:branches){
            if(anchor!=null&&!dev.recursivecraft.integration.ae2.AeNetworkLink.sameNetwork(
                    level.getServer(),anchor,GlobalPos.of(level.dimension(),branch.root)))continue;
            var path=branch.connected?branch.path:starts(level,machine);
            MycelialPayload packet=null;
            for(var player:level.players()){
                if(!nearPath(path,player.blockPosition()))continue;
                if(packet==null){
                    var t=header(level,"pulse");
                    t.putBoolean("returning",returning);t.putLong("machine",machine.asLong());
                    t.put("path",MycelialData.faces(path));t.putBoolean("connected",branch.connected);
                    packet=new MycelialPayload(t);
                }
                PacketDistributor.sendToPlayer(player,packet);
            }
            times.put(key,now);
        }
        if(times.size()>4096)times.entrySet().removeIf(e->now-e.getValue()>100);
    }
    private static boolean nearPath(List<Face> path,BlockPos pos){
        for(var f:path)if(f.block().distSqr(pos)<96*96)return true;
        return false;
    }
    private MycelialService(){}
}
