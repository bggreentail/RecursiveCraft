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
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.*;
import net.neoforged.neoforge.items.wrapper.RecipeWrapper;
import vectorwing.farmersdelight.common.block.entity.*;
import vectorwing.farmersdelight.common.crafting.*;

/** Public material callbacks and native processing, with exact ownership of dropped products. */
final class FoodMachineAccess {
    static boolean supports(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&(ModList.get().isLoaded("farmersdelight")&&Farmers.supports(l,p)||ModList.get().isLoaded("cookingforblockheads")&&Toaster.supports(l,p));}
    static IItemHandler items(ServerLevel l,BlockPos p){return ModList.get().isLoaded("farmersdelight")&&Farmers.supports(l,p)?Farmers.items(l,p,false):Toaster.items(l,p);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){var out=new LinkedHashMap<CraftResource,Long>();var raw=items(l,p);for(int i=0;i<raw.getSlots();i++){var s=raw.getStackInSlot(i);if(!s.isEmpty()&&raw.isItemValid(i,s))out.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}return out;}
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding b,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){
        var l=player.server.getLevel(b.dimension());var p=b.position();if(l==null||!supports(l,p)||!BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).equals(b.blockId()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if(spec==null||!spec.equals(UnifiedRecipeIndex.specFor(h,l.registryAccess(),spec.output()))||selected.size()!=spec.ingredients().size())return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var store=NativeMachineOutputs.get(player.server);if(store.entry(l,p)!=null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        var totals=new LinkedHashMap<CraftResource,Long>();for(int i=0;i<selected.size();i++){var key=selected.get(i);if(key.kind()!=CraftResource.Kind.ITEM||!spec.ingredients().get(i).alternatives().contains(key))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");totals.merge(key,spec.ingredients().get(i).amount(),Long::sum);}
        boolean farmers=ModList.get().isLoaded("farmersdelight")&&Farmers.supports(l,p);int tool=farmers?Farmers.preflight(player,l,p,h,selected):Toaster.preflight(l,p,h,selected);if(tool<0)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        for(var e:totals.entrySet())if(AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),true,player)!=e.getValue())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        var taken=new LinkedHashMap<CraftResource,Long>();for(var e:totals.entrySet()){long n=AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),false,player);taken.put(e.getKey(),n);if(n!=e.getValue()){refund(player,grid,l,taken);return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");}}
        store.begin(player,l,p,p,List.of(),spec.output(),false);
        if(farmers)Farmers.placeAndStart(player,l,p,h,spec,selected,tool);else Toaster.placeAndStart(l,p,selected);
        return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
    }
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit){var l=player.server.getLevel(wait.dimension());if(l==null)return MachineExecutor.CollectResult.waiting();var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,wait.position());if(row==null)return null;if(!row.getUUID("owner").equals(player.getUUID()))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_materials_blocked");if(ModList.get().isLoaded("farmersdelight")&&Farmers.supports(l,wait.position()))Farmers.moveProduced(l,wait.position());return store.collect(player,grid,l,wait.position(),wait.output(),wait.expectedAmount(),limit);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,p);if(row!=null&&!row.getUUID("owner").equals(player.getUUID()))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);boolean farmers=ModList.get().isLoaded("farmersdelight")&&Farmers.supports(l,p);if(farmers?Farmers.busy(l,p):Toaster.busy(l,p))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);if(farmers)Farmers.moveProduced(l,p);if(row!=null&&row.getBoolean("finished")){var result=store.collect(player,grid,l,p,CraftResource.item(ItemStack.parseOptional(l.registryAccess(),row.getCompound("output"))),Long.MAX_VALUE,Long.MAX_VALUE);return new MachineExecutor.ReclaimResult(store.entry(l,p)==null,result.message(),result.collected());}var result=MachineAccess.reclaimHandler(player,grid,farmers?Farmers.items(l,p,true):Toaster.items(l,p),s->player.getInventory().placeItemBackInInventory(s));if(result.complete())store.remove(l,p);return new MachineExecutor.ReclaimResult(result.complete(),result.complete()?"":"order.recursivecraft.network_full",result.returned());}
    static void refund(ServerPlayer player,IGrid grid,ServerLevel l,Map<CraftResource,Long> values){values.forEach((r,n)->{long accepted=AeStorageAccess.insert(grid,AeStorageAccess.key(r,l.registryAccess()),n,false,player);for(long left=n-accepted;left>0;){int size=(int)Math.min(64,left);player.getInventory().placeItemBackInInventory(r.itemStack(l.registryAccess()).copyWithCount(size));left-=size;}});}
    private static final class Farmers {
        static boolean supports(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof CookingPotBlockEntity||l.getBlockEntity(p) instanceof CuttingBoardBlockEntity;}
        static boolean busy(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof CookingPotBlockEntity pot&&(pot.saveWithoutMetadata(l.registryAccess()).getInt("CookTime")>0||!pot.getMeal().isEmpty());}
        @SuppressWarnings({"rawtypes","unchecked"}) static int preflight(ServerPlayer player,ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> chosen){
            var be=l.getBlockEntity(p);var check=(RecipeManager.CachedCheck)((FoodRecipeWinnerAccess)be).recursivecraft$recipeCheck();
            if(be instanceof CookingPotBlockEntity pot&&h.value() instanceof CookingPotRecipe r){var raw=pot.getInventory();for(int i=0;i<raw.getSlots();i++)if(!raw.getStackInSlot(i).isEmpty())return -1;var virtual=new ItemStackHandler(9);for(int i=0;i<r.getIngredients().size();i++)virtual.setStackInSlot(i,chosen.get(i).itemStack(l.registryAccess()));var win=(Optional<RecipeHolder<?>>)check.getRecipeFor(new RecipeWrapper(virtual),l);return win.isPresent()&&win.get().id().equals(h.id())?0:-1;}
            if(be instanceof CuttingBoardBlockEntity board&&h.value() instanceof CuttingBoardRecipe r&&board.isEmpty()&&!board.isItemCarvingBoard()){for(int i=0;i<player.getInventory().items.size();i++){var tool=player.getInventory().getItem(i);if(r.getTool().test(tool)){var win=(Optional<RecipeHolder<?>>)check.getRecipeFor(new CuttingBoardRecipeInput(chosen.getFirst().itemStack(l.registryAccess()),tool),l);if(win.isPresent()&&win.get().id().equals(h.id()))return i;}}}return -1;
        }
        static void placeAndStart(ServerPlayer player,ServerLevel l,BlockPos p,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected,int tool){
            if(l.getBlockEntity(p) instanceof CookingPotBlockEntity pot){var r=(CookingPotRecipe)h.value();for(int i=0;i<r.getIngredients().size();i++)pot.getInventory().setStackInSlot(i,selected.get(i).itemStack(l.registryAccess()));if(!r.getOutputContainer().isEmpty())pot.getInventory().setStackInSlot(7,selected.getLast().itemStack(l.registryAccess()).copyWithCount((int)spec.outputCount()));}
            else{var board=(CuttingBoardBlockEntity)l.getBlockEntity(p);board.addItem(selected.getFirst().itemStack(l.registryAccess()));if(!board.processStoredItemUsingTool(player.getInventory().getItem(tool),player))throw new IllegalStateException("Native cutting winner changed on server thread");}
        }
        static void moveProduced(ServerLevel l,BlockPos p){if(NativeMachineOutputs.get(l.getServer()).entry(l,p)!=null&&l.getBlockEntity(p) instanceof CookingPotBlockEntity pot){var output=pot.getInventory().extractItem(8,Integer.MAX_VALUE,false);if(!output.isEmpty())NativeMachineOutputs.capture(l,p,new net.minecraft.world.entity.item.ItemEntity(l,0,0,0,output));}}
        static IItemHandler items(ServerLevel l,BlockPos p,boolean recovery){if(l.getBlockEntity(p) instanceof CookingPotBlockEntity pot)return new PotSlots(pot,recovery);return ((CuttingBoardBlockEntity)l.getBlockEntity(p)).getInventory();}
    }
    private static final class Toaster {
        static boolean supports(ServerLevel l,BlockPos p){return l.getBlockEntity(p) instanceof net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity;}
        static boolean busy(ServerLevel l,BlockPos p){return ((net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity)l.getBlockEntity(p)).isActive();}
        static IItemHandler items(ServerLevel l,BlockPos p){return new net.neoforged.neoforge.items.wrapper.InvWrapper(((net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity)l.getBlockEntity(p)).getContainer());}
        static int preflight(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> chosen){if(!(h.value() instanceof net.blay09.mods.cookingforblockheads.recipe.ToasterRecipe)||chosen.size()!=1||busy(l,p))return -1;var toaster=(net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity)l.getBlockEntity(p);if(!toaster.getContainer().isEmpty())return -1;var input=new SingleRecipeInput(chosen.getFirst().itemStack(l.registryAccess()));var winner=l.getRecipeManager().getRecipesFor(net.blay09.mods.cookingforblockheads.recipe.ModRecipes.toasterRecipeType,input,l).stream().filter(candidate->!candidate.value().assemble(input,l.registryAccess()).isEmpty()).findFirst();return winner.isPresent()?winner.get().id().equals(h.id())?0:-1:dev.recursivecraft.minecraft.NativeToasterRecipes.fallbackMatches(h,input.item())?0:-1;}
        static void placeAndStart(ServerLevel l,BlockPos p,List<CraftResource> chosen){var toaster=(net.blay09.mods.cookingforblockheads.block.entity.ToasterBlockEntity)l.getBlockEntity(p);toaster.getContainer().setItem(0,chosen.getFirst().itemStack(l.registryAccess()));toaster.setActive(true);}
    }
    private record PotSlots(CookingPotBlockEntity pot,boolean recovery) implements IItemHandler {
        public int getSlots(){return 8;}int raw(int i){return i<6?i:i==6?7:8;}public ItemStack getStackInSlot(int i){return pot.getInventory().getStackInSlot(raw(i));}
        public ItemStack insertItem(int i,ItemStack s,boolean sim){return i==7?s:pot.getInventory().insertItem(raw(i),s,sim);}public ItemStack extractItem(int i,int n,boolean sim){if(i<7&&!recovery)return ItemStack.EMPTY;return pot.getInventory().extractItem(raw(i),n,sim);}public int getSlotLimit(int i){return pot.getInventory().getSlotLimit(raw(i));}public boolean isItemValid(int i,ItemStack s){return i<7;}
    }
}
