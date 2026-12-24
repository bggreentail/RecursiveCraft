package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.blocks.tiles.*;
import de.ellpeck.naturesaura.recipes.*;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.*;

/** Formed native machines and distributed tree inputs, with actual native growing and drops. */
final class NaturesAuraMachineAccess {
    static boolean supports(ServerLevel l,BlockPos p){return l!=null&&l.isLoaded(p)&&ModList.get().isLoaded("naturesaura")&&Native.supports(l,p);}
    static BlockPos primary(ServerLevel l,BlockPos p){return l!=null&&ModList.get().isLoaded("naturesaura")?Native.primary(l,p):p;}
    static IItemHandler items(ServerLevel l,BlockPos p){return Native.items(l,p,false);}
    static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){return Native.inputs(l,p);}
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){return Native.reclaim(player,grid,l,p);}
    static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> selected){return Native.canFeed(l,p,h,selected);}
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding b,RecipeHolder<?> h,RecipeSpec<CraftResource> spec,List<CraftResource> selected){return Native.feed(player,grid,b,h,spec,selected);}
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit){return Native.collect(player,grid,wait,limit);}
    private static final class Native {
        static boolean supports(ServerLevel l,BlockPos p){var b=l.getBlockEntity(p);return b instanceof BlockEntityNatureAltar||b instanceof BlockEntityOfferingTable||b instanceof BlockEntityWoodStand;}
        static List<BlockEntityWoodStand> stands(ServerLevel l,BlockPos center){var out=new ArrayList<BlockEntityWoodStand>();Multiblocks.TREE_RITUAL.forEach(center,'W',(p,m)->{if(l.isLoaded(p)&&l.getBlockEntity(p) instanceof BlockEntityWoodStand s)out.add(s);return true;});return out;}
        static BlockPos center(ServerLevel l,BlockPos root){
            var receipt=NativeMachineOutputs.get(l.getServer()).entry(l,root);if(receipt!=null&&receipt.getBoolean("tree"))return BlockPos.of(receipt.getLong("center"));
            var candidates=new LinkedHashSet<BlockPos>();Multiblocks.TREE_RITUAL.forEach(BlockPos.ZERO,'W',(offset,m)->{var c=root.subtract(offset);if(stands(l,c).size()==8)candidates.add(c);return true;});return candidates.size()==1?candidates.iterator().next():null;
        }
        static BlockPos primary(ServerLevel l,BlockPos p){
            if(!(l.getBlockEntity(p) instanceof BlockEntityWoodStand))return p;
            for(var e:NativeMachineOutputs.get(l.getServer()).entries.entrySet())if(e.getKey().dimension().equals(l.dimension())&&Arrays.stream(e.getValue().getLongArray("parts")).anyMatch(v->v==p.asLong()))return e.getKey().pos();
            if(l.getBlockEntity(p) instanceof BlockEntityWoodStand){var c=center(l,p);if(c!=null&&!stands(l,c).isEmpty())return stands(l,c).getFirst().getBlockPos();}return p;
        }
        static boolean nativeBusy(ServerLevel l,BlockPos p){var b=l.getBlockEntity(p);if(b instanceof BlockEntityNatureAltar a)return a.saveWithoutMetadata(l.registryAccess()).getInt("timer")>0;if(b instanceof BlockEntityWoodStand s)return ((NaturesAuraRitualState)s).recursivecraft$ritualPending();if(b instanceof BlockEntityOfferingTable t)return !t.saveWithoutMetadata(l.registryAccess()).getList("items_to_spawn",Tag.TAG_COMPOUND).isEmpty();return false;}
        static IItemHandler items(ServerLevel l,BlockPos p,boolean recovery){var b=l.getBlockEntity(p);ItemStackHandler raw=b instanceof BlockEntityNatureAltar a?a.items:b instanceof BlockEntityOfferingTable t?t.items:((BlockEntityWoodStand)b).items;return new Material(raw,recovery,()->nativeBusy(l,p));}
        static Map<CraftResource,Long> inputs(ServerLevel l,BlockPos p){var out=new LinkedHashMap<CraftResource,Long>();var handler=items(l,p,false);var stack=handler.getStackInSlot(0);if(!stack.isEmpty()&&(l.getBlockEntity(p) instanceof BlockEntityNatureAltar?handler.isItemValid(0,stack):true))out.merge(CraftResource.item(stack),(long)stack.getCount(),Long::sum);if(l.getBlockEntity(p) instanceof BlockEntityWoodStand){var c=center(l,p);if(c!=null)for(var stand:stands(l,c))if(!stand.getBlockPos().equals(p)){var s=stand.items.getStackInSlot(0);if(!s.isEmpty())out.merge(CraftResource.item(s),(long)s.getCount(),Long::sum);}}return out;}
        static boolean canFeed(ServerLevel l,BlockPos p,RecipeHolder<?> h,List<CraftResource> selected){
            if(!(l.getBlockEntity(p) instanceof BlockEntityNatureAltar a)||!(h.value() instanceof AltarRecipe r)||selected.isEmpty()||nativeBusy(l,p)||!Multiblocks.ALTAR.isComplete(l,p)||!a.items.getStackInSlot(0).isEmpty())return false;
            var input=selected.getFirst().itemStack(l.registryAccess());
            var winner=l.getRecipeManager().getRecipesFor(ModRecipes.ALTAR_TYPE,null,l).stream().filter(x->x.value().input.test(input)&&catalyst(l,p,x.value())).findFirst();
            return winner.isPresent()&&winner.get().id().equals(h.id());
        }
        static boolean catalyst(ServerLevel l,BlockPos p,AltarRecipe r){if(r.catalyst==Ingredient.EMPTY)return true;for(int x:new int[]{-2,2})for(int z:new int[]{-2,2})if(r.catalyst.test(new ItemStack(l.getBlockState(p.offset(x,1,z)).getBlock())))return true;return false;}
        static int boneSlot(ServerPlayer player){for(int i=0;i<player.getInventory().items.size();i++)if(player.getInventory().getItem(i).is(Items.BONE_MEAL))return i;return -1;}
        static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding b,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> selected){
            var l=player.server.getLevel(b.dimension());var p=b.position();if(l==null||!supports(l,p)||!BuiltInRegistries.BLOCK.getKey(l.getBlockState(p).getBlock()).equals(b.blockId()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
            if(spec==null||selected.size()!=spec.ingredients().size())return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");var store=NativeMachineOutputs.get(player.server);if(store.entry(l,p)!=null||nativeBusy(l,p))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            boolean tree=holder.value() instanceof TreeRitualRecipe;boolean offering=holder.value() instanceof OfferingRecipe;if(!tree&&!offering)return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            var amounts=new LinkedHashMap<CraftResource,Long>();for(int i=0;i<selected.size();i++){var key=selected.get(i);if(key.kind()!=CraftResource.Kind.ITEM||!spec.ingredients().get(i).alternatives().contains(key))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");amounts.merge(key,spec.ingredients().get(i).amount(),Long::sum);}
            BlockPos center=p;List<BlockEntityWoodStand> stands=List.of();var powder=new ArrayList<BlockPos>();boolean adoptedSapling=false;
            if(offering){
                if(!(l.getBlockEntity(p) instanceof BlockEntityOfferingTable table)||!Multiblocks.OFFERING_TABLE.isComplete(l,p)||!table.items.getStackInSlot(0).isEmpty()||!l.getEntitiesOfClass(ItemEntity.class,new AABB(p).inflate(1)).isEmpty())return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                var r=(OfferingRecipe)holder.value();var winner=l.getRecipeManager().getRecipesFor(ModRecipes.OFFERING_TYPE,null,l).stream().filter(h->h.value().input.test(selected.getFirst().itemStack(l.registryAccess()))).findFirst();if(winner.isEmpty()||!winner.get().id().equals(holder.id())||!r.startItem.test(selected.get(1).itemStack(l.registryAccess())))return MachineExecutor.FeedResult.retryable("order.recursivecraft.recipe_unavailable");
            }else{
                if(!(l.getBlockEntity(p) instanceof BlockEntityWoodStand)||boneSlot(player)<0)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");center=center(l,p);if(center==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");stands=stands(l,center);var r=(TreeRitualRecipe)holder.value();
                if(stands.size()<r.ingredients.size()||stands.stream().anyMatch(s->!s.items.getStackInSlot(0).isEmpty()||nativeBusy(l,s.getBlockPos()))||!stands.getFirst().getBlockPos().equals(p))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                var sapling=selected.getFirst().itemStack(l.registryAccess());if(!(sapling.getItem() instanceof BlockItem saplingItem)||!(saplingItem.getBlock() instanceof SaplingBlock)||!saplingItem.getBlock().defaultBlockState().canSurvive(l,center))return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
                var existing=l.getBlockState(center);if(!existing.isAir()){if(existing.getBlock()!=saplingItem.getBlock())return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");adoptedSapling=true;amounts.compute(selected.getFirst(),(k,n)->n-1);}
                var actualInputs=selected.subList(1,1+r.ingredients.size()).stream().map(k->k.itemStack(l.registryAccess())).toList();var winner=l.getRecipeManager().getRecipesFor(ModRecipes.TREE_RITUAL_TYPE,null,l).stream().filter(h->h.value().saplingType.test(sapling)&&nativeTreeMatches(actualInputs,h.value().ingredients)).findFirst();if(winner.isEmpty()||!winner.get().id().equals(holder.id()))return MachineExecutor.FeedResult.retryable("order.recursivecraft.recipe_unavailable");
                boolean fine=Multiblocks.TREE_RITUAL.forEach(center,'G',(q,m)->{var state=l.getBlockState(q);if(state.getBlock()==m.defaultState().getBlock()){var key=CraftResource.item(m.defaultState().getBlock().asItem());amounts.compute(key,(k,n)->n-1);}else if(state.isAir()&&m.defaultState().canSurvive(l,q))powder.add(q);else return false;return true;});if(!fine)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");
            }
            for(var e:amounts.entrySet())if(e.getValue()>0&&AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),true,player)!=e.getValue())return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
            var withdrawn=new LinkedHashMap<CraftResource,Long>();for(var e:amounts.entrySet())if(e.getValue()>0){long n=AeStorageAccess.extract(grid,AeStorageAccess.key(e.getKey(),l.registryAccess()),e.getValue(),false,player);withdrawn.put(e.getKey(),n);if(n!=e.getValue()){refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");}}
            store.begin(player,l,p,center,stands.stream().map(BlockEntityWoodStand::getBlockPos).toList(),spec.output(),tree);
            if(tree){var placed=new ListTag();var placementCenter=center;for(var q:powder){var tag=new CompoundTag();tag.putLong("pos",q.asLong());Multiblocks.TREE_RITUAL.forEach(placementCenter,'G',(candidate,matcher)->{if(candidate.equals(q))tag.putString("block",BuiltInRegistries.BLOCK.getKey(matcher.defaultState().getBlock()).toString());return true;});placed.add(tag);}if(!adoptedSapling){var tag=new CompoundTag();tag.putLong("pos",center.asLong());tag.putString("block",BuiltInRegistries.BLOCK.getKey(((BlockItem)selected.getFirst().itemStack(l.registryAccess()).getItem()).getBlock()).toString());placed.add(tag);}store.entry(l,p).put("placed",placed);var retained=new ListTag();for(int i=1;i<=((TreeRitualRecipe)holder.value()).ingredients.size();i++)retained.add(selected.get(i).itemStack(l.registryAccess()).save(l.registryAccess()));store.entry(l,p).put("tree_inputs",retained);store.setDirty();}
            if(offering){var table=(BlockEntityOfferingTable)l.getBlockEntity(p);table.items.insertItem(0,selected.getFirst().itemStack(l.registryAccess()).copyWithCount((int)spec.ingredients().getFirst().amount()),false);var starter=new ItemEntity(l,p.getX()+0.5,p.getY()+1.01,p.getZ()+0.5,selected.get(1).itemStack(l.registryAccess()));starter.setDeltaMovement(Vec3.ZERO);starter.setPickUpDelay(0);starter.setTarget(player.getUUID());if(!l.addFreshEntity(starter)){table.items.setStackInSlot(0,ItemStack.EMPTY);store.remove(l,p);refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");}store.entry(l,p).putUUID("starter",starter.getUUID());store.setDirty();}
            else{
                if(!adoptedSapling)l.setBlockAndUpdate(center,((BlockItem)selected.getFirst().itemStack(l.registryAccess()).getItem()).getBlock().defaultBlockState());var root=center;Multiblocks.TREE_RITUAL.forEach(root,'G',(q,m)->{if(powder.contains(q))l.setBlockAndUpdate(q,m.defaultState());return true;});var r=(TreeRitualRecipe)holder.value();for(int i=0;i<r.ingredients.size();i++)stands.get(i).items.insertItem(0,selected.get(i+1).itemStack(l.registryAccess()),false);
                if(!Multiblocks.TREE_RITUAL.isComplete(l,root)){for(var stand:stands)stand.items.setStackInSlot(0,ItemStack.EMPTY);for(var q:powder)l.removeBlock(q,false);if(!adoptedSapling)l.removeBlock(root,false);store.remove(l,p);refund(player,grid,l,withdrawn);return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_changed");}
            }
            return MachineExecutor.FeedResult.succeeded(spec.outputCount(),0,1);
        }
        static boolean nativeTreeMatches(List<ItemStack> stacks,List<Ingredient> ingredients){var required=new ArrayList<>(ingredients);for(var stack:stacks){boolean match=false;for(int i=required.size()-1;i>=0;i--)if(required.get(i).test(stack)){required.remove(i);match=true;break;}if(!match)return false;}return required.isEmpty();}
        static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit){
            var l=player.server.getLevel(wait.dimension());if(l==null||!l.isLoaded(wait.position()))return MachineExecutor.CollectResult.waiting();var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,wait.position());if(row==null)return null;if(!row.getUUID("owner").equals(player.getUUID()))return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_materials_blocked");
            if(row.getBoolean("tree")&&!row.getBoolean("finished")){var center=BlockPos.of(row.getLong("center"));if(l.getBlockState(center).getBlock() instanceof SaplingBlock&&l.getGameTime()%10==0){int bone=boneSlot(player);if(bone>=0)BoneMealItem.growCrop(player.getInventory().getItem(bone),l,center);}if(stands(l,center).stream().anyMatch(s->nativeBusy(l,s.getBlockPos())))row.putBoolean("started",true);else if(row.getBoolean("started")){var originals=row.getList("tree_inputs",Tag.TAG_COMPOUND);var actual=stands(l,center);boolean intact=l.getBlockState(center).getBlock() instanceof SaplingBlock&&Multiblocks.TREE_RITUAL.isComplete(l,center)&&actual.size()==8;for(int i=0;intact&&i<actual.size();i++){var expected=i<originals.size()?ItemStack.parseOptional(l.registryAccess(),originals.getCompound(i)):ItemStack.EMPTY;var held=actual.get(i).items.getStackInSlot(0);intact=expected.isEmpty()?held.isEmpty():held.getCount()==expected.getCount()&&ItemStack.isSameItemSameComponents(held,expected);}if(!intact)return MachineExecutor.CollectResult.failed("order.recursivecraft.ritual_interrupted");row.putBoolean("started",false);}store.setDirty();}
            if(l.getBlockEntity(wait.position()) instanceof BlockEntityOfferingTable table&&nativeBusy(l,wait.position()))return MachineExecutor.CollectResult.waiting();
            return store.collect(player,grid,l,wait.position(),wait.output(),wait.expectedAmount(),limit);
        }
        static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p){
            var store=NativeMachineOutputs.get(player.server);var row=store.entry(l,p);if(row!=null){
                if(!row.getUUID("owner").equals(player.getUUID()))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
                if(!row.getBoolean("finished")){
                    long returned=0;
                    if(row.getBoolean("tree")){
                        var center=BlockPos.of(row.getLong("center"));var parts=stands(l,center);if(row.getBoolean("started")||parts.stream().anyMatch(s->nativeBusy(l,s.getBlockPos())))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
                        for(var stand:parts){var result=MachineAccess.reclaimHandler(player,grid,items(l,stand.getBlockPos(),true),s->player.getInventory().placeItemBackInInventory(s));returned+=result.returned();if(!result.complete())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);}
                        var placed=row.getList("placed",Tag.TAG_COMPOUND);for(int i=0;i<placed.size();){var block=placed.getCompound(i);var target=BlockPos.of(block.getLong("pos"));var expected=net.minecraft.resources.ResourceLocation.parse(block.getString("block"));if(!l.isLoaded(target)||!BuiltInRegistries.BLOCK.getKey(l.getBlockState(target).getBlock()).equals(expected))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_changed",returned);var stack=new ItemStack(l.getBlockState(target).getBlock());var key=AeStorageAccess.key(CraftResource.item(stack),l.registryAccess());if(AeStorageAccess.insert(grid,key,1,true,player)<1)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);long accepted=AeStorageAccess.insert(grid,key,1,false,player);if(accepted!=1)return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);l.removeBlock(target,false);placed.remove(i);returned++;row.put("placed",placed);store.setDirty();}
                    }else{
                        if(nativeBusy(l,p)||!(l.getBlockEntity(p) instanceof BlockEntityOfferingTable table)||table.items.getStackInSlot(0).isEmpty())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
                        if(row.hasUUID("starter")){var starter=l.getEntity(row.getUUID("starter"));if(!(starter instanceof ItemEntity item))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);var stack=item.getItem();long accepted=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.item(stack),l.registryAccess()),stack.getCount(),false,player);stack.shrink((int)accepted);returned+=accepted;if(!stack.isEmpty())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);item.discard();row.remove("starter");}
                        var result=MachineAccess.reclaimHandler(player,grid,items(l,p,true),s->player.getInventory().placeItemBackInInventory(s));returned+=result.returned();if(!result.complete())return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.network_full",returned);
                    }store.remove(l,p);return new MachineExecutor.ReclaimResult(true,"",returned);
                }
                var resource=CraftResource.item(ItemStack.parseOptional(l.registryAccess(),row.getCompound("output")));var result=store.collect(player,grid,l,p,resource,Long.MAX_VALUE,Long.MAX_VALUE);return new MachineExecutor.ReclaimResult(store.entry(l,p)==null,result.message(),result.collected());
            }
            if(nativeBusy(l,p))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);var result=MachineAccess.reclaimHandler(player,grid,items(l,p,true),s->player.getInventory().placeItemBackInInventory(s));return new MachineExecutor.ReclaimResult(result.complete(),result.complete()?"":"order.recursivecraft.network_full",result.returned());
        }
        static void refund(ServerPlayer player,IGrid grid,ServerLevel l,Map<CraftResource,Long> values){values.forEach((key,n)->{long accepted=AeStorageAccess.insert(grid,AeStorageAccess.key(key,l.registryAccess()),n,false,player);for(long left=n-accepted;left>0;){int size=(int)Math.min(64,left);player.getInventory().placeItemBackInInventory(key.itemStack(l.registryAccess()).copyWithCount(size));left-=size;}});}
    }
    private record Material(ItemStackHandler raw,boolean recovery,java.util.function.BooleanSupplier busy) implements IItemHandler {
        public int getSlots(){return raw.getSlots();}public ItemStack getStackInSlot(int i){return raw.getStackInSlot(i);}public ItemStack insertItem(int i,ItemStack s,boolean sim){return raw.insertItem(i,s,sim);}
        public ItemStack extractItem(int i,int amount,boolean sim){if(busy.getAsBoolean())return ItemStack.EMPTY;if(!recovery)return raw.extractItem(i,amount,sim);var held=raw.getStackInSlot(i);var got=held.copyWithCount(Math.min(amount,held.getCount()));if(!sim&&!got.isEmpty())raw.setStackInSlot(i,held.copyWithCount(held.getCount()-got.getCount()));return got;}
        public int getSlotLimit(int i){return raw.getSlotLimit(i);}public boolean isItemValid(int i,ItemStack s){return raw.isItemValid(i,s);}
    }
}
