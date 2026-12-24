package dev.recursivecraft.runtime;

import mekanism.api.AutomationType;
import mekanism.api.energy.IEnergyContainer;
import mekanism.common.util.UnitDisplayUtils.EnergyUnit;
import net.minecraft.world.level.block.entity.BlockEntity;
import java.util.function.Predicate;

/** Mek's native units and explicit generator hierarchy; no FE adapter wrapping. */
final class MekanismPowerAdapter {
    static GeneratorOutputAdapters.Adapter inspect(BlockEntity be) {
        if(GeneratorOutputAdapters.is(be,"mekanism.generators.common.tile.turbine.TileEntityTurbineCasing")
            || GeneratorOutputAdapters.is(be,"mekanism.generators.common.tile.fusion.TileEntityFusionReactorBlock")) {
            java.util.function.Supplier<Object> energy=()->{
                Object data=GeneratorOutputAdapters.call(be,"getMultiblock");
                return Boolean.TRUE.equals(GeneratorOutputAdapters.call(data,"isFormed"))
                    ?GeneratorOutputAdapters.field(data,"energyContainer"):null;
            };
            return new GeneratorOutputAdapters.Adapter(PowerGridMeter.Kind.GENERATOR,"mekanism:multiblock",energy,
                ()->energy.get() instanceof IEnergyContainer c?EnergyUnit.FORGE_ENERGY.convertToAsLong(c.getEnergy()):-1,
                ()->energy.get() instanceof IEnergyContainer c?EnergyUnit.FORGE_ENERGY.convertToAsLong(c.getMaxEnergy()):-1,
                ()->EnergyUnit.FORGE_ENERGY.convertToDouble(1),()->Double.NaN,true);
        }
        boolean generator=GeneratorOutputAdapters.is(be,"mekanism.generators.common.tile.TileEntityGenerator");
        if(!generator && !GeneratorOutputAdapters.is(be,"mekanism.common.tile.base.TileEntityMekanism"))return null;
        Object value;
        try{value=GeneratorOutputAdapters.call(be,"getEnergyContainer");}catch(RuntimeException e){return null;}
        if(!(value instanceof IEnergyContainer container))return null;
        if(!generator && !inputOnly(container))return null;
        var adapter=new GeneratorOutputAdapters.Adapter(generator?PowerGridMeter.Kind.GENERATOR:PowerGridMeter.Kind.CONSUMER,
            "mekanism:native",()->GeneratorOutputAdapters.call(be,"getEnergyContainer"),
            ()->EnergyUnit.FORGE_ENERGY.convertToAsLong(((IEnergyContainer)GeneratorOutputAdapters.call(be,"getEnergyContainer")).getEnergy()),
            ()->EnergyUnit.FORGE_ENERGY.convertToAsLong(((IEnergyContainer)GeneratorOutputAdapters.call(be,"getEnergyContainer")).getMaxEnergy()),
            ()->EnergyUnit.FORGE_ENERGY.convertToDouble(1),()->Double.NaN);
        return generator?adapter:adapter.consumer(3,()->{
            Object energy=GeneratorOutputAdapters.call(be,"getEnergyContainer");
            if(!GeneratorOutputAdapters.is(energy,"mekanism.common.capabilities.energy.MachineEnergyContainer"))return Double.NaN;
            double cost=GeneratorOutputAdapters.number(GeneratorOutputAdapters.call(energy,"getEnergyPerTick"));
            if(GeneratorOutputAdapters.is(be,"mekanism.common.tile.factory.TileEntityFactory"))
                cost*=GeneratorOutputAdapters.number(GeneratorOutputAdapters.field(GeneratorOutputAdapters.field(be,"tier"),"processes"));
            return cost*EnergyUnit.FORGE_ENERGY.convertToDouble(1);
        },"native_config");
    }
    @SuppressWarnings("unchecked") private static boolean inputOnly(IEnergyContainer container) {
        try {
            var cls=Class.forName("mekanism.common.capabilities.energy.BasicEnergyContainer");
            var in=cls.getDeclaredField("canInsert");var out=cls.getDeclaredField("canExtract");
            in.setAccessible(true);out.setAccessible(true);
            return ((Predicate<AutomationType>)in.get(container)).test(AutomationType.EXTERNAL)
                && !((Predicate<AutomationType>)out.get(container)).test(AutomationType.EXTERNAL);
        }catch(ReflectiveOperationException|RuntimeException e){return false;}
    }
}
