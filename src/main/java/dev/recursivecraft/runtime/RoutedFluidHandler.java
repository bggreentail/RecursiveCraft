package dev.recursivecraft.runtime;

import java.util.List;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Combines real tanks and retains each port's native fill/drain restrictions. */
final class RoutedFluidHandler implements IFluidHandler {
    private final List<IFluidHandler> handlers;
    RoutedFluidHandler(List<IFluidHandler> handlers){this.handlers=List.copyOf(handlers);}
    private record Tank(IFluidHandler handler,int index) { }
    private Tank tank(int i){for(var h:handlers){if(i>=0&&i<h.getTanks())return new Tank(h,i);i-=h.getTanks();}throw new IndexOutOfBoundsException();}
    public int getTanks(){return handlers.stream().mapToInt(IFluidHandler::getTanks).sum();}
    public FluidStack getFluidInTank(int i){var t=tank(i);return t.handler.getFluidInTank(t.index);}
    public int getTankCapacity(int i){var t=tank(i);return t.handler.getTankCapacity(t.index);}
    public boolean isFluidValid(int i,FluidStack s){var t=tank(i);return t.handler.isFluidValid(t.index,s);}
    public int fill(FluidStack s,FluidAction action){int total=0;for(var h:handlers){if(total==s.getAmount())break;total+=h.fill(s.copyWithAmount(s.getAmount()-total),action);}return total;}
    public FluidStack drain(FluidStack s,FluidAction action){int total=0;for(var h:handlers){if(total==s.getAmount())break;var got=h.drain(s.copyWithAmount(s.getAmount()-total),action);if(!got.isEmpty()){if(!FluidStack.isSameFluidSameComponents(got,s))throw new IllegalStateException("native fluid handler drained another fluid");total+=got.getAmount();}}return total==0?FluidStack.EMPTY:s.copyWithAmount(total);}
    public FluidStack drain(int amount,FluidAction action){for(var h:handlers){var probe=h.drain(amount,FluidAction.SIMULATE);if(!probe.isEmpty())return drain(probe.copyWithAmount(amount),action);}return FluidStack.EMPTY;}
}
