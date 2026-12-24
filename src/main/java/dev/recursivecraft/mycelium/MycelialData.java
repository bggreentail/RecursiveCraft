package dev.recursivecraft.mycelium;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import dev.recursivecraft.mycelium.SurfaceRoutes.Face;

/** Visual topology is independent of machine inventories and order reservations. */
public final class MycelialData extends SavedData {
    public static final class Branch {
        public BlockPos root,machine;
        public List<Face> path=new ArrayList<>();
        public List<List<Face>> probes=new ArrayList<>();
        public long born;
        public boolean connected;
        public Branch(BlockPos root,BlockPos machine,long born){this.root=root.immutable();this.machine=machine.immutable();this.born=born;}
    }
    public final Set<BlockPos> roots=new LinkedHashSet<>();
    /** Missing timestamps in older saves mean mature tissue, not a new growth animation. */
    public final Map<BlockPos,Long> rootBirths=new LinkedHashMap<>();
    public record BranchKey(BlockPos root,BlockPos machine) {}
    public final Map<BranchKey,Branch> branches=new LinkedHashMap<>();
    // Derived, server-thread only. Never stored in a save.
    private Map<BlockPos,List<Branch>> byMachine;
    void invalidateBranchIndex(){byMachine=null;}
    List<Branch> branchesAt(BlockPos machine){
        if(byMachine==null){
            byMachine=new HashMap<>();
            for(var b:branches.values())byMachine.computeIfAbsent(b.machine,k->new ArrayList<>()).add(b);
        }
        return byMachine.getOrDefault(machine,List.of());
    }
    public static MycelialData get(ServerLevel level){return level.getDataStorage().computeIfAbsent(new Factory<>(MycelialData::new,MycelialData::load),"recursivecraft_mycelium_v1");}
    public static ListTag faces(List<Face> path){var list=new ListTag();path.forEach(f->list.add(f.save()));return list;}
    public static List<Face> faces(ListTag tag){var list=new ArrayList<Face>();for(var value:tag)list.add(Face.load((CompoundTag)value));return list;}
    public static MycelialData load(CompoundTag tag,HolderLookup.Provider registries){
        var d=new MycelialData();for(long p:tag.getLongArray("roots"))d.roots.add(BlockPos.of(p));
        for(var value:tag.getList("rootBirths",Tag.TAG_COMPOUND)){
            var t=(CompoundTag)value;var pos=BlockPos.of(t.getLong("pos"));
            if(d.roots.contains(pos))d.rootBirths.put(pos,t.getLong("born"));
        }
        for(var value:tag.getList("branches",Tag.TAG_COMPOUND)){
            var t=(CompoundTag)value;var b=new Branch(BlockPos.of(t.getLong("root")),BlockPos.of(t.getLong("machine")),t.getLong("born"));
            b.connected=t.getBoolean("connected");b.path=faces(t.getList("path",Tag.TAG_COMPOUND));
            for(var probe:t.getList("probes",Tag.TAG_LIST))b.probes.add(faces((ListTag)probe));
            d.branches.put(new BranchKey(b.root,b.machine),b);
        }return d;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries){
        tag.putLongArray("roots",roots.stream().mapToLong(BlockPos::asLong).toArray());var list=new ListTag();
        var births=new ListTag();for(var root:roots){
            var t=new CompoundTag();t.putLong("pos",root.asLong());t.putLong("born",rootBirths.getOrDefault(root,0L));births.add(t);
        }tag.put("rootBirths",births);
        for(var b:branches.values()){
            var t=new CompoundTag();t.putLong("root",b.root.asLong());t.putLong("machine",b.machine.asLong());t.putLong("born",b.born);t.putBoolean("connected",b.connected);t.put("path",faces(b.path));
            var probes=new ListTag();b.probes.forEach(p->probes.add(faces(p)));t.put("probes",probes);list.add(t);
        }tag.put("branches",list);return tag;
    }
}
