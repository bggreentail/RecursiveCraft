package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity;
import com.stal111.forbidden_arcanus.common.block.entity.forge.ritual.result.UpgradeTierResult;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.minecraft.ForbiddenArcanusRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Native transmutation and forge upgrades, with actual input components and result receipts. */
public final class ForbiddenArcanusNativeOperation {
    static boolean valid(ServerLevel l,BlockPos p,ResourceLocation id,ItemStack sample){return l.getBlockEntity(p) instanceof HephaestusForgeBlockEntity&&l.registryAccess().lookupOrThrow(FARegistries.RITUAL).get(ResourceKey.create(FARegistries.RITUAL,id)).filter(h->sample.isEmpty()||h.value().mainIngredient().test(sample)).isPresent();}
    static void advance(ServerPlayer player,IGrid grid,ServerLevel l,BlockPos pos,CompoundTag row){
        if(!(l.getBlockEntity(pos) instanceof HephaestusForgeBlockEntity forge)){row.putString("state","machine_changed");return;}
        if(row.getBoolean("running")){
            if(forge.getRitualManager().isRitualActive()){row.putString("state",row.getBoolean("cancel")?"finishing_native_operation":"processing");return;}
            if(!row.getBoolean("native_finished")){row.putString("state","native_operation_interrupted");return;}
            var actual=forge.getStack(HephaestusForgeBlockEntity.MAIN_SLOT);var expected=ItemStack.parseOptional(l.registryAccess(),row.getCompound("native_output"));
            if(!ItemStack.matches(actual,expected)){row.putString("state","machine_materials_changed");return;}
            NativeOperationJobs.product(l,row,actual);forge.setStack(HephaestusForgeBlockEntity.MAIN_SLOT,ItemStack.EMPTY);NativeOperationJobs.frameDone(row);row.remove("native_finished");
            if(row.getBoolean("native_failed")){row.putString("state","native_ritual_failed");row.putBoolean("cancel",true);}
        }
        if(row.getBoolean("cancel")||row.getInt("done")>=row.getInt("requested")){if(!ForbiddenArcanusEssenceSupply.reclaim(player,grid,l,pos)){row.putString("state","network_full");return;}NativeOperationJobs.finished(player,grid,l,row);return;}
        var id=ResourceLocation.parse(row.getString("recipe"));var nativeHolder=l.registryAccess().lookupOrThrow(FARegistries.RITUAL).get(ResourceKey.create(FARegistries.RITUAL,id)).orElse(null);if(nativeHolder==null){row.putString("state","recipe_unavailable");return;}
        var sample=ItemStack.parseOptional(l.registryAccess(),row.getCompound("sample"));var ingredients=new ArrayList<net.minecraft.world.item.crafting.Ingredient>();ingredients.add(nativeHolder.value().mainIngredient());for(var input:nativeHolder.value().inputs())for(int n=0;n<input.amount();n++)ingredients.add(input.ingredient());
        var selected=new ArrayList<CraftResource>();var amounts=new HashMap<CraftResource,Long>();
        for(int i=0;i<ingredients.size();i++){var ingredient=ingredients.get(i);ItemStack choice=ItemStack.EMPTY;for(var stock:AeStorageAccess.snapshotStacks(grid)){var key=CraftResource.exactItem(stock.key());if(ingredient.test(stock.key())&&(i!=0||sample.isEmpty()||ItemStack.isSameItemSameComponents(sample,stock.key()))&&stock.amount()>amounts.getOrDefault(key,0L)){choice=stock.key();break;}}if(choice.isEmpty()){row.putString("state","waiting_inputs");return;}var key=CraftResource.exactItem(choice);selected.add(key);amounts.merge(key,1L,Long::sum);}
        var main=selected.getFirst().itemStack(l.registryAccess());var output=nativeHolder.value().result().getResultItem(main);var icon=output.isEmpty()?main:output;
        var holder=new RecipeHolder<>(id,new ForbiddenArcanusRecipes.RitualRecipe(nativeHolder,icon.copy()));
        var spec=new RecipeSpec<>(id.toString(),CraftResource.exactItem(icon),Math.max(1,icon.getCount()),selected.stream().map(r->new RecipeSpec.IngredientSpec<>(List.of(r),1)).toList());
        boolean previous=NativeOperationJobs.FEED.get();NativeOperationJobs.FEED.set(true);MachineExecutor.FeedResult fed;try{fed=MachineExecutor.feedBatch(player,grid,NativeOperationJobs.binding(player,l,pos,row),holder,spec,spec.output(),selected,1);}finally{NativeOperationJobs.FEED.set(previous);}if(!fed.success()){row.putString("state",fed.message());return;}row.putBoolean("running",true);row.putString("state","processing");
    }
    public static void finished(ServerLevel l,BlockPos pos,ItemStack result,boolean success){if(l==null)return;var row=NativeOperationJobs.get(l.getServer()).entry(l,pos);if(row==null||!row.getBoolean("running")||!row.getString("operation").equals("ritual"))return;row.put("native_output",result.isEmpty()?new CompoundTag():result.copy().save(l.registryAccess()));row.putBoolean("native_finished",true);row.putBoolean("native_failed",!success);if(success){var id=ResourceLocation.parse(row.getString("recipe"));var ritual=l.registryAccess().lookupOrThrow(FARegistries.RITUAL).get(ResourceKey.create(FARegistries.RITUAL,id)).orElse(null);if(ritual!=null&&ritual.value().result() instanceof UpgradeTierResult){row.putBoolean("native_upgrade",true);row.putString("block",BuiltInRegistries.BLOCK.getKey(l.getBlockState(pos).getBlock()).toString());}}NativeOperationJobs.get(l.getServer()).setDirty();}
    private ForbiddenArcanusNativeOperation(){}
}
