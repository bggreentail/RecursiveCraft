package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.*;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.*;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import org.cyclops.evilcraft.RegistryEntries;
import org.cyclops.evilcraft.block.*;
import org.cyclops.evilcraft.blockentity.*;
import org.cyclops.evilcraft.core.blockentity.BlockEntityTankInventory;
import org.cyclops.evilcraft.item.ItemVengeancePickaxe;

/** Routes actual inventory stacks through native ticks, including random output components. */
public final class EvilCraftNativeOperations {
    static boolean valid(ServerLevel l,BlockPos p,String op,ItemStack sample,net.minecraft.resources.ResourceLocation target){return switch(op){case "repair"->l.getBlockEntity(p) instanceof BlockEntityBloodChest&&sample.isDamaged();case "disenchant"->l.getBlockEntity(p) instanceof BlockEntityPurifier t&&removable(sample,false)>0&&curseCapacity(t,sample)&&BlockPurifierConfig.disenchantBlacklist.stream().noneMatch(pattern->net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(sample.getItem()).toString().matches(pattern));case "uncurse"->l.getBlockEntity(p) instanceof BlockEntityPurifier t&&curseCapacity(t,sample)&&removable(sample,true)>0&&!(sample.getItem() instanceof ItemVengeancePickaxe);case "reanimate"->l.getBlockEntity(p) instanceof BlockEntitySpiritReanimator&&(sample.isEmpty()||sample.is(RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE))&&spiritType(sample,target)!=null&&SpawnEggItem.byId(spiritType(sample,target))!=null;case "spirit_loot"->l.getBlockEntity(p) instanceof BlockEntitySpiritFurnace&&(sample.isEmpty()||sample.is(RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE))&&spiritType(sample,target)!=null;case "capture"->l.getBlockEntity(p) instanceof BlockEntityBoxOfEternalClosure box&&!box.hasSpirit();default->false;};}
    private static boolean curseCapacity(BlockEntityPurifier tile,ItemStack sample){return removable(sample,true)*FluidType.BUCKET_VOLUME<=tile.getTank().getCapacity();}
    /** The native curse action debits every removable curse in one step. */
    public static boolean mayPurify(BlockEntityPurifier tile){int curses=removable(tile.getPurifyItem(),true);return curses==0||tile.getPurifyItem().getItem() instanceof ItemVengeancePickaxe||tile.getTank().getFluidAmount()>=curses*FluidType.BUCKET_VOLUME;}
    static int removable(ItemStack stack,boolean curses){var e=stack.get(DataComponents.ENCHANTMENTS);return e==null?0:(int)e.keySet().stream().filter(h->!BlockPurifierConfig.isEnchantmentBlacklisted(h)&&(!curses||h.is(EnchantmentTags.CURSE))).count();}
    static void advance(ServerPlayer p,IGrid grid,ServerLevel l,BlockPos pos,CompoundTag row){
        if(row.getString("operation").equals("capture")){EvilCraftSoulCapture.advance(p,grid,l,pos,row);return;}
        if(row.getBoolean("cancel")&&row.contains("capture_site")){var child=BlockPos.of(row.getLong("capture_site"));if(!NativeOperationJobs.cancel(p,grid,l,child)){row.putString("state","returning_capture_supply");return;}row.remove("capture_site");}
        if(!(l.getBlockEntity(pos) instanceof BlockEntityTankInventory tile)){row.putString("state","machine_changed");return;}
        if(row.getBoolean("custody_lost")){row.putString("state","machine_materials_changed");return;}
        var inv=tile.getInventory();String op=row.getString("operation");int slot=op.equals("reanimate")||op.equals("spirit_loot")?1:0;
        if(row.getBoolean("running")){
            if(!matches(l,row,"expected",inv.getItem(slot))){row.putBoolean("custody_lost",true);row.putString("state","machine_materials_changed");return;}
            if(op.equals("reanimate")&&!row.getBoolean("native_finished")&&!row.getBoolean("cancel")&&!prepareReanimationEgg(p,grid,l,tile,row))return;
            boolean done=row.getBoolean("native_finished")||op.equals("repair")&&!inv.getItem(slot).isDamaged()||op.equals("disenchant")&&removable(inv.getItem(slot),false)==0||op.equals("uncurse")&&removable(inv.getItem(slot),true)==0;
            if(op.equals("disenchant")&&!inv.getItem(1).isEmpty()&&!inv.getItem(1).is(RegistryEntries.ITEM_BLOOK)){
                if(!matches(l,row,"additional",inv.getItem(1))){row.putBoolean("custody_lost",true);return;}NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(1));row.put("additional",new CompoundTag());
            }
            if(done||row.getBoolean("cancel")){
                NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(slot));
                if(op.equals("disenchant")&&matches(l,row,"additional",inv.getItem(1)))NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(1));
                if(op.equals("reanimate"))for(int s:new int[]{2,3}){String key=s==2?"egg":"produced";if(!matches(l,row,key,inv.getItem(s))){row.putBoolean("custody_lost",true);return;}NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(s));}
                if(op.equals("spirit_loot"))for(int s:BlockEntitySpiritFurnace.SLOTS_DROP){if(!matches(l,row,"drop_"+s,inv.getItem(s))){row.putBoolean("custody_lost",true);return;}NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(s));}
                tile.setChanged();if(done)NativeOperationJobs.frameDone(row);else row.putBoolean("running",false);row.remove("native_finished");row.remove("expected");
                if(!refundBlood(p,grid,l,tile,row)){row.putString("state","network_full");return;}
            }else{if(op.equals("disenchant")&&inv.getItem(1).isEmpty()){var book=NativeOperationJobs.take(p,grid,l,RegistryEntries.ITEM_BLOOK.get().getDefaultInstance());if(book.isEmpty()){row.putString("state","waiting_blook");return;}inv.setItem(1,book);row.put("additional",book.save(l.registryAccess()));}supplyBlood(p,grid,l,tile,row);row.putString("state","processing");return;}
        }
        if(!refundBlood(p,grid,l,tile,row)){row.putString("state","network_full");return;}
        if(row.getBoolean("cancel")||row.getInt("done")>=row.getInt("requested")){NativeOperationJobs.finished(p,grid,l,row);return;}
        var sample=ItemStack.parseOptional(l.registryAccess(),row.getCompound("sample"));var target=net.minecraft.resources.ResourceLocation.parse(row.getString("recipe"));if(!valid(l,pos,op,sample,target)){row.putString("state","native_input_unavailable");return;}
        if(!inv.getItem(slot).isEmpty()||op.equals("repair")&&java.util.stream.IntStream.range(0,BlockEntityBloodChest.SLOTS_CHEST).anyMatch(s->!inv.getItem(s).isEmpty())||tile instanceof BlockEntityPurifier&&(!inv.getItem(0).isEmpty()||!inv.getItem(1).isEmpty())){row.putString("state","machine_materials_blocked");return;}
        if(tile instanceof BlockEntitySpiritFurnace furnace&&(!furnace.canWork()||java.util.Arrays.stream(BlockEntitySpiritFurnace.SLOTS_DROP).anyMatch(s->!inv.getItem(s).isEmpty()))){row.putString("state","machine_materials_blocked");return;}
        if(tile instanceof BlockEntitySpiritReanimator&&(!inv.getItem(2).isEmpty()||!inv.getItem(3).isEmpty())){row.putString("state","machine_materials_blocked");return;}
        var extras=new LinkedHashMap<Integer,ItemStack>();if(op.equals("disenchant"))extras.put(1,RegistryEntries.ITEM_BLOOK.get().getDefaultInstance());if(op.equals("reanimate"))extras.put(BlockEntitySpiritReanimator.SLOT_EGG,Items.EGG.getDefaultInstance());
        for(var s:extras.values())if(AeStorageAccess.extract(grid,AeStorageAccess.key(CraftResource.exactItem(s),l.registryAccess()),1,true,p)!=1){row.putString("state","waiting_inputs");return;}
        ItemStack choice=sample;
        if(op.equals("reanimate")||op.equals("spirit_loot")){
            choice=ItemStack.EMPTY;for(var stock:AeStorageAccess.snapshotStacks(grid))if(sameSpirit(sample,stock.key(),target)){choice=stock.key().copyWithCount(1);break;}
            if(choice.isEmpty()){EvilCraftSoulCapture.requestSupply(p,grid,l,pos,row,sample,net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(spiritType(sample,target)));row.putString("state","waiting_captured_spirit");return;}
        }
        var input=NativeOperationJobs.take(p,grid,l,choice);if(input.isEmpty()){row.putString("state","waiting_inputs");return;}
        var withdrawn=new LinkedHashMap<Integer,ItemStack>();for(var e:extras.entrySet()){var actual=NativeOperationJobs.take(p,grid,l,e.getValue());if(actual.isEmpty()){NativeOperationJobs.product(l,row,input);withdrawn.values().forEach(s->NativeOperationJobs.product(l,row,s));row.putString("state","inputs_changed");return;}withdrawn.put(e.getKey(),actual);}
        inv.setItem(slot,input);row.put("expected",input.save(l.registryAccess()));withdrawn.forEach((s,stack)->{inv.setItem(s,stack);row.put(s==2?"egg":"additional",stack.save(l.registryAccess()));});
        row.put("produced",new CompoundTag());for(int s:BlockEntitySpiritFurnace.SLOTS_DROP)row.put("drop_"+s,new CompoundTag());row.putBoolean("running",true);row.putString("state","processing");tile.setChanged();supplyBlood(p,grid,l,tile,row);
    }
    static boolean matches(ServerLevel l,CompoundTag row,String key,ItemStack stack){return ItemStack.matches(stack,ItemStack.parseOptional(l.registryAccess(),row.getCompound(key)));}
    /** Recover only the tracked legacy input; never replace a player's unowned slot stack. */
    private static boolean prepareReanimationEgg(ServerPlayer p,IGrid grid,ServerLevel l,BlockEntityTankInventory tile,CompoundTag row){
        var inv=tile.getInventory();int slot=BlockEntitySpiritReanimator.SLOT_EGG;
        if(!matches(l,row,"egg",inv.getItem(slot))){row.putBoolean("custody_lost",true);row.putString("state","machine_materials_changed");return false;}
        var egg=inv.getItem(slot);
        if(egg.is(RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE)){
            NativeOperationJobs.product(l,row,inv.removeItemNoUpdate(slot));row.put("egg",new CompoundTag());tile.setChanged();
        }else if(!egg.isEmpty()&&!egg.is(Items.EGG)){
            row.putBoolean("custody_lost",true);row.putString("state","machine_materials_changed");return false;
        }
        if(inv.getItem(slot).isEmpty()){
            var actual=NativeOperationJobs.take(p,grid,l,Items.EGG.getDefaultInstance());
            if(actual.isEmpty()){row.putString("state","waiting_inputs");return false;}
            inv.setItem(slot,actual);row.put("egg",actual.save(l.registryAccess()));tile.setChanged();
        }
        return true;
    }
    /** Called from native action HEAD, so manual replacements do not become owned outputs. */
    public static boolean before(BlockEntity block,int slot){if(!(block.getLevel() instanceof ServerLevel l)||!(block instanceof BlockEntityTankInventory t))return false;var row=NativeOperationJobs.get(l.getServer()).entry(l,block.getBlockPos());if(row==null||!row.getBoolean("running")||row.getBoolean("custody_lost"))return false;String op=row.getString("operation");int ownedSlot=op.equals("reanimate")||op.equals("spirit_loot")?1:0;if(slot!=ownedSlot)return false;boolean same=matches(l,row,"expected",t.getInventory().getItem(slot));if(op.equals("disenchant"))same&=matches(l,row,"additional",t.getInventory().getItem(1));if(op.equals("reanimate"))same&=matches(l,row,"egg",t.getInventory().getItem(2))&&matches(l,row,"produced",t.getInventory().getItem(3));if(op.equals("spirit_loot"))for(int s:BlockEntitySpiritFurnace.SLOTS_DROP)same&=matches(l,row,"drop_"+s,t.getInventory().getItem(s));if(!same)row.putBoolean("custody_lost",true);return same&&(!op.equals("reanimate")||t.getInventory().getItem(BlockEntitySpiritReanimator.SLOT_EGG).is(Items.EGG));}
    public static boolean stopped(BlockEntity block){if(!(block.getLevel() instanceof ServerLevel l))return false;var row=NativeOperationJobs.get(l.getServer()).entry(l,block.getBlockPos());return row!=null&&row.getBoolean("running")&&row.getBoolean("native_finished");}
    /** Native canWork only checks nonempty; block legacy boxes before any blood/egg debit. */
    public static boolean mayReanimate(BlockEntitySpiritReanimator tile){if(!(tile.getLevel() instanceof ServerLevel l))return true;var row=NativeOperationJobs.get(l.getServer()).entry(l,tile.getBlockPos());return row==null||!row.getBoolean("running")||!row.getString("operation").equals("reanimate")||tile.getInventory().getItem(BlockEntitySpiritReanimator.SLOT_EGG).is(Items.EGG);}
    private static net.minecraft.world.entity.EntityType<?> spiritType(ItemStack sample,net.minecraft.resources.ResourceLocation target){return sample.is(RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE)&&sample.has(RegistryEntries.COMPONENT_BOX_SPIRIT_DATA)?BlockBoxOfEternalClosure.getSpiritTypeWithFallbackSpirit(sample):net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(target).orElse(null);}
    private static boolean sameSpirit(ItemStack sample,ItemStack candidate,net.minecraft.resources.ResourceLocation target){return candidate.is(RegistryEntries.ITEM_BOX_OF_ETERNAL_CLOSURE)&&candidate.has(RegistryEntries.COMPONENT_BOX_SPIRIT_DATA)&&spiritType(sample,target)==BlockBoxOfEternalClosure.getSpiritTypeWithFallbackSpirit(candidate)&&(sample.isEmpty()||BlockBoxOfEternalClosure.getPlayerId(sample).equals(BlockBoxOfEternalClosure.getPlayerId(candidate)));}
    public static void after(BlockEntity block,int slot,boolean owned,boolean finished){if(!owned||!(block.getLevel() instanceof ServerLevel l)||!(block instanceof BlockEntityTankInventory t))return;var row=NativeOperationJobs.get(l.getServer()).entry(l,block.getBlockPos());if(row==null)return;var inv=t.getInventory();var actual=inv.getItem(slot);row.put("expected",actual.isEmpty()?new CompoundTag():actual.save(l.registryAccess()));if(t instanceof BlockEntityPurifier){var s=inv.getItem(1);row.put("additional",s.isEmpty()?new CompoundTag():s.save(l.registryAccess()));}if(t instanceof BlockEntitySpiritReanimator)for(int s:new int[]{2,3}){var stack=inv.getItem(s);row.put(s==2?"egg":"produced",stack.isEmpty()?new CompoundTag():stack.save(l.registryAccess()));}if(t instanceof BlockEntitySpiritFurnace)for(int s:BlockEntitySpiritFurnace.SLOTS_DROP){var stack=inv.getItem(s);row.put("drop_"+s,stack.isEmpty()?new CompoundTag():stack.save(l.registryAccess()));}if(finished)row.putBoolean("native_finished",true);int used=Math.max(0,row.getInt("tank_before")-t.getTank().getFluidAmount());row.putLong("blood_used",row.getLong("blood_used")+used);row.putInt("blood_owned",Math.max(0,row.getInt("blood_owned")-used));row.putInt("tank_before",t.getTank().getFluidAmount());NativeOperationJobs.get(l.getServer()).setDirty();}
    static void supplyBlood(ServerPlayer p,IGrid grid,ServerLevel l,BlockEntityTankInventory tile,CompoundTag row){var tank=tile.getTank();if(!tank.isEmpty()&&tank.getFluid().getFluid()!=RegistryEntries.FLUID_BLOOD.get()){row.putString("state","wrong_fluid");return;}int room=tank.getCapacity()-tank.getFluidAmount();if(room>0){var blood=CraftResource.fluid(RegistryEntries.FLUID_BLOOD.get());var key=AeStorageAccess.key(blood,l.registryAccess());long available=AeStorageAccess.extract(grid,key,room,true,p);if(available>0){int n=(int)AeStorageAccess.extract(grid,key,available,false,p);int accepted=tank.fill(new FluidStack(RegistryEntries.FLUID_BLOOD,n),IFluidHandler.FluidAction.EXECUTE);row.putInt("blood_owned",row.getInt("blood_owned")+accepted);if(n>accepted)AeStorageAccess.insert(grid,key,n-accepted,false,p);}}row.putInt("tank_before",tank.getFluidAmount());tile.setChanged();}
    static boolean refundBlood(ServerPlayer p,IGrid grid,ServerLevel l,BlockEntityTankInventory tile,CompoundTag row){int amount=Math.min(tile.getTank().getFluidAmount(),row.getInt("blood_owned"));if(amount>0){long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.fluid(RegistryEntries.FLUID_BLOOD.get()),l.registryAccess()),amount,false,p);tile.getTank().drain((int)n,IFluidHandler.FluidAction.EXECUTE);row.putInt("blood_owned",amount-(int)n);tile.setChanged();if(n<amount)return false;}row.putInt("blood_owned",0);return true;}
    private EvilCraftNativeOperations(){}
}
