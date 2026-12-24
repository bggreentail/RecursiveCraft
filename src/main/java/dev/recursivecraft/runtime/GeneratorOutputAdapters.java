package dev.recursivecraft.runtime;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.fml.ModList;

/** Explicit native contracts. Method-name guesses and periodic energy-buffer inference are prohibited. */
final class GeneratorOutputAdapters {
    private static final String APP="io.github.sapporo1101.appgen.common.blockentities.";
    record Adapter(PowerGridMeter.Kind kind,String source,Supplier<Object> object,LongSupplier energy,
                   LongSupplier limit,DoubleSupplier conversion,DoubleSupplier rating,boolean shared,
                   int consumptionChannel,DoubleSupplier demand,String demandBasis) {
        Adapter(PowerGridMeter.Kind kind,String source,Supplier<Object> object,LongSupplier energy,
                LongSupplier limit,DoubleSupplier conversion,DoubleSupplier rating,boolean shared) {
            this(kind,source,object,energy,limit,conversion,rating,shared,-1,()->Double.NaN,"unknown");
        }
        Adapter(PowerGridMeter.Kind kind,String source,Supplier<Object> object,LongSupplier energy,
                LongSupplier limit,DoubleSupplier conversion,DoubleSupplier rating) {
            this(kind,source,object,energy,limit,conversion,rating,false);
        }
        Object container(){return object.get();} long stored(){return energy.getAsLong();}
        long capacity(){return limit.getAsLong();} double fePerUnit(){return conversion.getAsDouble();}
        double rated(){try{return rating.getAsDouble();}catch(RuntimeException e){return Double.NaN;}}
        Adapter consumer(int channel,DoubleSupplier forecast,String basis) {
            return new Adapter(kind,source,object,energy,limit,conversion,rating,shared,channel,forecast,basis);
        }
        double predicted(){try{double value=demand.getAsDouble();return Double.isFinite(value)&&value>=0?value:Double.NaN;}
            catch(RuntimeException e){return Double.NaN;}}
    }
    static Adapter inspect(BlockEntity be) {
        if (be instanceof dev.recursivecraft.content.PowerNodeBlockEntity) return null;
        try {
            if(is(be,"owmii.powah.lib.block.AbstractEnergyProvider")) {
                Supplier<Object> energy=()->call(be,"getEnergy");
                return new Adapter(PowerGridMeter.Kind.GENERATOR,"powah:native",energy,
                    ()->number(call(energy.get(),"getStored")),()->number(call(energy.get(),"getCapacity")),
                    ()->1,()->number(call(be,"getGeneration")));
            }
            if(is(be,APP+"SingularityGeneratorBlockEntity") || is(be,APP+"FluxGeneratorBlockEntity"))
                return new Adapter(PowerGridMeter.Kind.GENERATOR,"appgen:delivered",()->be,
                    ()->-1,()->-1,()->1,()->number(call(be,"getGeneratePerTick")));
            if(is(be,"cy.jdkdigital.generatorgalore.common.block.entity.GeneratorBlockEntity")) {
                Supplier<Object> energy=()->field(be,"energyHandler");
                return new Adapter(PowerGridMeter.Kind.GENERATOR,"generatorgalore:native",energy,
                    ()->((IEnergyStorage)energy.get()).getEnergyStored(),()->((IEnergyStorage)energy.get()).getMaxEnergyStored(),
                    ()->1,()->((Number)call(be,"getGenerationRate")).doubleValue());
            }
            if(ModList.get().isLoaded("mekanism")) {
                Adapter mek=MekanismPowerAdapter.inspect(be);if(mek!=null)return mek;
            }
            Adapter nativeAdapter=MainstreamPowerAdapters.inspect(be);
            if(nativeAdapter!=null)return nativeAdapter;
            nativeAdapter=AePowerTelemetry.inspect(be);
            if(nativeAdapter!=null)return nativeAdapter;
            nativeAdapter=ConsumerPowerAdapters.inspect(be);
            if(nativeAdapter!=null)return nativeAdapter;
            if(be instanceof dev.recursivecraft.content.MachinePartBlockEntity)return null;
            Set<IEnergyStorage> seen=Collections.newSetFromMap(new IdentityHashMap<>());
            boolean input=false,output=false;IEnergyStorage first=null;net.minecraft.core.Direction firstSide=null;
            for(Direction side:new Direction[]{null,Direction.DOWN,Direction.UP,Direction.NORTH,Direction.SOUTH,Direction.WEST,Direction.EAST}) {
                IEnergyStorage storage=be.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,be.getBlockPos(),side);
                if(storage==null || !seen.add(storage))continue;
                if(first==null){first=storage;firstSide=side;}input|=storage.canReceive();output|=storage.canExtract();
            }
            if(first==null)return null;
            // No semantic knowledge of this device: never call an output-capable battery a generator.
            PowerGridMeter.Kind kind=input&&!output?PowerGridMeter.Kind.CONSUMER:PowerGridMeter.Kind.UNKNOWN;
            net.minecraft.core.Direction chosenSide=firstSide;
            java.util.function.Supplier<IEnergyStorage> storage=()->be.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,be.getBlockPos(),chosenSide);
            return new Adapter(kind,"neoforge:input",()->verifiedFeReceiver(storage.get()),
                ()->storage.get().getEnergyStored(),()->storage.get().getMaxEnergyStored(),()->1,()->Double.NaN);
        } catch(RuntimeException unavailable){return new Adapter(PowerGridMeter.Kind.UNKNOWN,"unsupported",()->null,()->-1,()->-1,()->1,()->Double.NaN);}
    }
    // Inheriting the marker is insufficient if a subclass replaces the native receive method.
    // Unknown overrides may bypass the hook entirely; never turn that absence into a measured zero.
    private static Object verifiedFeReceiver(IEnergyStorage storage) {
        if(storage==null)return null;
        try {
            return storage.getClass().getMethod("receiveEnergy",int.class,boolean.class)
                .getDeclaringClass()==net.neoforged.neoforge.energy.EnergyStorage.class?storage:null;
        }catch(NoSuchMethodException e){return null;}
    }
    static boolean is(Object value,String name) {
        if(value==null)return false;
        for(Class<?> c=value.getClass();c!=null;c=c.getSuperclass())if(c.getName().equals(name))return true;
        return false;
    }
    private static final Map<String,Method> METHODS=new java.util.concurrent.ConcurrentHashMap<>();
    static Object call(Object target,String name) {
        if(target==null)throw new IllegalStateException("Missing native object");
        String key=target.getClass().getName()+"#"+name;
        try {Method method=METHODS.get(key);if(method==null){
            try{method=target.getClass().getMethod(name);method.setAccessible(true);}catch(NoSuchMethodException ignored){}
            for(Class<?> c=target.getClass();method==null&&c!=null;c=c.getSuperclass())try{
                method=c.getDeclaredMethod(name);method.setAccessible(true);break;
            }catch(NoSuchMethodException ignored){}
            if(method==null)throw new NoSuchMethodException(key);
            METHODS.put(key,method);
        }return method.invoke(target);}
        catch(ReflectiveOperationException e){throw new IllegalStateException(key,e);}
    }
    static Object field(Object target,String name) {
        try{return FIELDS.computeIfAbsent(target.getClass().getName()+"#"+name,key->{
            for(Class<?> c=target.getClass();c!=null;c=c.getSuperclass())try{
                Field f=c.getDeclaredField(name);f.setAccessible(true);return f;
            }catch(NoSuchFieldException ignored){}
            throw new IllegalStateException(key);
        }).get(target);}catch(ReflectiveOperationException e){throw new IllegalStateException(name,e);}
    }
    private static final Map<String,Field> FIELDS=new java.util.concurrent.ConcurrentHashMap<>();
    static long number(Object value){return ((Number)value).longValue();}
}
