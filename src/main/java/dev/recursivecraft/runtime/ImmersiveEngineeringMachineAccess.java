package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.*;
import blusunrize.immersiveengineering.api.multiblocks.blocks.logic.IMultiblockBE;
import blusunrize.immersiveengineering.api.multiblocks.blocks.util.RelativeBlockFace;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.*;
import blusunrize.immersiveengineering.common.blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic;

/** Native formed topology and material-only player inventories. Optional types load lazily. */
final class ImmersiveEngineeringMachineAccess {
    static boolean loaded(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("immersiveengineering");}
    static boolean supports(ServerLevel l,BlockPos p){return loaded(l,p)&&Native.context(l,p)!=null;}
    static BlockPos primary(ServerLevel l,BlockPos p){return loaded(l,p)?Native.primary(l,p):p;}
    static IItemHandler items(ServerLevel l,BlockPos p){return Native.items(l,p);}
    static IFluidHandler fluids(ServerLevel l,BlockPos p){return Native.fluids(l,p);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> selected){return Native.canFeed(l,p,h,selected);}
    static boolean arc(ServerLevel l,BlockPos p){return supports(l,p)&&Native.arc(l,p);}
    static MachineExecutor.FeedResult feedArc(ServerPlayer player,IGrid grid,dev.recursivecraft.data.MachineBinding binding,RecipeHolder<?> holder,
            dev.recursivecraft.planner.RecipeSpec<CraftResource> spec,List<CraftResource> selected){return Native.feedArc(player,grid,binding,holder,spec,selected);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){return Native.reclaim(player,grid,l,p);}
    private static final class Native {
        static boolean arc(ServerLevel l,BlockPos p){return context(l,p).getState() instanceof ArcFurnaceLogic.State;}
        private record Port(BlockPos position,Direction side,String kind) { }
        private static final Map<IMultiblockContext<?>,List<Port>> PORTS=new WeakHashMap<>();
        static IMultiblockContext<?> context(ServerLevel l,BlockPos p){
            if(!(l.getBlockEntity(p) instanceof IMultiblockBE<?> be))return null;
            var ctx=be.getHelper().getContext();return ctx!=null&&ctx.isValid().getAsBoolean()?ctx:null;
        }
        static BlockPos primary(ServerLevel l,BlockPos p){
            var ctx=context(l,p);if(ctx==null)return p;var be=(IMultiblockBE<?>)l.getBlockEntity(p);
            return ctx.getLevel().toAbsolute(be.getHelper().getMultiblock().masterPosInMB());
        }
        static List<Port> ports(ServerLevel l,BlockPos p){
            var ctx=context(l,p);if(ctx==null)return List.of();
            return PORTS.computeIfAbsent(ctx,ignored->{
                var result=new ArrayList<Port>();var seenItems=Collections.newSetFromMap(new IdentityHashMap<IItemHandler,Boolean>());
                var seenFluids=Collections.newSetFromMap(new IdentityHashMap<IFluidHandler,Boolean>());
                var registration=((IMultiblockBE<?>)l.getBlockEntity(p)).getHelper().getMultiblock();
                var parts=new ArrayList<>(registration.getStructure().apply(l));parts.sort(Comparator.comparing(i->i.pos()));
                for(var info:parts){var absolute=ctx.getLevel().toAbsolute(info.pos());
                    if(!l.isLoaded(absolute)||!(l.getBlockEntity(absolute) instanceof IMultiblockBE<?> member)||member.getHelper().getState()!=ctx.getState())continue;
                    for(int side=-1;side<6;side++){
                        Direction d=side<0?null:Direction.from3DDataValue(side);
                        var item=l.getCapability(Capabilities.ItemHandler.BLOCK,absolute,d);if(item!=null&&seenItems.add(item))result.add(new Port(absolute,d,"item"));
                        var fluid=l.getCapability(Capabilities.FluidHandler.BLOCK,absolute,d);if(fluid!=null&&seenFluids.add(fluid))result.add(new Port(absolute,d,"fluid"));
                    }
                }return List.copyOf(result);
            });
        }
        static IItemHandler items(ServerLevel l,BlockPos p){
            var ctx=context(l,p);if(ctx==null)return new RoutedItemHandler(List.of());var state=ctx.getState();
            if(state instanceof AlloySmelterLogic.State a)return new MaterialSlots(a.getInventory(),new int[]{0,1,3},Set.of(0,1));
            if(state instanceof BlastFurnaceLogic.State b)return new MaterialSlots(b.getInventory(),new int[]{0,2,3},Set.of(0));
            if(state instanceof CokeOvenLogic.State c)return new MaterialSlots(c.getInventory(),new int[]{0,1},Set.of(0));
            if(state instanceof ArcFurnaceLogic.State a)return new MaterialSlots(a.getInventory(),java.util.stream.IntStream.range(0,23).toArray(),java.util.stream.IntStream.range(0,16).boxed().collect(java.util.stream.Collectors.toSet()));
            var list=new ArrayList<IItemHandler>();
            for(var port:ports(l,p))if(port.kind.equals("item")&&l.isLoaded(port.position)){
                var h=l.getCapability(Capabilities.ItemHandler.BLOCK,port.position,port.side);if(h!=null)list.add(h);
            }
            if(state instanceof RefineryLogic.State r)list.add(new MaterialSlots(r.inventory,new int[]{0},Set.of(0)));
            var out=externalOutput(l,ctx);if(out!=null)list.add(new OutputOnly(out));
            return new RoutedItemHandler(list);
        }
        static IItemHandler externalOutput(ServerLevel l,IMultiblockContext<?> ctx){
            BlockPos relative;RelativeBlockFace side;
            if(ctx.getState() instanceof MetalPressLogic.State){relative=new BlockPos(3,1,0);side=RelativeBlockFace.RIGHT;}
            else if(ctx.getState() instanceof CrusherLogic.State){relative=new BlockPos(2,0,3);side=RelativeBlockFace.FRONT;}
            else if(ctx.getState() instanceof AutoWorkbenchLogic.State){relative=new BlockPos(3,1,1);side=RelativeBlockFace.RIGHT;}
            else return null;
            var absolute=ctx.getLevel().toAbsolute(relative);var d=ctx.getLevel().toAbsolute(side);
            // The declared native output destination only; never a nearby-inventory search.
            return l.isLoaded(absolute)?l.getCapability(Capabilities.ItemHandler.BLOCK,absolute,d.getOpposite()):null;
        }
        static IFluidHandler fluids(ServerLevel l,BlockPos p){
            var list=new ArrayList<IFluidHandler>();for(var port:ports(l,p))if(port.kind.equals("fluid")&&l.isLoaded(port.position)){
                var h=l.getCapability(Capabilities.FluidHandler.BLOCK,port.position,port.side);if(h!=null)list.add(h);
            }return new RoutedFluidHandler(list);
        }
        static boolean queue(IMultiblockContext<?> ctx,ServerLevel l){
            var nbt=new net.minecraft.nbt.CompoundTag();((blusunrize.immersiveengineering.api.multiblocks.blocks.logic.IMultiblockState)ctx.getState()).writeSaveNBT(nbt,l.registryAccess());
            return (nbt.get("processor") instanceof net.minecraft.nbt.ListTag list&&!list.isEmpty())
                    ||nbt.getInt("processMax")>0||nbt.getCompound("furnace").getInt("processMax")>0;
        }
        static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> holder,List<CraftResource> selected){
            var ctx=context(l,p);if(ctx==null||queue(ctx,l))return false;
            if(holder.value() instanceof blusunrize.immersiveengineering.api.crafting.AlloyRecipe a){
                if(selected.size()!=2||blusunrize.immersiveengineering.api.crafting.AlloyRecipe.findRecipe(l,selected.get(0).itemStack(l.registryAccess()).copyWithCount(a.input0.getCount()),selected.get(1).itemStack(l.registryAccess()).copyWithCount(a.input1.getCount()),null)!=a)return false;
            }
            if(holder.value() instanceof blusunrize.immersiveengineering.api.crafting.CrusherRecipe){
                if(selected.size()!=1)return false;var winner=blusunrize.immersiveengineering.api.crafting.CrusherRecipe.findRecipe(l,selected.getFirst().itemStack(l.registryAccess()));
                if(winner==null||winner.value()!=holder.value())return false;
            }
            if(ctx.getState() instanceof AutoWorkbenchLogic.State a){
                var recipes=AutoWorkbenchLogic.getAvailableRecipes(l,a);
                return a.selectedRecipe>=0&&a.selectedRecipe<recipes.size()&&recipes.get(a.selectedRecipe).id().equals(holder.id())&&externalOutput(l,ctx)!=null;
            }
            if(ctx.getState() instanceof MetalPressLogic.State s){
                if(!(holder.value() instanceof blusunrize.immersiveengineering.api.crafting.MetalPressRecipe r)
                        ||!s.mold.is(r.mold)||selected.size()!=1||externalOutput(l,ctx)==null)return false;
                var winner=blusunrize.immersiveengineering.api.crafting.MetalPressRecipe.findRecipe(s.mold,
                        selected.getFirst().itemStack(l.registryAccess()).copyWithCount(r.input.getCount()),l);
                return winner!=null&&winner.value()==r;
            }
            if(ctx.getState() instanceof CrusherLogic.State)return externalOutput(l,ctx)!=null;
            return true;
        }
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){
            var ctx=context(l,p);var result=new LinkedHashMap<CraftResource,Long>();if(ctx==null)return result;
            var h=items(l,p);
            for(int i=0;i<h.getSlots();i++){var s=h.getStackInSlot(i);if(!s.isEmpty()&&h.isItemValid(i,s))add(result,s);}
            if(ctx.getState() instanceof RefineryLogic.State r){addFluid(result,r.tanks.leftInput().getFluid());addFluid(result,r.tanks.rightInput().getFluid());}
            else {
                // Retain only tanks which still accept the visible fluid, never output-only tanks.
                var f=fluids(l,p);for(int i=0;i<f.getTanks();i++){var s=f.getFluidInTank(i);if(!s.isEmpty()&&f.isFluidValid(i,s))addFluid(result,s);}
            }
            return result;
        }
        static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){
            var ctx=context(l,p);if(ctx==null||queue(ctx,l))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
            var state=ctx.getState();IItemHandler recovery=items(l,p);
            if(state instanceof AlloySmelterLogic.State a)recovery=new MaterialSlots(a.getInventory(),new int[]{0,1,3},Set.of(),true);
            if(state instanceof BlastFurnaceLogic.State b)recovery=new MaterialSlots(b.getInventory(),new int[]{0,2,3},Set.of(),true);
            if(state instanceof CokeOvenLogic.State c)recovery=new MaterialSlots(c.getInventory(),new int[]{0,1},Set.of(),true);
            if(state instanceof ArcFurnaceLogic.State a)recovery=new MaterialSlots(a.getInventory(),java.util.stream.IntStream.range(0,23).toArray(),Set.of(),true);
            if(state instanceof AutoWorkbenchLogic.State a)recovery=new MaterialSlots(a.getInventory(),java.util.stream.IntStream.range(1,17).toArray(),Set.of(),true);
            if(state instanceof RefineryLogic.State)recovery=new RoutedItemHandler(List.of());
            var items=MachineAccess.reclaimHandler(player,grid,recovery,s->player.getInventory().placeItemBackInInventory(s));
            var fluids=CapabilityMachineAccess.reclaimFluids(player,grid,l,p);
            boolean clear=inputs(l,p).isEmpty();
            if(state instanceof RefineryLogic.State r)clear=r.tanks.leftInput().isEmpty()&&r.tanks.rightInput().isEmpty(); // installed catalyst stays
            return new MachineExecutor.ReclaimResult(items.complete()&&fluids.complete()&&clear,items.complete()&&fluids.complete()&&clear?"":"order.recursivecraft.machine_materials_blocked",items.returned()+fluids.returned());
        }
        static MachineExecutor.FeedResult feedArc(ServerPlayer player,IGrid grid,dev.recursivecraft.data.MachineBinding binding,RecipeHolder<?> holder,
                dev.recursivecraft.planner.RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            var l=player.server.getLevel(binding.dimension());var ctx=context(l,binding.position());
            if(!(holder.value() instanceof blusunrize.immersiveengineering.api.crafting.ArcFurnaceRecipe r)||spec==null||selected.size()!=1+r.additives.size())return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            var state=(ArcFurnaceLogic.State)ctx.getState();
            if(!inputs(l,binding.position()).isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            var totals=new LinkedHashMap<CraftResource,Long>();var transfers=new ArrayList<MachineSupplyBatch.Transfer>();var reserved=new HashSet<Integer>();
            for(int i=0;i<selected.size();i++){
                var ingredient=i==0?r.input:r.additives.get(i-1);var resource=selected.get(i);var stack=resource.itemStack(l.registryAccess());
                if(resource.kind()!=CraftResource.Kind.ITEM||!ingredient.testIgnoringSize(stack))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                int assigned=-1,first=i==0?0:12,end=i==0?12:16;
                for(int s=first;s<end;s++)if(!reserved.contains(s)&&state.inventory.getStackInSlot(s).isEmpty()
                        &&state.inventory.insertItem(s,stack.copyWithCount(ingredient.getCount()),true).isEmpty()){assigned=s;break;}
                if(assigned<0)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_item_input_full");
                reserved.add(assigned);totals.merge(resource,(long)ingredient.getCount(),Math::addExact);
                transfers.add(new MachineSupplyBatch.Transfer(resource,"ie:materials",assigned,23,ingredient.getCount()));
            }
            for(var e:totals.entrySet())if(MachineInputResources.available(grid,e.getKey(),e.getValue(),player)<e.getValue())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            return MachineSupplyBatch.acquire(player,grid,binding,spec.id(),transfers,Map.of(),spec.outputCount(),0,1);
        }
        static void add(Map<CraftResource,Long> m,ItemStack s){if(!s.isEmpty())m.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}
        static void addFluid(Map<CraftResource,Long> m,net.neoforged.neoforge.fluids.FluidStack s){if(!s.isEmpty())m.merge(CraftResource.fluid(s.getFluid()),(long)s.getAmount(),Long::sum);}
    }
    private static final class MaterialSlots implements IItemHandler {
        final IItemHandler raw;final int[] slots;final Set<Integer> inputs;final boolean recovery;
        MaterialSlots(IItemHandler h,int[] slots,Set<Integer> inputs){this(h,slots,inputs,false);}
        MaterialSlots(IItemHandler h,int[] slots,Set<Integer> inputs,boolean recovery){raw=h;this.slots=slots;this.inputs=inputs;this.recovery=recovery;}
        public int getSlots(){return slots.length;}
        public ItemStack getStackInSlot(int s){return raw.getStackInSlot(slots[s]);}
        public ItemStack insertItem(int s,ItemStack stack,boolean sim){return inputs.contains(slots[s])?raw.insertItem(slots[s],stack,sim):stack;}
        public ItemStack extractItem(int s,int amount,boolean sim){return recovery||!inputs.contains(slots[s])?raw.extractItem(slots[s],amount,sim):ItemStack.EMPTY;}
        public int getSlotLimit(int s){return raw.getSlotLimit(slots[s]);}
        public boolean isItemValid(int s,ItemStack stack){return inputs.contains(slots[s])&&raw.isItemValid(slots[s],stack);}
    }
    private static final class OutputOnly implements IItemHandler {
        final IItemHandler raw;OutputOnly(IItemHandler raw){this.raw=raw;}
        public int getSlots(){return raw.getSlots();}public ItemStack getStackInSlot(int s){return raw.getStackInSlot(s);}
        public ItemStack insertItem(int s,ItemStack stack,boolean sim){return stack;}
        public ItemStack extractItem(int s,int n,boolean sim){return raw.extractItem(s,n,sim);}
        public int getSlotLimit(int s){return raw.getSlotLimit(s);}public boolean isItemValid(int s,ItemStack stack){return false;}
    }
}
