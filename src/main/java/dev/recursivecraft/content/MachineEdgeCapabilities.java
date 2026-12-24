package dev.recursivecraft.content;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Cached edge handles resolve the live controller on every call, including after chunk reloads. */
final class MachineEdgeCapabilities {
    private static boolean valid(Level l,BlockPos part,BlockPos core) {
        return l.hasChunkAt(core) && l.getBlockState(part).getBlock() instanceof MachinePartBlock
                && MachinePartBlock.controller(part,l.getBlockState(part)).equals(core)
                && l.getBlockState(core).getBlock() instanceof LargeMachineBlock;
    }
    static IEnergyStorage energy(Level l,BlockPos p,BlockState state,Direction side) {
        BlockPos part=p.immutable(),core=MachinePartBlock.controller(p,state);
        if(!valid(l,part,core) || l.getCapability(Capabilities.EnergyStorage.BLOCK,core,side)==null)return null;
        return new IEnergyStorage() {
            private IEnergyStorage target(){return valid(l,part,core)?l.getCapability(Capabilities.EnergyStorage.BLOCK,core,side):null;}
            public int receiveEnergy(int amount,boolean simulate){var t=target();return t==null?0:t.receiveEnergy(amount,simulate);}
            public int extractEnergy(int amount,boolean simulate){var t=target();return t==null?0:t.extractEnergy(amount,simulate);}
            public int getEnergyStored(){var t=target();return t==null?0:t.getEnergyStored();}
            public int getMaxEnergyStored(){var t=target();return t==null?0:t.getMaxEnergyStored();}
            public boolean canExtract(){var t=target();return t!=null && t.canExtract();}
            public boolean canReceive(){var t=target();return t!=null && t.canReceive();}
        };
    }
    static IFluidHandler fluid(Level l,BlockPos p,BlockState state,Direction side) {
        BlockPos part=p.immutable(),core=MachinePartBlock.controller(p,state);
        if(!valid(l,part,core) || l.getCapability(Capabilities.FluidHandler.BLOCK,core,side)==null)return null;
        return new IFluidHandler() {
            private IFluidHandler target(){return valid(l,part,core)?l.getCapability(Capabilities.FluidHandler.BLOCK,core,side):null;}
            public int getTanks(){var t=target();return t==null?0:t.getTanks();}
            public FluidStack getFluidInTank(int tank){var t=target();return t==null?FluidStack.EMPTY:t.getFluidInTank(tank);}
            public int getTankCapacity(int tank){var t=target();return t==null?0:t.getTankCapacity(tank);}
            public boolean isFluidValid(int tank,FluidStack stack){var t=target();return t!=null && t.isFluidValid(tank,stack);}
            public int fill(FluidStack stack,FluidAction action){var t=target();return t==null?0:t.fill(stack,action);}
            public FluidStack drain(FluidStack stack,FluidAction action){var t=target();return t==null?FluidStack.EMPTY:t.drain(stack,action);}
            public FluidStack drain(int amount,FluidAction action){var t=target();return t==null?FluidStack.EMPTY:t.drain(amount,action);}
        };
    }
}
