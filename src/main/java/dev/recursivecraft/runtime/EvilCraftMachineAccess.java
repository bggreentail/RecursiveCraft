package dev.recursivecraft.runtime;
import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.phys.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.fluids.*;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.cyclops.evilcraft.blockentity.*;
import org.cyclops.evilcraft.core.recipe.type.*;

/** Native tier priority, process slots and tank; upgrade and fluid-container slots are retained. */
final class EvilCraftMachineAccess {
    static boolean supports(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("evilcraft")&&Native.supports(l,p);}
    static boolean environmental(ServerLevel l,BlockPos p){return supports(l,p)&&Native.environmental(l,p);}
    static IItemHandler items(ServerLevel l,BlockPos p){return Native.items(l,p,false);}
    static IFluidHandler fluids(ServerLevel l,BlockPos p){return Native.fluids(l,p);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){return Native.canFeed(l,p,h,spec,selected);}
    static MachineExecutor.FeedResult feedEnvironmental(ServerPlayer player,IGrid grid,MachineBinding b,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){return Native.feedEnvironmental(player,grid,b,h,spec,selected);}
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit){return Native.collect(player,grid,wait,limit);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){return Native.reclaim(player,grid,l,p);}
    private static final class Native {
        static boolean supports(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof BlockEntityBloodInfuser||l.getBlockEntity(p) instanceof BlockEntityEnvironmentalAccumulator;}
        static boolean environmental(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof BlockEntityEnvironmentalAccumulator;}
        static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            if(!(l.getBlockEntity(p) instanceof BlockEntityBloodInfuser b)||!(h.value() instanceof RecipeBloodInfuser r)||b.isWorking()||!b.getInventory().getItem(BlockEntityBloodInfuser.SLOT_INFUSE).isEmpty()||spec==null||selected.size()!=spec.ingredients().size())return false;
            var stack=selected.getFirst().itemStack(l.registryAccess());if(net.neoforged.neoforge.fluids.FluidUtil.getFluidHandler(stack).isPresent())return false; // Native fluid-container action takes priority over item infusions.
            var required=r.getInputFluid().orElse(FluidStack.EMPTY);if(required.isEmpty()||!b.getTank().isEmpty()&&b.getTank().getFluid().getFluid()!=required.getFluid())return false;
            int amount=Math.max(required.getAmount(),b.getTank().getFluidAmount());int tier=b.getTileWorkingMetadata().getTier(b.getInventory());var input=new InventoryFluidTier(NonNullList.of(ItemStack.EMPTY,stack),NonNullList.of(FluidStack.EMPTY,new FluidStack(required.getFluid(),amount)),tier);
            var winner=l.getRecipeManager().getRecipesFor(b.getRegistry(),input,l).stream().max(Comparator.comparingInt(candidate->candidate.value().getInputTier().orElse(0)));
            return winner.isPresent()&&winner.get().id().equals(h.id())&&spec.equals(UnifiedRecipeIndex.specFor(h,l.registryAccess(),spec.output()));
        }
        static IItemHandler items(ServerLevel l,BlockPos p,boolean recovery){if(l.getBlockEntity(p) instanceof BlockEntityBloodInfuser b)return new InfuserSlots(b,recovery);return new EmptyEnvironmentSlots((BlockEntityEnvironmentalAccumulator)l.getBlockEntity(p));}
        static IFluidHandler fluids(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof BlockEntityBloodInfuser b?b.getTank():new net.neoforged.neoforge.fluids.capability.templates.FluidTank(0);}
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){var out=new LinkedHashMap<CraftResource,Long>();if(l.getBlockEntity(p) instanceof BlockEntityBloodInfuser b){var stack=b.getInventory().getItem(BlockEntityBloodInfuser.SLOT_INFUSE);if(!stack.isEmpty())out.put(CraftResource.item(stack),(long)stack.getCount());var fluid=b.getTank().getFluid();if(!fluid.isEmpty())out.put(CraftResource.fluid(fluid.getFluid()),(long)fluid.getAmount());}return out;}
        static MachineExecutor.FeedResult feedEnvironmental(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            var l=player.server.getLevel(binding.dimension());var p=binding.position();if(l==null||!l.isLoaded(p)||!(l.getBlockEntity(p) instanceof BlockEntityEnvironmentalAccumulator b)||!BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).equals(binding.blockId()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            if(!(h.value() instanceof RecipeEnvironmentalAccumulator r)||spec==null||selected.size()!=1||!spec.equals(UnifiedRecipeIndex.specFor(h,l.registryAccess(),spec.output()))||!spec.ingredients().getFirst().alternatives().contains(selected.getFirst()))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            var store=NativeMachineOutputs.get(player.server);if(b.getState()!=org.cyclops.evilcraft.block.BlockEnvironmentalAccumulator.STATE_IDLE||store.entry(l,p)!=null||!b.getInventory().isEmpty()||!l.getEntitiesOfClass(ItemEntity.class,new AABB(p).expandTowards(0,2,0)).isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            var inputStack=selected.getFirst().itemStack(l.registryAccess());var inventory=new RecipeEnvironmentalAccumulator.InventoryDummy(inputStack);var winner=l.getRecipeManager().getRecipesFor(org.cyclops.evilcraft.RegistryEntries.RECIPETYPE_ENVIRONMENTAL_ACCUMULATOR.get(),inventory,l).stream().findFirst();
            if(winner.isEmpty()||!winner.get().id().equals(h.id())||!r.getInputWeather().isActive(l)||!spec.output().equals(CraftResource.item(r.assemble(inventory,l.registryAccess()))))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            var key=AeStorageAccess.key(selected.getFirst(),l.registryAccess());if(AeStorageAccess.extract(grid,key,1,true,player)!=1)return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");if(AeStorageAccess.extract(grid,key,1,false,player)!=1)return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
            store.begin(player,l,p,p,List.of(),spec.output(),false);var starter=new ItemEntity(l,p.getX()+0.5,p.getY()+1.05,p.getZ()+0.5,inputStack);
            // NeoForge replaces ordinary item entities for custom drops and cancels the
            // original spawn. Construct that native replacement before recording ownership.
            if(inputStack.getItem().hasCustomEntity(inputStack)){var replacement=inputStack.getItem().createEntity(l,starter,inputStack);if(replacement instanceof ItemEntity custom)starter=custom;}
            starter.setDeltaMovement(Vec3.ZERO);starter.setTarget(player.getUUID());starter.setPickUpDelay(0);if(!l.addFreshEntity(starter)){store.remove(l,p);long returned=AeStorageAccess.insert(grid,key,1,false,player);if(returned!=1)player.getInventory().placeItemBackInInventory(inputStack);return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");}store.entry(l,p).putUUID("starter",starter.getUUID());store.setDirty();return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
        }
        static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit){var l=player.server.getLevel(wait.dimension());if(l==null)return MachineExecutor.CollectResult.waiting();var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,wait.position());if(row==null)return null;if(!(l.getBlockEntity(wait.position()) instanceof BlockEntityEnvironmentalAccumulator b))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");if(b.getState()==org.cyclops.evilcraft.block.BlockEnvironmentalAccumulator.STATE_PROCESSING_ITEM||b.getState()==org.cyclops.evilcraft.block.BlockEnvironmentalAccumulator.STATE_FINISHED_PROCESSING_ITEM)return MachineExecutor.CollectResult.waiting();return store.collect(player,grid,l,wait.position(),wait.output(),wait.expectedAmount(),limit);}
        static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){
            if(l.getBlockEntity(p) instanceof BlockEntityBloodInfuser b){if(b.isWorking())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);var item=MachineAccess.reclaimHandler(player,grid,items(l,p,true),s->player.getInventory().placeItemBackInInventory(s));if(!item.complete())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",item.returned());var fluid=CapabilityMachineAccess.reclaimFluidHandler(player,grid,fluids(l,p));return new MachineExecutor.ReclaimResult(fluid.complete(),fluid.complete()?"":"order.recursivecraft.network_full",item.returned()+fluid.returned());}
            var b=(BlockEntityEnvironmentalAccumulator)l.getBlockEntity(p);var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,p);if(row==null)return new MachineExecutor.ReclaimResult(b.getInventory().isEmpty(),b.getInventory().isEmpty()?"":"order.recursivecraft.machine_materials_blocked",0);if(!row.getUUID("owner").equals(player.getUUID()))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
            if(row.getBoolean("finished")&&b.getInventory().isEmpty()){var result=store.collect(player,grid,l,p,CraftResource.item(ItemStack.parseOptional(l.registryAccess(),row.getCompound("output"))),Long.MAX_VALUE,Long.MAX_VALUE);return new MachineExecutor.ReclaimResult(store.entry(l,p)==null,result.message(),result.collected());}
            if(b.getState()!=org.cyclops.evilcraft.block.BlockEnvironmentalAccumulator.STATE_IDLE)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);var entity=l.getEntity(row.getUUID("starter"));if(!(entity instanceof ItemEntity item))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);var stack=item.getItem();long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.item(stack),l.registryAccess()),stack.getCount(),false,player);stack.shrink((int)n);if(!stack.isEmpty())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",n);item.discard();store.remove(l,p);return new MachineExecutor.ReclaimResult(true,"",n);
        }
    }
    private record InfuserSlots(BlockEntityBloodInfuser b,boolean recovery) implements IItemHandler {
        public int getSlots(){return 2;}int raw(int i){return i==0?BlockEntityBloodInfuser.SLOT_INFUSE:BlockEntityBloodInfuser.SLOT_INFUSE_RESULT;}public ItemStack getStackInSlot(int i){return b.getInventory().getItem(raw(i));}public ItemStack insertItem(int i,ItemStack stack,boolean sim){if(i!=0||!b.getInventory().canPlaceItem(raw(i),stack))return stack;var inv=new net.neoforged.neoforge.items.wrapper.InvWrapper(b.getInventory());return inv.insertItem(raw(i),stack,sim);}public ItemStack extractItem(int i,int amount,boolean sim){if(i==0&&(!recovery||b.isWorking()))return ItemStack.EMPTY;return new net.neoforged.neoforge.items.wrapper.InvWrapper(b.getInventory()).extractItem(raw(i),amount,sim);}public int getSlotLimit(int i){return 64;}public boolean isItemValid(int i,ItemStack s){return i==0&&b.getInventory().canPlaceItem(raw(i),s);}
    }
    private record EmptyEnvironmentSlots(BlockEntityEnvironmentalAccumulator b) implements IItemHandler {
        public int getSlots(){return 1;}public ItemStack getStackInSlot(int i){return b.getInventory().getItem(0);}public ItemStack insertItem(int i,ItemStack s,boolean sim){return s;}public ItemStack extractItem(int i,int amount,boolean sim){return ItemStack.EMPTY;}public int getSlotLimit(int i){return 0;}public boolean isItemValid(int i,ItemStack s){return false;}
    }
}
