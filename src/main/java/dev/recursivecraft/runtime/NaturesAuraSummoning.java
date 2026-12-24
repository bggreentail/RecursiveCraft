package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import de.ellpeck.naturesaura.Helper;
import de.ellpeck.naturesaura.blocks.multi.Multiblocks;
import de.ellpeck.naturesaura.blocks.tiles.BlockEntityAnimalSpawner;
import de.ellpeck.naturesaura.recipes.*;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.phys.*;

/** Entity jobs keep a successful native spawn receipt; spawn eggs are never manufactured. */
final class NaturesAuraSummoning {
    static boolean valid(ServerLevel l,BlockPos p,ResourceLocation id){return l.getBlockEntity(p) instanceof BlockEntityAnimalSpawner&&l.getRecipeManager().byKey(id).filter(h->h.value() instanceof AnimalSpawnerRecipe).isPresent();}
    static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos p,CompoundTag row){
        if(!(l.getBlockEntity(p) instanceof BlockEntityAnimalSpawner machine)){row.putString("state","machine_changed");return;}
        var holder=l.getRecipeManager().byKey(ResourceLocation.parse(row.getString("recipe"))).orElse(null);if(holder==null||!(holder.value() instanceof AnimalSpawnerRecipe recipe)){row.putString("state","recipe_unavailable");return;}
        boolean busy=((NaturesAuraRitualState)machine).recursivecraft$ritualPending();
        if(row.getBoolean("running")){
            if(busy){row.putBoolean("started",true);row.putString("state",row.getBoolean("cancel")?"finishing_native_operation":"processing");return;}
            if(row.getBoolean("native_finished")){if(!row.getString("spawned_type").equals(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(recipe.entity).toString())){row.putString("state","unexpected_native_entity");return;}NativeOperationJobs.frameDone(row);row.remove("native_finished");row.remove("input_entities");}
            else if(row.getBoolean("started")){row.putString("state","native_operation_interrupted");return;}
            else if(row.getBoolean("cancel")){var ids=row.getList("input_entities",Tag.TAG_COMPOUND);for(int i=0;i<ids.size();){var entity=l.getEntity(ids.getCompound(i).getUUID("uuid"));if(!(entity instanceof ItemEntity item)){row.putString("state","native_operation_interrupted");return;}NativeOperationJobs.product(l,row,item.getItem());item.discard();ids.remove(i);}row.putBoolean("running",false);}
            else return;
        }
        if(row.getBoolean("cancel")||row.getInt("done")>=row.getInt("requested")){NativeOperationJobs.finished(player,grid,l,row);return;}
        if(busy||!Multiblocks.ANIMAL_SPAWNER.isComplete(l,p)||!l.getEntitiesOfClass(ItemEntity.class,new AABB(p).inflate(2)).isEmpty()){row.putString("state","machine_materials_blocked");return;}
        if(recipe.ingredients.size()>9){row.putString("state","too_many_native_ingredients");return;}
        var selected=new ArrayList<ItemStack>();var amounts=new LinkedHashMap<CraftResource,Long>();
        for(var ingredient:recipe.ingredients){ItemStack choice=ItemStack.EMPTY;int amount=Helper.getIngredientAmount(ingredient);for(var available:AeStorageAccess.snapshotStacks(grid))if(ingredient.test(available.key())){var resource=CraftResource.item(available.key());if(available.amount()>=amount+amounts.getOrDefault(resource,0L)){choice=available.key().copyWithCount(amount);break;}}if(choice.isEmpty()){row.putString("state","waiting_inputs");return;}selected.add(choice);amounts.merge(CraftResource.item(choice),(long)amount,Long::sum);}
        // Native iteration order and exact per-entity stack counts decide which recipe starts.
        var winner=l.getRecipeManager().getRecipesFor(ModRecipes.ANIMAL_SPAWNER_TYPE,null,l).stream().filter(h->matches(selected,h.value())).findFirst();if(winner.isEmpty()||!winner.get().id().equals(holder.id())){row.putString("state","native_recipe_priority");return;}
        var withdrawn=new ArrayList<ItemStack>();for(var stack:selected){var got=NativeOperationJobs.take(player,grid,l,stack);if(got.isEmpty()){withdrawn.forEach(s->NativeOperationJobs.product(l,row,s));row.putString("state","inputs_changed");return;}withdrawn.add(got);}
        var ids=new ListTag();for(int i=0;i<withdrawn.size();i++){var stack=withdrawn.get(i);var item=new ItemEntity(l,p.getX()+0.5+(i%3-1)*1.1,p.getY()+1.02,p.getZ()+0.5+(i/3-1)*1.1,stack);item.setNoGravity(true);item.setDeltaMovement(Vec3.ZERO);item.setPickUpDelay(0);item.setTarget(player.getUUID());item.setUnlimitedLifetime();if(!l.addFreshEntity(item)){for(var id:ids){var entity=l.getEntity(((CompoundTag)id).getUUID("uuid"));if(entity instanceof ItemEntity actual){NativeOperationJobs.product(l,row,actual.getItem());actual.discard();}}for(int j=i;j<withdrawn.size();j++)NativeOperationJobs.product(l,row,withdrawn.get(j));row.putString("state","world_insertion_blocked");return;}var id=new CompoundTag();id.putUUID("uuid",item.getUUID());ids.add(id);}
        row.put("input_entities",ids);row.putBoolean("running",true);row.putBoolean("started",false);row.putString("state","processing");
    }
    private static boolean matches(List<ItemStack> items,AnimalSpawnerRecipe recipe){if(recipe.ingredients.size()!=items.size())return false;var required=new ArrayList<>(recipe.ingredients);for(var item:items){boolean matched=false;for(var i:List.copyOf(required))if(i.test(item)&&Helper.getIngredientAmount(i)==item.getCount()){required.remove(i);matched=true;break;}if(!matched)return false;}return required.isEmpty();}
}
