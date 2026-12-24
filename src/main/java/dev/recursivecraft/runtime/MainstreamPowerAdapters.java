package dev.recursivecraft.runtime;

import java.util.Optional;
import java.util.function.Supplier;
import net.minecraft.world.level.block.entity.BlockEntity;
import static dev.recursivecraft.runtime.GeneratorOutputAdapters.*;

/** Versioned native contracts, verified against the installed 1.21.1 implementations.
 * No registry-name heuristic: a battery or a steam-only reactor is not a generator.
 */
final class MainstreamPowerAdapters {
    static Adapter inspect(BlockEntity be) {
        if(is(be,"aztech.modern_industrialization.machines.blockentities.GeneratorMachineBlockEntity")) {
            Supplier<Object> energy=()->call(be,"getEnergyComponent");
            return new Adapter(PowerGridMeter.Kind.GENERATOR,"modern_industrialization:native-eu",energy,
                ()->miStored(energy.get(),"getEu"),()->miStored(energy.get(),"getCapacity"),
                MainstreamPowerAdapters::miRatio,()->Double.NaN);
        }
        String aa="de.ellpeck.actuallyadditions.mod.tile.TileEntity";
        for(String name:new String[]{"CoalGenerator","OilGenerator","LeafGenerator","BioReactor","HeatCollector"})
            if(is(be,aa+name))return buffered("actuallyadditions:native",()->field(be,"storage"),"getEnergyStored","getMaxEnergyStored");
        if(is(be,"com.buuz135.industrial.block.tile.IndustrialGeneratorTile"))
            return buffered("industrialforegoing:native",()->call(be,"getEnergyStorage"),"getEnergyStored","getMaxEnergyStored");
        if(is(be,"com.enderio.enderio.content.machines.stirling_generator.StirlingGeneratorBlockEntity"))
            return buffered("enderio:stirling",()->call(be,"getEnergyStorage"),"getEnergyStored","getMaxEnergyStored");
        if(is(be,"com.brandon3055.draconicevolution.blocks.tileentity.TileGenerator"))
            return buffered("draconicevolution:generator",()->field(be,"opStorage"),"getOPStored","getMaxOPStored");
        if(is(be,"mcjty.rftoolspower.modules.generator.blocks.CoalGeneratorTileEntity")
            ||is(be,"mcjty.rftoolspower.modules.blazing.blocks.BlazingGeneratorTileEntity"))
            return buffered("rftoolspower:native",()->field(be,"energyStorage"),"getEnergy","getCapacity");
        if(is(be,"com.mrh0.createaddition.blocks.alternator.AlternatorBlockEntity"))
            return buffered("createaddition:alternator",()->field(be,"energy"),"getEnergyStored","getMaxEnergyStored");
        if(is(be,"blusunrize.immersiveengineering.common.blocks.metal.DynamoBlockEntity"))
            return direct("immersiveengineering:dynamo",()->field(be,"rotationCap"),false);
        if(is(be,"blusunrize.immersiveengineering.common.blocks.metal.ThermoelectricGenBlockEntity"))
            return direct("immersiveengineering:thermoelectric",()->be,false);
        String ie="blusunrize.immersiveengineering.api.multiblocks.blocks.registry.MultiblockBlockEntity";
        if(is(be,ie+"Master")||is(be,ie+"Dummy")) {
            Supplier<Object> state=()->call(call(be,"getHelper"),"getState");
            if(is(state.get(),"blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic$State"))
                return direct("immersiveengineering:diesel",state,true);
        }
        if(is(be,"it.zerono.mods.extremereactors.gamecontent.multiblock.reactor.part.AbstractReactorEntity")
            ||is(be,"it.zerono.mods.extremereactors.gamecontent.multiblock.turbine.part.AbstractTurbineEntity")) {
            Supplier<Object> buffer=()->{
                Object controller=((Optional<?>)call(be,"getMultiblockController")).orElse(null);
                return controller!=null && Boolean.TRUE.equals(call(controller,"isAssembled"))?call(controller,"getEnergyBuffer"):null;
            };
            return new Adapter(PowerGridMeter.Kind.GENERATOR,"extremereactors:native",buffer,
                ()->buffer.get()==null?-1:NativePowerAccess.wideLong(call(buffer.get(),"getEnergyStored")),
                ()->buffer.get()==null?-1:NativePowerAccess.wideLong(field(buffer.get(),"_capacity")),
                ()->1,()->Double.NaN,true);
        }
        return null;
    }
    private static Adapter buffered(String source,Supplier<Object> energy,String stored,String capacity) {
        return new Adapter(PowerGridMeter.Kind.GENERATOR,source,energy,
            ()->number(call(energy.get(),stored)),()->number(call(energy.get(),capacity)),()->1,()->Double.NaN);
    }
    private static Adapter direct(String source,Supplier<Object> energy,boolean shared) {
        return new Adapter(PowerGridMeter.Kind.GENERATOR,source,energy,()->0,()->0,()->1,()->Double.NaN,shared);
    }
    static long miStored(Object energy,String getter) {
        long value=number(call(energy,getter));long ratio=(long)miRatio();
        return value>Long.MAX_VALUE/ratio?Long.MAX_VALUE:value*ratio;
    }
    static double miRatio() {
        try {
            Object config=Class.forName("aztech.modern_industrialization.config.MIServerConfig").getField("INSTANCE").get(null);
            return ((Number)call(field(config,"forgeEnergyPerEu"),"get")).doubleValue();
        }catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
}
