package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import rearth.oritech.block.base.entity.*;
import rearth.oritech.block.entity.processing.*;
import rearth.oritech.init.recipes.*;

/** Optional native material slots, fluid containers, and formed core topology. */
final class OritechMachineAccess {
    static boolean loaded(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("oritech");}
    static boolean supports(ServerLevel l,BlockPos p){return loaded(l,p)&&Native.machine(l,p)!=null;}
    static BlockPos primary(ServerLevel l,BlockPos p){return loaded(l,p)?Native.primary(l,p):p;}
    static IItemHandler items(ServerLevel l,BlockPos p){return Native.items(l,p,false);}
    static IFluidHandler fluids(ServerLevel l,BlockPos p){return Native.fluids(l,p,false);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,dev.recursivecraft.planner.RecipeSpec<CraftResource> s,List<CraftResource> selected){return Native.canFeed(l,p,h,s,selected);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){return Native.reclaim(player,grid,l,p);}
    private static final class Native {
        static MachineBlockEntity machine(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof MachineBlockEntity m&&type(m)!=null?m:null;}
        static OritechRecipeType type(MachineBlockEntity m){
            if(m instanceof FoundryBlockEntity)return RecipeContent.FOUNDRY;
            if(m instanceof AssemblerBlockEntity)return RecipeContent.ASSEMBLER;
            if(m instanceof PulverizerBlockEntity)return RecipeContent.PULVERIZER;
            if(m instanceof FragmentForgeBlockEntity)return RecipeContent.GRINDER;
            if(m instanceof AtomicForgeBlockEntity)return RecipeContent.ATOMIC_FORGE;
            if(m instanceof CentrifugeBlockEntity c)return c.hasFluidAddon?RecipeContent.CENTRIFUGE_FLUID:RecipeContent.CENTRIFUGE;
            if(m instanceof RefineryBlockEntity&&!(m instanceof TaintedRefineryBlockEntity))return RecipeContent.REFINERY;
            if(m instanceof CoolerBlockEntity)return RecipeContent.COOLER;
            return null;
        }
        static BlockPos primary(ServerLevel l,BlockPos p){
            if(l.getBlockEntity(p) instanceof rearth.oritech.block.entity.MachineCoreEntity c&&c.isEnabled()){
                var target=c.getControllerPos();if(target!=null&&l.isLoaded(target)&&l.getBlockEntity(target) instanceof rearth.oritech.util.MultiblockMachineController controller
                        &&controller.getConnectedCores().contains(p))return target;
            }return p;
        }
        static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> holder,dev.recursivecraft.planner.RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            var m=machine(l,p);if(m==null||!m.isActive(m.getBlockState())||m.progress>0||!(holder.value() instanceof OritechRecipe r))return false;
            if(selected.size()!=spec.ingredients().size()||!spec.equals(dev.recursivecraft.minecraft.UnifiedRecipeIndex.specFor(holder,l.registryAccess(),spec.output())))return false;
            var stacks=new ArrayList<ItemStack>();for(int i=0;i<selected.size();i++){if(!spec.ingredients().get(i).alternatives().contains(selected.get(i)))return false;if(selected.get(i).kind()==CraftResource.Kind.ITEM)stacks.add(selected.get(i).itemStack(l.registryAccess()).copyWithCount((int)spec.ingredients().get(i).amount()));}
            var assignment=m.getSlotAssignments();for(int i=assignment.inputStart();i<assignment.inputStart()+assignment.inputCount();i++)if(!m.inventory.getItem(i).isEmpty())return false;
            var input=new rearth.oritech.util.SimpleCraftingInventory(stacks.toArray(ItemStack[]::new));
            var fluid=dev.architectury.fluid.FluidStack.empty();
            if(m instanceof CentrifugeBlockEntity c&&c.hasFluidAddon)fluid=c.fluidContainer.getInStack();
            if(m instanceof RefineryBlockEntity refinery)fluid=refinery.ownStorage.getInStack();
            if(m instanceof CoolerBlockEntity cooler)fluid=cooler.fluidStorage.getStack();
            for(int i=0;i<selected.size();i++)if(selected.get(i).kind()==CraftResource.Kind.FLUID){var chosen=net.minecraft.core.registries.BuiltInRegistries.FLUID.get(selected.get(i).id());if(!fluid.isEmpty()&&fluid.getFluid()!=chosen)return false;fluid=dev.architectury.fluid.FluidStack.create(chosen,Math.max(fluid.getAmount(),spec.ingredients().get(i).amount()));}
            Optional<RecipeHolder<OritechRecipe>> winner;var plannedFluid=fluid;
            if(m instanceof RefineryBlockEntity)winner=l.getRecipeManager().getRecipesFor(RecipeContent.REFINERY,input,l).stream().filter(h->CentrifugeBlockEntity.recipeInputMatchesTank(plannedFluid,h.value())).sorted(Comparator.comparingInt(h->-h.value().getInputs().size())).findFirst();
            else if(m instanceof CentrifugeBlockEntity c&&c.hasFluidAddon){winner=l.getRecipeManager().getRecipesFor(RecipeContent.CENTRIFUGE_FLUID,input,l).stream().filter(h->CentrifugeBlockEntity.recipeInputMatchesTank(plannedFluid,h.value())).findFirst();if(winner.isEmpty())winner=l.getRecipeManager().getRecipeFor(RecipeContent.CENTRIFUGE,input,l);}
            else if(m instanceof CoolerBlockEntity)winner=l.getRecipeManager().getRecipesFor(RecipeContent.COOLER,input,l).stream().filter(h->CentrifugeBlockEntity.recipeInputMatchesTank(plannedFluid,h.value())).findFirst();
            else{var cached=m.getCurrentRecipe();winner=cached!=null&&cached!=OritechRecipe.DUMMY&&cached.matches(input,l)?Optional.of(new RecipeHolder<>(cached.getOriType().getIdentifier(),cached)):l.getRecipeManager().getRecipeFor(type(m),input,l);}
            if(winner.isEmpty()||winner.get().value()!=r||!CentrifugeBlockEntity.recipeInputMatchesTank(plannedFluid,r))return false;
            if(r.getOriType()!=type(m)&&!(m instanceof CentrifugeBlockEntity c&&c.hasFluidAddon&&r.getOriType()==RecipeContent.CENTRIFUGE))return false;
            // The full tower has the recipe's declared yields. Shorter native towers alter
            // those yields and omit products, so they cannot execute this fixed-output plan.
            if(m instanceof RefineryBlockEntity refinery&&r.getFluidOutputs().size()>1&&refinery.getModuleCount()!=2)return false;
            var actual=new ArrayList<ItemStack>();m.getCraftingResults(r).forEach(s->actual.add(s.copy()));
            while(actual.size()<m.getSlotAssignments().outputCount())actual.add(ItemStack.EMPTY);
            if((m instanceof PulverizerBlockEntity||m instanceof FragmentForgeBlockEntity)&&actual.size()>1)PulverizerBlockEntity.combineSmallDusts(actual,l);
            if(spec.output().kind()==CraftResource.Kind.ITEM){long amount=actual.stream().filter(s->!s.isEmpty()&&spec.output().equals(CraftResource.item(s))).mapToLong(ItemStack::getCount).sum();if(amount<spec.outputCount())return false;}
            return true;
        }
        static IItemHandler items(ServerLevel l,BlockPos p,boolean recovery){return new MaterialSlots(machine(l,p),recovery);}
        static IFluidHandler fluids(ServerLevel l,BlockPos p,boolean recovery){
            var list=new ArrayList<IFluidHandler>();var m=machine(l,p);
            if(m instanceof CentrifugeBlockEntity c&&c.hasFluidAddon){
                list.add(slot(c.fluidContainer.getInputContainer(),true,recovery));list.add(slot(c.fluidContainer.getOutputContainer(),recovery,true));
            }
            if(m instanceof RefineryBlockEntity r){
                list.add(slot(r.ownStorage.getInputContainer(),true,recovery));
                for(int i=0;i<=r.getModuleCount();i++)list.add(slot(r.getOutputStorage(i),recovery,true));
            }
            if(m instanceof CoolerBlockEntity c){
                list.add(slot(c.fluidStorage,true,recovery));
            }
            return new RoutedFluidHandler(list);
        }
        static IFluidHandler slot(rearth.oritech.api.fluid.FluidApi.SingleSlotStorage s,boolean fill,boolean drain){return new FluidRole(new rearth.oritech.neoforge.NeoforgeFluidApiImpl.SingleSlotContainerStorageWrapper(s),fill,drain);}
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){
            var m=machine(l,p);var result=new LinkedHashMap<CraftResource,Long>();var a=m.getSlotAssignments();
            for(int i=a.inputStart();i<a.inputStart()+a.inputCount();i++){var s=m.inventory.getItem(i);if(!s.isEmpty())result.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}
            var f=fluids(l,p,false);for(int i=0;i<f.getTanks();i++){var s=f.getFluidInTank(i);if(!s.isEmpty()&&f.isFluidValid(i,s))result.merge(CraftResource.fluid(s.getFluid()),(long)s.getAmount(),Long::sum);}
            return result;
        }
        static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){
            var m=machine(l,p);if(m==null||m.progress>0)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
            var items=MachineAccess.reclaimHandler(player,grid,items(l,p,true),s->player.getInventory().placeItemBackInInventory(s));
            if(!items.complete())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",items.returned());
            // Reuse the normal simulated-AE recovery path with native input extraction enabled.
            var fluid=CapabilityMachineAccess.reclaimFluidHandler(player,grid,fluids(l,p,true));
            boolean clear=inputs(l,p).isEmpty();return new MachineExecutor.ReclaimResult(fluid.complete()&&clear,fluid.complete()&&clear?"":"order.recursivecraft.machine_materials_blocked",items.returned()+fluid.returned());
        }
    }
    private static final class MaterialSlots implements IItemHandler {
        final MachineBlockEntity m;final boolean recovery;
        MaterialSlots(MachineBlockEntity m,boolean recovery){this.m=m;this.recovery=recovery;}
        public int getSlots(){var a=m.getSlotAssignments();return a.inputCount()+a.outputCount();}
        private int raw(int s){var a=m.getSlotAssignments();return s<a.inputCount()?a.inputStart()+s:a.outputStart()+s-a.inputCount();}
        public ItemStack getStackInSlot(int s){return m.inventory.getItem(raw(s));}
        public ItemStack insertItem(int s,ItemStack stack,boolean sim){if(s>=m.getSlotAssignments().inputCount())return stack;int accepted=m.inventory.insertToSlot(stack,raw(s),sim);return stack.copyWithCount(stack.getCount()-accepted);}
        public ItemStack extractItem(int s,int amount,boolean sim){if(!recovery&&s<m.getSlotAssignments().inputCount())return ItemStack.EMPTY;var held=getStackInSlot(s);return sim?held.copyWithCount(Math.min(amount,held.getCount())):m.inventory.removeItem(raw(s),amount);}
        public int getSlotLimit(int s){return m.inventory.getSlotLimit(raw(s));}
        public boolean isItemValid(int s,ItemStack stack){return s<m.getSlotAssignments().inputCount();}
    }
    private record FluidRole(IFluidHandler raw,boolean insert,boolean extract) implements IFluidHandler {
        public int getTanks(){return raw.getTanks();}public net.neoforged.neoforge.fluids.FluidStack getFluidInTank(int i){return raw.getFluidInTank(i);}
        public int getTankCapacity(int i){return raw.getTankCapacity(i);}public boolean isFluidValid(int i,net.neoforged.neoforge.fluids.FluidStack s){return insert&&raw.isFluidValid(i,s);}
        public int fill(net.neoforged.neoforge.fluids.FluidStack s,FluidAction a){return insert?raw.fill(s,a):0;}
        public net.neoforged.neoforge.fluids.FluidStack drain(net.neoforged.neoforge.fluids.FluidStack s,FluidAction a){return extract?raw.drain(s,a):net.neoforged.neoforge.fluids.FluidStack.EMPTY;}
        public net.neoforged.neoforge.fluids.FluidStack drain(int amount,FluidAction a){return extract?raw.drain(amount,a):net.neoforged.neoforge.fluids.FluidStack.EMPTY;}
    }
}
