package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.stal111.forbidden_arcanus.common.block.HephaestusForgeBlock;
import com.stal111.forbidden_arcanus.common.block.entity.PedestalBlockEntity;
import com.stal111.forbidden_arcanus.common.block.entity.clibano.*;
import com.stal111.forbidden_arcanus.common.block.entity.forge.*;
import com.stal111.forbidden_arcanus.common.block.entity.forge.essence.EssenceModifier;
import com.stal111.forbidden_arcanus.common.block.pedestal.effect.PedestalEffectTrigger;
import com.stal111.forbidden_arcanus.common.inventory.HephaestusForgeMenu;
import com.stal111.forbidden_arcanus.common.item.enhancer.*;
import com.stal111.forbidden_arcanus.common.item.crafting.*;
import com.stal111.forbidden_arcanus.core.init.other.*;
import com.stal111.forbidden_arcanus.core.init.ModDataComponents;
import com.stal111.forbidden_arcanus.common.block.ModBlockPatterns;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.ForbiddenArcanusRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.*;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.village.poi.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.phys.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.IItemHandler;
import net.valhelsia.valhelsia_core.api.common.block.entity.neoforge.ValhelsiaContainerBlockEntity;

/** Native forge rituals and Clibano material lanes; fuel, souls and enhancers stay installed. */
final class ForbiddenArcanusMachineAccess {
    static boolean supports(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("forbidden_arcanus")&&Native.supports(l,p);}
    static BlockPos primary(ServerLevel l,BlockPos p){return l!=null&&ModList.get().isLoaded("forbidden_arcanus")?Native.primary(l,p):p;}
    static IItemHandler items(ServerLevel l,BlockPos p){return Native.items(l,p,false);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){return Native.reclaim(player,grid,l,p);}
    static MachineExecutor.FeedResult feedRitual(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){return Native.feed(player,grid,binding,h,spec,selected);}
    static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> selected){return Native.canFeed(l,p,h,selected);}
    private static final class Native {
        static boolean supports(ServerLevel l,BlockPos p){var b=l.getBlockEntity(p);return b instanceof HephaestusForgeBlockEntity||b instanceof ClibanoMainBlockEntity;}
        static BlockPos primary(ServerLevel l,BlockPos p){if(l.getBlockEntity(p) instanceof ClibanoFrameBlockEntity f){var target=f.getFrameData().mainPos();if(l.isLoaded(target)&&l.getBlockEntity(target) instanceof ClibanoMainBlockEntity&&Math.abs(p.getX()-target.getX())<=1&&Math.abs(p.getY()-target.getY())<=1&&Math.abs(p.getZ()-target.getZ())<=1)return target;}return p;}
        static boolean busy(ServerLevel l,BlockPos p){var b=l.getBlockEntity(p);if(b instanceof HephaestusForgeBlockEntity f)return f.getRitualManager().isRitualActive();if(b instanceof ClibanoMainBlockEntity c)return Arrays.stream(c.saveWithoutMetadata(l.registryAccess()).getIntArray("cooking_times")).anyMatch(i->i>0);return false;}
        static List<PedestalBlockEntity> pedestals(ServerLevel l,BlockPos p){
            var result=new ArrayList<PedestalBlockEntity>();
            for(var candidate:BlockPos.betweenClosed(p.offset(-4,-4,-4),p.offset(4,4,4)))if(l.isLoaded(candidate)&&l.getBlockEntity(candidate) instanceof PedestalBlockEntity pedestal){
                var owner=l.getPoiManager().getInRange(t->t.value()==ModPOITypes.HEPHAESTUS_FORGE.get(),candidate,4,PoiManager.Occupancy.ANY).map(PoiRecord::getPos).findFirst();
                if(owner.filter(p::equals).isPresent())result.add(pedestal);
            }result.sort(Comparator.comparing(PedestalBlockEntity::getBlockPos));return result;
        }
        static IItemHandler items(ServerLevel l,BlockPos p,boolean recovery){
            var b=(ValhelsiaContainerBlockEntity<?>)l.getBlockEntity(p);return new Materials(b,b instanceof ClibanoMainBlockEntity?new int[]{3,4,5,6}:new int[]{HephaestusForgeBlockEntity.MAIN_SLOT},b instanceof ClibanoMainBlockEntity?2:0,recovery,()->busy(l,p));
        }
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){var out=new LinkedHashMap<CraftResource,Long>();var b=l.getBlockEntity(p);if(b instanceof ClibanoMainBlockEntity c)for(int i:new int[]{3,4}){var s=c.getStack(i);if(!s.isEmpty())out.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}if(b instanceof HephaestusForgeBlockEntity f){if(busy(l,p)&&!f.getStack(HephaestusForgeBlockEntity.MAIN_SLOT).isEmpty())out.merge(CraftResource.item(f.getStack(HephaestusForgeBlockEntity.MAIN_SLOT)),1L,Long::sum);for(var pedestal:pedestals(l,p))if(pedestal.hasStack())out.merge(CraftResource.item(pedestal.getStack()),(long)pedestal.getStack().getCount(),Long::sum);}return out;}
        static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){
            if(busy(l,p))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
            if(l.getBlockEntity(p) instanceof HephaestusForgeBlockEntity&&!ForbiddenArcanusEssenceSupply.reclaim(player,grid,l,p))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",0);
            var a=MachineAccess.reclaimHandler(player,grid,items(l,p,true),s->player.getInventory().placeItemBackInInventory(s));long count=a.returned();if(!a.complete())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",count);
            if(l.getBlockEntity(p) instanceof HephaestusForgeBlockEntity)for(var pedestal:pedestals(l,p)){var stack=pedestal.getStack();if(stack.isEmpty())continue;var key=AeStorageAccess.key(CraftResource.item(stack),l.registryAccess());if(AeStorageAccess.insert(grid,key,stack.getCount(),true,player)<stack.getCount())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",count);long n=AeStorageAccess.insert(grid,key,stack.getCount(),false,player);if(n!=stack.getCount()){if(n>0)AeStorageAccess.extract(grid,key,n,false,player);return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",count);}count+=n;pedestal.clearStack(player,PedestalEffectTrigger.PLAYER_REMOVE_ITEM);}
            return new MachineExecutor.ReclaimResult(true,"",count);
        }
        static boolean formedClibano(ServerLevel l,BlockPos p){int n=0;for(var q:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,1,1)))if(!q.equals(p)){if(!(l.getBlockEntity(q) instanceof ClibanoFrameBlockEntity f)||!f.getFrameData().mainPos().equals(p))return false;n++;}return n==26;}
        static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> selected){
            if(!(l.getBlockEntity(p) instanceof ClibanoMainBlockEntity c)||!(h.value() instanceof ClibanoRecipe r)||busy(l,p)||!formedClibano(l,p))return false;
            var stacks=selected.stream().map(k->k.itemStack(l.registryAccess())).toList();if(stacks.isEmpty()||stacks.size()>2)return false;
            var input=new ClibanoRecipeInput(stacks.getFirst(),stacks.size()>1?stacks.get(1):ItemStack.EMPTY);var winner=l.getRecipeManager().getAllRecipesFor(ClibanoMainBlockEntity.RECIPE_TYPE).stream().filter(x->x.value().isDoubleRecipe()==r.isDoubleRecipe()&&x.value().matches(input,l,HolderSet.direct(EnhancerHelper.getEnhancerHolder(l.registryAccess(),c.getStack(0)).stream().toList()))).findFirst();
            if(winner.isEmpty()||!winner.get().id().equals(h.id()))return false;
            var tag=c.saveWithoutMetadata(l.registryAccess());var fire=tag.getInt("soul_time")>0?ClibanoFireType.CODEC.byName(tag.getString("fire_type")):ClibanoFireType.fromItem(c.getStack(1));
            return fire!=null&&fire.ordinal()>=r.requiredFireType().ordinal();
        }
        static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding b,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            var l=player.server.getLevel(b.dimension());if(l==null||!l.isLoaded(b.position())||!(l.getBlockEntity(b.position()) instanceof HephaestusForgeBlockEntity forge)||!BuiltInRegistries.BLOCK.getKey(forge.getBlockState().getBlock()).equals(b.blockId()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            if(!(h.value() instanceof ForbiddenArcanusRecipes.RitualRecipe wrapper)||spec==null||selected.size()!=spec.ingredients().size())return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            var ritual=wrapper.nativeRitual.value();var block=(HephaestusForgeBlock)forge.getBlockState().getBlock();
            if(busy(l,b.position())||!forge.getStack(HephaestusForgeBlockEntity.MAIN_SLOT).isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            if(ModBlockPatterns.BASE_HEPHAESTUS_PATTERN.find(l,b.position().below())==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
            var pedestals=pedestals(l,b.position());if(pedestals.size()<selected.size()-1||pedestals.stream().anyMatch(PedestalBlockEntity::hasStack))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            int toolSlot=-1;for(int i=0;i<player.getInventory().items.size();i++)if(player.getInventory().items.get(i).has(ModDataComponents.RITUAL_STARTER)){toolSlot=i;break;}if(toolSlot<0)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            var stacks=new ArrayList<ItemStack>();var amounts=new LinkedHashMap<CraftResource,Long>();for(int i=0;i<selected.size();i++){var key=selected.get(i);if(key.kind()!=CraftResource.Kind.ITEM||!spec.ingredients().get(i).alternatives().contains(key))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");var s=key.itemStack(l.registryAccess());stacks.add(s);amounts.merge(key,1L,Long::sum);}
            var enhancers=new ArrayList<Holder<EnhancerDefinition>>();for(int slot:HephaestusForgeMenu.ENHANCERS_SLOTS)EnhancerHelper.getEnhancerHolder(l.registryAccess(),forge.getStack(slot)).ifPresent(enhancers::add);
            var virtual=new ForgeDataCache(new ArrayList<>(),stacks.getFirst(),enhancers);for(int i=1;i<stacks.size();i++)virtual.cachedIngredients().add(new ForgeDataCache.IngredientEntry(pedestals.get(i-1).getBlockPos(),stacks.get(i)));
            var modifiers=virtual.getEnhancers().stream().flatMap(e->e.value().getEffects(EnhancerTarget.HEPHAESTUS_FORGE)).filter(e->e instanceof EssenceModifier).map(e->(EssenceModifier)e).toList();
            if(!ritual.canStart(virtual,block.getLevel().getAsInt()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            for(var e:amounts.entrySet())if(AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),true,player)!=e.getValue())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            if(!ForbiddenArcanusEssenceSupply.prepare(player,grid,b,ritual.requirements().essences().applyModifiers(modifiers)))return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            var winner=l.registryAccess().lookupOrThrow(FARegistries.RITUAL).listElements().filter(r->r.value().canStart(virtual,block.getLevel().getAsInt())&&forge.getEssenceManager().getCurrentEssences().hasMoreThan(r.value().requirements().essences().applyModifiers(modifiers))).findFirst();
            if(winner.isEmpty()||!winner.get().is(wrapper.nativeRitual.unwrapKey().orElseThrow()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            for(var e:amounts.entrySet())if(AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),true,player)!=e.getValue())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            var withdrawn=new LinkedHashMap<CraftResource,Long>();for(var e:amounts.entrySet()){long n=AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),false,player);withdrawn.put(e.getKey(),n);if(n!=e.getValue()){refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");}}
            for(int i=1;i<stacks.size();i++)pedestals.get(i-1).setStack(stacks.get(i).copy(),player,PedestalEffectTrigger.PLAYER_PLACE_ITEM);forge.setStack(HephaestusForgeBlockEntity.MAIN_SLOT,stacks.getFirst().copy());
            if(forge.getRitualManager().getValidRitual().filter(r->r.is(wrapper.nativeRitual.unwrapKey().orElseThrow())).isEmpty()){forge.setStack(HephaestusForgeBlockEntity.MAIN_SLOT,ItemStack.EMPTY);for(int i=1;i<stacks.size();i++)pedestals.get(i-1).clearStack(player,PedestalEffectTrigger.PLAYER_REMOVE_ITEM);refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");}
            // Use the native gavel interaction, including its component-defined wear.
            block.updateState(forge.getBlockState(),l,b.position());var handSlot=player.getInventory().selected;var previous=player.getMainHandItem();var tool=player.getInventory().getItem(toolSlot);player.getInventory().setItem(toolSlot,ItemStack.EMPTY);player.setItemInHand(InteractionHand.MAIN_HAND,tool);
            try{l.getBlockState(b.position()).useItemOn(tool,l,player,InteractionHand.MAIN_HAND,new BlockHitResult(Vec3.atCenterOf(b.position()),Direction.UP,b.position(),false));}
            finally{var after=player.getMainHandItem();if(toolSlot!=handSlot){player.setItemInHand(InteractionHand.MAIN_HAND,previous);player.getInventory().setItem(toolSlot,after);}}
            if(!forge.getRitualManager().isRitualActive()){forge.setStack(HephaestusForgeBlockEntity.MAIN_SLOT,ItemStack.EMPTY);for(int i=1;i<stacks.size();i++)pedestals.get(i-1).clearStack(player,PedestalEffectTrigger.PLAYER_REMOVE_ITEM);refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");}
            return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
        }
        static void refund(ServerPlayer p,IGrid grid,ServerLevel l,Map<CraftResource,Long> withdrawn){withdrawn.forEach((key,n)->{long accepted=AeStorageAccess.insert(grid,AeStorageAccess.key(key,l.registryAccess()),n,false,p);for(long left=n-accepted;left>0;){int size=(int)Math.min(64,left);p.getInventory().placeItemBackInInventory(key.itemStack(l.registryAccess()).copyWithCount(size));left-=size;}});}
    }
    private record Materials(ValhelsiaContainerBlockEntity<?> b,int[] slots,int inputCount,boolean recovery,java.util.function.BooleanSupplier busy) implements IItemHandler {
        public int getSlots(){return slots.length;}public ItemStack getStackInSlot(int s){return b.getStack(slots[s]);}
        public ItemStack insertItem(int s,ItemStack stack,boolean sim){return s<inputCount?b.getItemStackHandler().insertItem(slots[s],stack,sim):stack;}
        public ItemStack extractItem(int s,int n,boolean sim){return busy.getAsBoolean()||!recovery&&s<inputCount?ItemStack.EMPTY:b.getItemStackHandler().extractItem(slots[s],n,sim);}
        public int getSlotLimit(int s){return b.getItemStackHandler().getSlotLimit(slots[s]);}public boolean isItemValid(int s,ItemStack stack){return s<inputCount&&b.getItemStackHandler().isItemValid(slots[s],stack);}
    }
}
