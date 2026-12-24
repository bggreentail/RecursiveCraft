package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.capabilities.Capabilities;
import me.desht.pneumaticcraft.common.block.entity.processing.*;

/** Optional topology adapter. All transfers keep the native door and robot behavior. */
final class PneumaticCraftMachineAccess {
    static boolean loaded(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("pneumaticcraft");}
    static boolean routed(ServerLevel l,BlockPos p){return loaded(l,p)&&Native.routed(l,p);}
    static boolean pressure(ServerLevel l,BlockPos p){return loaded(l,p)&&Native.valve(l,p)!=null;}
    static BlockPos primary(ServerLevel l,BlockPos p){return loaded(l,p)?Native.primary(l,p):p;}
    static List<MachineAccess.HandlerView> views(ServerLevel l,BlockPos p){
        var ports=Native.views(l,p);if(ports.isEmpty())return List.of();
        String address="pnc:all/"+ports.stream().map(MachineAccess.HandlerView::address).collect(java.util.stream.Collectors.joining(";"));
        return List.of(new MachineAccess.HandlerView(address,new RoutedItemHandler(ports.stream().map(MachineAccess.HandlerView::handler).toList())));
    }
    static IItemHandler handler(ServerLevel l,BlockPos p,String a){return !routed(l,p)?null:views(l,p).stream().filter(v->v.address().equals(a)).map(MachineAccess.HandlerView::handler).findFirst().orElse(null);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static boolean busy(ServerLevel l,BlockPos p){return routed(l,p)&&Native.busy(l,p);}
    static boolean refinery(ServerLevel l,BlockPos p){return loaded(l,p)&&Native.refinery(l,p)!=null;}
    static net.neoforged.neoforge.fluids.capability.IFluidHandler fluids(ServerLevel l,BlockPos p){return Native.fluids(l,p);}
    static long deliver(ServerLevel l,BlockPos p,CraftResource r,long amount){return pressure(l,p)?Native.deliver(l,p,r.itemStack(l.registryAccess()),amount):0;}
    static MachineExecutor.FeedResult feedPressure(net.minecraft.server.level.ServerPlayer player,appeng.api.networking.IGrid grid,
            dev.recursivecraft.data.MachineBinding binding,dev.recursivecraft.planner.RecipeSpec<CraftResource> spec,List<CraftResource> preferred) {
        var level=player.server.getLevel(binding.dimension());
        if(!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock()).equals(binding.blockId()))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if(busy(level,binding.position())||!inputs(level,binding.position()).isEmpty())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        if(Native.views(level,binding.position()).stream().noneMatch(v->v.handler() instanceof Role r&&r.input))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_item_input_full");
        var amounts=new LinkedHashMap<CraftResource,Long>();
        for(int i=0;i<spec.ingredients().size();i++) {
            var in=spec.ingredients().get(i);var selected=i<preferred.size()?preferred.get(i):in.alternatives().getFirst();
            if(selected.kind()!=CraftResource.Kind.ITEM||!in.alternatives().contains(selected))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            amounts.merge(selected,in.amount(),Math::addExact);
        }
        for(var e:amounts.entrySet())if(MachineInputResources.available(grid,e.getKey(),e.getValue(),player)<e.getValue())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        var transfers=new ArrayList<MachineSupplyBatch.Transfer>();
        amounts.forEach((k,n)->transfers.add(new MachineSupplyBatch.Transfer(k,"pnc:chamber",-1,-1,n)));
        return MachineSupplyBatch.acquire(player,grid,binding,spec.id(),transfers,Map.of(),spec.outputCount(),0,1);
    }
    private static final class Native {
        static PressureChamberValveBlockEntity valve(ServerLevel l,BlockPos p) {
            var be=l.getBlockEntity(p);
            if(be instanceof PressureChamberWallBlockEntity w)return w.getPrimaryValve();
            if(be instanceof PressureChamberValveBlockEntity v) {
                if(v.multiBlockSize>0)return v;
                if(v.accessoryValves!=null)return v.accessoryValves.stream().filter(a->a.multiBlockSize>0&&l.getBlockEntity(a.getBlockPos())==a).findFirst().orElse(null);
            }
            return null;
        }
        static BlockPos primary(ServerLevel l,BlockPos p){var v=valve(l,p);return v==null?p:v.getBlockPos();}
        static RefineryControllerBlockEntity refinery(ServerLevel l,BlockPos p){var b=l.getBlockEntity(p);return b instanceof RefineryControllerBlockEntity c?c:b instanceof RefineryOutputBlockEntity o?o.getRefineryController().orElse(null):null;}
        static net.neoforged.neoforge.fluids.capability.IFluidHandler fluids(ServerLevel l,BlockPos p){
            var c=refinery(l,p);var handlers=new ArrayList<net.neoforged.neoforge.fluids.capability.IFluidHandler>();
            handlers.add(c.getFluidHandler(null));var out=c.findAdjacentOutput();
            for(int i=0;i<4&&out!=null;i++) {
                if(out.getRefineryController().orElse(null)!=c)break;
                handlers.add(out.getFluidHandler(null));var next=out.getBlockPos().above();
                out=l.isLoaded(next)&&l.getBlockEntity(next) instanceof RefineryOutputBlockEntity o?o:null;
            }
            return new RoutedFluidHandler(handlers);
        }
        static boolean routed(ServerLevel l,BlockPos p){return valve(l,p)!=null||l.getBlockEntity(p) instanceof AssemblyControllerBlockEntity;}
        static List<PressureChamberInterfaceBlockEntity> ports(ServerLevel l,PressureChamberValveBlockEntity v) {
            if(v.multiBlockSize<3||v.multiBlockSize>5)return List.of();
            var result=new ArrayList<PressureChamberInterfaceBlockEntity>();
            for(var p:BlockPos.betweenClosed(v.multiBlockX,v.multiBlockY,v.multiBlockZ,v.multiBlockX+v.multiBlockSize-1,v.multiBlockY+v.multiBlockSize-1,v.multiBlockZ+v.multiBlockSize-1))
                if(l.isLoaded(p)&&l.getBlockEntity(p) instanceof PressureChamberInterfaceBlockEntity i&&i.getPrimaryValve()==v)result.add(i);
            result.sort(Comparator.comparing(i->i.getBlockPos()));return result;
        }
        static List<MachineAccess.HandlerView> views(ServerLevel l,BlockPos p) {
            var v=valve(l,p);var result=new ArrayList<MachineAccess.HandlerView>();
            if(v!=null) {
                for(var i:ports(l,v))if(i.interfaceMode!=PressureChamberInterfaceBlockEntity.InterfaceDirection.NONE)
                    result.add(new MachineAccess.HandlerView("pnc:port/"+i.getBlockPos().asLong(),new Role(i.getItemHandler(null),i.interfaceMode==PressureChamberInterfaceBlockEntity.InterfaceDirection.IMPORT)));
            } else if(l.getBlockEntity(p) instanceof AssemblyControllerBlockEntity c) {
                var seen=new HashSet<BlockPos>();
                for(var m:c.findMachines(20))if(m instanceof AssemblyIOUnitBlockEntity io) {
                    // These eight locations and UP are the native IO unit's inventory search contract.
                    for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)if(x!=0||z!=0) {
                        var q=io.getBlockPos().offset(x,0,z);
                        if(!l.isLoaded(q)||l.getBlockEntity(q) instanceof IAssemblyMachine)continue;
                        var h=l.getCapability(Capabilities.ItemHandler.BLOCK,q,Direction.UP);
                        if(h!=null&&seen.add(q))result.add(new MachineAccess.HandlerView("pnc:line/"+q.asLong()+"/"+io.isImportUnit(),new Role(h,io.isImportUnit())));
                    }
                }
                result.sort(Comparator.comparing(MachineAccess.HandlerView::address));
            }
            // One composite lets the planner jointly use all real input ports, with stable sorted addresses.
            return result;
        }
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p) {
            var result=new LinkedHashMap<CraftResource,Long>();
            var v=valve(l,p);
            if(v!=null) {
                // Read-only native serialization: never deserialize into the live valve or alter NBT.
                var nbt=v.saveWithoutMetadata(l.registryAccess());
                var h=new ItemStackHandler();h.deserializeNBT(l.registryAccess(),nbt.getCompound("itemsInChamber"));
                for(int s=0;s<h.getSlots();s++)add(result,h.getStackInSlot(s));
            }
            for(var view:views(l,p))if(view.handler() instanceof Role r&&r.input)
                for(int s=0;s<r.getSlots();s++)add(result,r.getStackInSlot(s));
            return result;
        }
        static boolean busy(ServerLevel l,BlockPos p) {
            var v=valve(l,p);
            if(v!=null) {
                var nbt=v.saveWithoutMetadata(l.registryAccess());
                if(!nbt.contains("itemsInChamber")||!nbt.contains("craftedItems"))return true;
                for(String key:List.of("itemsInChamber","craftedItems")) {
                    var h=new ItemStackHandler();h.deserializeNBT(l.registryAccess(),nbt.getCompound(key));
                    for(int s=0;s<h.getSlots();s++)if(!h.getStackInSlot(s).isEmpty())return true;
                }
            } else if(l.getBlockEntity(p) instanceof AssemblyControllerBlockEntity c) {
                if(!c.isIdle())return true;
                for(var m:c.findMachines(20))if(m instanceof AssemblyIOUnitBlockEntity io&&!io.getItemHandler(null).getStackInSlot(0).isEmpty()
                        ||m instanceof AssemblyPlatformBlockEntity platform&&!platform.getHeldStack().isEmpty())return true;
            }
            return false;
        }
        static long deliver(ServerLevel l,BlockPos p,ItemStack stack,long amount) {
            long moved=0;var v=valve(l,p);if(v==null)return 0;
            for(var port:ports(l,v))if(port.interfaceMode==PressureChamberInterfaceBlockEntity.InterfaceDirection.IMPORT) {
                var h=port.getItemHandler(null);int request=(int)Math.min(amount-moved,stack.getMaxStackSize());
                if(request<=0)break;moved+=request-h.insertItem(0,stack.copyWithCount(request),false).getCount();
            }
            return moved;
        }
        static void add(Map<CraftResource,Long> m,ItemStack s){if(!s.isEmpty())m.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}
    }
    private static final class Role implements IItemHandler {
        private final IItemHandler nativeHandler;final boolean input;
        Role(IItemHandler h,boolean input){nativeHandler=h;this.input=input;}
        public int getSlots(){return nativeHandler.getSlots();}
        public ItemStack getStackInSlot(int s){return nativeHandler.getStackInSlot(s);}
        public ItemStack insertItem(int s,ItemStack stack,boolean sim){return input?nativeHandler.insertItem(s,stack,sim):stack;}
        public ItemStack extractItem(int s,int amount,boolean sim){return input?ItemStack.EMPTY:nativeHandler.extractItem(s,amount,sim);}
        public int getSlotLimit(int s){return nativeHandler.getSlotLimit(s);}
        public boolean isItemValid(int s,ItemStack stack){return input&&nativeHandler.isItemValid(s,stack);}
    }
}
