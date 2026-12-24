package dev.recursivecraft.runtime;

import static dev.recursivecraft.runtime.GeneratorOutputAdapters.*;
import java.util.function.*;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** Verified consumer contracts: native work costs, not port throughput or a buffer delta. */
final class ConsumerPowerAdapters {
    private ConsumerPowerAdapters() { }
    static Adapter inspect(BlockEntity be) {
        if(is(be,"com.mrh0.createaddition.blocks.electric_motor.ElectricMotorBlockEntity")) {
            return fe("createaddition:motor",()->field(be,"energy"),3,()->{
                try {
                    float target=((Number)call(field(be,"generatedSpeed"),"getValue")).floatValue();
                    return ((Number)be.getClass().getMethod("getEnergyConsumptionRate",float.class).invoke(null,target)).doubleValue();
                }catch(ReflectiveOperationException e){return Double.NaN;}
            },"native_config");
        }
        if(is(be,"com.enderio.enderio.foundation.block.entity.PoweredMachineBlockEntity")) {
            Object mode=call(be,"energyIOMode");
            if(!Boolean.TRUE.equals(call(mode,"canInput")) || Boolean.TRUE.equals(call(mode,"canOutput")))return null;
            return fe("enderio:consumer",()->call(be,"getEnergyStorage"),3,
                ()->number(call(be,"getMaxEnergyUse")),"native_limit");
        }
        if(is(be,"aztech.modern_industrialization.machines.blockentities.ElectricCraftingMachineBlockEntity")) {
            Supplier<Object> energy=()->call(be,"getEnergyComponent");
            return new Adapter(PowerGridMeter.Kind.CONSUMER,"modern_industrialization:consumer",energy,
                ()->MainstreamPowerAdapters.miStored(energy.get(),"getEu"),
                ()->MainstreamPowerAdapters.miStored(energy.get(),"getCapacity"),MainstreamPowerAdapters::miRatio,()->Double.NaN)
                .consumer(3,()->{
                    Object crafter=call(be,"getCrafterComponent");
                    return Boolean.TRUE.equals(call(crafter,"hasActiveRecipe"))
                        ?number(call(crafter,"getCurrentRecipeEu"))*MainstreamPowerAdapters.miRatio():Double.NaN;
                },"native_recipe");
        }
        if(is(be,"com.buuz135.industrial.block.tile.IndustrialProcessingTile")
            ||is(be,"com.buuz135.industrial.block.tile.IndustrialWorkingTile")) {
            return fe("industrialforegoing:consumer",()->call(be,"getEnergyStorage"),3,
                ()->is(be,"com.buuz135.industrial.block.tile.IndustrialProcessingTile")?number(call(be,"getTickPower")):Double.NaN,
                "native_config");
        }
        if(is(be,"de.ellpeck.actuallyadditions.mod.tile.TileEntityBase")) {
            for(Direction side:Direction.values()) {
                IEnergyStorage storage=be.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,be.getBlockPos(),side);
                if(!is(storage,"de.ellpeck.actuallyadditions.mod.tile.CustomEnergyStorage") || !storage.canReceive() || storage.canExtract())continue;
                return fe("actuallyadditions:consumer",()->be.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,be.getBlockPos(),side),3,
                    ()->aaDemand(be),"native_config");
            }
        }
        return null;
    }
    private static double aaDemand(BlockEntity be) {
        // Two independent furnace lanes / one or two crusher lanes can work in the same tick.
        if(is(be,"de.ellpeck.actuallyadditions.mod.tile.TileEntityPoweredFurnace"))return number(field(be,"ENERGY_USE"))*2d;
        if(is(be,"de.ellpeck.actuallyadditions.mod.tile.TileEntityCrusher"))return number(field(be,"ENERGY_USE"))
            *(Boolean.TRUE.equals(field(be,"isDouble"))?2d:1d);
        return Double.NaN;
    }
    private static Adapter fe(String source,Supplier<Object> storage,int channel,DoubleSupplier demand,String basis) {
        return new Adapter(PowerGridMeter.Kind.CONSUMER,source,storage,
            ()->((IEnergyStorage)storage.get()).getEnergyStored(),()->((IEnergyStorage)storage.get()).getMaxEnergyStored(),
            ()->1,()->Double.NaN).consumer(channel,demand,basis);
    }
}
