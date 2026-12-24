package dev.recursivecraft.data;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import dev.recursivecraft.config.RecursiveCraftConfig;

/** Permanent growth belongs to the player and controller, so terminal replacement cannot lose it. */
public final class TerminalProgressionData extends SavedData {
    public static final class Profile {
        public BigInteger processors=BigInteger.ZERO, matrices=BigInteger.ZERO;
        public int baselineParallel, baselineOperations, baselineDispatch=32;
        /** Empty id in manual mode selects the built-in alpha core. */
        public boolean manualCpu;
        public boolean quantumCpuUpgrade;
        public String selectedCpuId = "";
        Profile() {
            this(RecursiveCraftConfig.PARALLEL_ORDER_STEPS.get(),RecursiveCraftConfig.CRAFT_OPERATIONS_PER_TICK.get(),32);
        }
        public Profile(int parallel,int operations,int dispatch) {
            baselineParallel=Math.max(1,parallel);baselineOperations=Math.max(1,operations);baselineDispatch=Math.max(1,dispatch);
        }
        public BigInteger parallel() { return processors.add(BigInteger.ONE); }
        public BigInteger operations() { return matrices.add(BigInteger.ONE).multiply(BigInteger.valueOf(dev.recursivecraft.config.RecursiveCraftConfig.craftOperationsPerMatrix())); }
        public int parallelLimit(boolean debug) { return debug ? baselineParallel : parallel().min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue(); }
        public long operationsLimit(boolean debug) { return debug ? baselineOperations : operations().min(BigInteger.valueOf(Long.MAX_VALUE)).longValue(); }
        public CompoundTag save() {
            var tag=new CompoundTag(); tag.putString("processors",processors.toString()); tag.putString("matrices",matrices.toString());
            tag.putInt("baseline_parallel",baselineParallel);tag.putInt("baseline_operations",baselineOperations);tag.putInt("baseline_dispatch",baselineDispatch);
            tag.putBoolean("manual_cpu", manualCpu);tag.putString("selected_cpu_id", selectedCpuId);
            tag.putBoolean("quantum_cpu_upgrade", quantumCpuUpgrade);
            return tag;
        }
    }
    private final Map<String,Profile> profiles=new HashMap<>();
    public static TerminalProgressionData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(TerminalProgressionData::new,TerminalProgressionData::load),"recursivecraft_terminal_growth");
    }
    public Profile profile(UUID player,GlobalPos anchor) {
        String key=player+"/"+anchor.dimension().location()+"/"+anchor.pos().asLong();
        return profiles.computeIfAbsent(key,ignored->{setDirty();return new Profile();});
    }
    public static TerminalProgressionData load(CompoundTag tag,HolderLookup.Provider registries) {
        var data=new TerminalProgressionData();
        for(String key:tag.getAllKeys()) {
            var value=tag.getCompound(key);var profile=new Profile();
            profile.processors=number(value.getString("processors"));profile.matrices=number(value.getString("matrices"));
            if(value.contains("baseline_parallel"))profile.baselineParallel=Math.max(1,value.getInt("baseline_parallel"));
            if(value.contains("baseline_operations"))profile.baselineOperations=Math.max(1,value.getInt("baseline_operations"));
            if(value.contains("baseline_dispatch"))profile.baselineDispatch=Math.max(1,value.getInt("baseline_dispatch"));
            profile.manualCpu=value.getBoolean("manual_cpu");profile.selectedCpuId=value.getString("selected_cpu_id");
            profile.quantumCpuUpgrade=value.getBoolean("quantum_cpu_upgrade");
            data.profiles.put(key,profile);
        }
        return data;
    }
    private static BigInteger number(String value) {try{return new BigInteger(value).max(BigInteger.ZERO);}catch(NumberFormatException ignored){return BigInteger.ZERO;}}
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {profiles.forEach((key,value)->tag.put(key,value.save()));return tag;}
}
