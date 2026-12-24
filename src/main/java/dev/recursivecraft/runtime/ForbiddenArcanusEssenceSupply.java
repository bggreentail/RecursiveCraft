package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity;
import com.stal111.forbidden_arcanus.common.block.entity.forge.essence.*;
import com.stal111.forbidden_arcanus.core.registry.FARegistries;

/** Supplies real native inputs. The forge's own tick remains the only essence converter. */
public final class ForbiddenArcanusEssenceSupply {
    private static final String TAG="recursivecraft_essence_supply";
    static boolean prepare(ServerPlayer player,IGrid grid,MachineBinding binding,EssencesDefinition required){
        var level=player.server.getLevel(binding.dimension());var forge=(HephaestusForgeBlockEntity)level.getBlockEntity(binding.position());
        if(NativeSoulCapture.pending(player.server,level,binding.position())){NativeSoulCapture.advance(player,grid,level,binding.position());return false;}
        boolean ready=true;
        for(var type:EssenceType.values()){
            int missing=required.get(type)-forge.getEssenceManager().getEssence(type);int slot=HephaestusForgeBlockEntity.SLOT_FROM_ESSENCE_TYPE_MAP.get(type);
            if(missing<=0){if(!returnOwned(player,grid,forge,slot))ready=false;continue;}
            ready=false;var current=forge.getStack(slot);var inputs=level.registryAccess().lookupOrThrow(FARegistries.FORGE_INPUT).listElements().map(h->h.value()).toList();
            if(!current.isEmpty()){if(inputs.stream().anyMatch(i->i.canInput(type,current)))continue;if(!returnOwned(player,grid,forge,slot)||!forge.getStack(slot).isEmpty())continue;}
            ItemStack chosen=ItemStack.EMPTY;
            for(var entry:AeStorageAccess.snapshotStacks(grid)){
                var stack=entry.key();var input=inputs.stream().filter(i->i.canInput(type,stack)).findFirst().orElse(null);
                if(input!=null&&input.getMaxInputValue(stack.copy(),level.random).amount()>0){chosen=stack.copyWithCount(1);break;}
            }
            if(chosen.isEmpty()){
                if(type==EssenceType.SOULS)NativeSoulCapture.begin(player,grid,binding);
                continue;
            }
            var key=AeStorageAccess.key(CraftResource.exactItem(chosen),level.registryAccess());if(AeStorageAccess.extract(grid,key,1,false,player)!=1)continue;
            // Public native setter triggers data-cache updates; native tick consumes this exact stack.
            forge.setStack(slot,chosen);var row=new CompoundTag();row.putUUID("owner",player.getUUID());row.put("expected",chosen.save(level.registryAccess()));forge.getPersistentData().getCompound(TAG).put(Integer.toString(slot),row);
            if(!forge.getPersistentData().contains(TAG)) {var rows=new CompoundTag();rows.put(Integer.toString(slot),row);forge.getPersistentData().put(TAG,rows);}forge.setChanged();
        }
        return ready;
    }
    static boolean reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos){var f=(HephaestusForgeBlockEntity)level.getBlockEntity(pos);for(var slot:HephaestusForgeBlockEntity.SLOT_FROM_ESSENCE_TYPE_MAP.values())if(!returnOwned(player,grid,f,slot))return false;return NativeSoulCapture.reclaim(player,grid,level,pos);}
    private static boolean returnOwned(ServerPlayer player,IGrid grid,HephaestusForgeBlockEntity forge,int slot){
        var rows=forge.getPersistentData().getCompound(TAG);String name=Integer.toString(slot);var row=rows.getCompound(name);
        if(!row.hasUUID("owner")||!row.getUUID("owner").equals(player.getUUID()))return true;
        var actual=forge.getStack(slot);var expected=ItemStack.parseOptional(player.registryAccess(),row.getCompound("expected"));
        if(!ItemStack.matches(actual,expected)){rows.remove(name);forge.setChanged();return true;} // Manual edits revoke custody.
        if(actual.isEmpty()){rows.remove(name);forge.setChanged();return true;}
        var key=AeStorageAccess.key(CraftResource.exactItem(actual),player.registryAccess());long accepted=AeStorageAccess.insert(grid,key,actual.getCount(),false,player);if(accepted>0){actual.shrink((int)accepted);forge.setStack(slot,actual);row.put("expected",actual.isEmpty()?new CompoundTag():actual.save(player.registryAccess()));forge.setChanged();}
        if(!actual.isEmpty())return false;rows.remove(name);return true;
    }
    /** Read-only HEAD check; the RETURN hook records the actual native transition. */
    public static boolean beforeInput(BlockEntity block,int slot,ItemStack stack){var row=block.getPersistentData().getCompound(TAG).getCompound(Integer.toString(slot));return row.hasUUID("owner")&&ItemStack.matches(stack,ItemStack.parseOptional(block.getLevel().registryAccess(),row.getCompound("expected")));}
    public static void afterInput(BlockEntity block,int slot,boolean owned){if(!owned)return;var forge=(HephaestusForgeBlockEntity)block;var row=forge.getPersistentData().getCompound(TAG).getCompound(Integer.toString(slot));var stack=forge.getStack(slot);row.put("expected",stack.isEmpty()?new CompoundTag():stack.save(forge.getLevel().registryAccess()));forge.setChanged();}
    private ForbiddenArcanusEssenceSupply(){}
}
