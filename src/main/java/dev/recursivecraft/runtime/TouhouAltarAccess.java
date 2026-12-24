package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.github.tartaricacid.touhoulittlemaid.crafting.AltarRecipe;
import com.github.tartaricacid.touhoulittlemaid.init.*;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityAltar;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.mixin.TouhouAltarInvoker;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.item.crafting.*;
import net.neoforged.fml.ModList;

/** Optional adapter. Slots and P points remain native; only exact spawn calls issue receipts. */
public final class TouhouAltarAccess {
    private record Scope(ServerLevel level, BlockPos root, CompoundTag job,ResourceLocation expected) {}
    private static final ThreadLocal<Scope> SPAWN = new ThreadLocal<>();
    public static boolean supports(ServerLevel level, BlockPos pos) {
        return level != null && ModList.get().isLoaded("touhou_little_maid") && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof TileEntityAltar;
    }
    public static BlockPos primary(ServerLevel level, BlockPos pos) {
        if (!supports(level,pos)) return pos;
        var altar = (TileEntityAltar) level.getBlockEntity(pos);
        for (var part : altar.getBlockPosList().getData()) if (level.isLoaded(part)
                && level.getBlockEntity(part) instanceof TileEntityAltar other && other.isRender()) return part;
        return pos;
    }
    static List<TileEntityAltar> pillars(ServerLevel level, BlockPos pos) {
        if (!supports(level,pos)) return List.of();
        var root = (TileEntityAltar) level.getBlockEntity(pos);
        var blocks = root.getBlockPosList().getData();
        var slots = root.getCanPlaceItemPosList().getData();
        if (blocks.isEmpty() || blocks.size()>256 || slots.size()!=6 || new HashSet<>(slots).size()!=6
                || !blocks.containsAll(slots) || !blocks.contains(pos)) return List.of();
        int render=0;
        for (var part : blocks) {
            if (!level.isLoaded(part) || !(level.getBlockEntity(part) instanceof TileEntityAltar other)
                    || !other.getBlockPosList().getData().equals(blocks)
                    || !other.getCanPlaceItemPosList().getData().equals(slots)) return List.of();
            if(other.isRender()) render++;
        }
        if(render!=1) return List.of();
        var result = new ArrayList<TileEntityAltar>();
        for(var part:slots) {
            var other=(TileEntityAltar)level.getBlockEntity(part);
            if(!other.isCanPlaceItem())return List.of();
            result.add(other);
        }
        return result;
    }
    public static float power(ServerPlayer player) { return player.getData(InitDataAttachment.POWER_NUM).get(); }
    static ServerPlayer owner(ServerPlayer actor, MachineBinding binding, IGrid grid) {
        return AeNetworkLink.canAccess(actor,grid)?actor:null;
    }
    static MachineExecutor.FeedResult feed(ServerPlayer actor,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec,List<CraftResource> preferred) {
        if(!(holder.value() instanceof AltarRecipe recipe)||!recipe.isItemCraft()||spec==null
                ||!spec.output().equals(CraftResource.item(recipe.getResult()))) return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var level=actor.server.getLevel(binding.dimension());var player=owner(actor,binding,grid);
        if(player==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.touhou_owner_offline");
        String gate=gate(player,level,binding.position(),recipe);
        if(!gate.isEmpty())return gate.equals("order.recursivecraft.touhou_insufficient_power")||gate.equals("order.recursivecraft.recipe_unavailable")
                ?MachineExecutor.FeedResult.fatal(gate):MachineExecutor.FeedResult.retryable(gate);
        var outputs=NativeMachineOutputs.get(actor.server);
        if(outputs.entry(level,binding.position())!=null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        var selected=new ArrayList<ItemStack>();
        if(preferred.size()!=recipe.getIngredients().size())return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        for(int i=0;i<preferred.size();i++) {
            var stack=preferred.get(i).itemStack(level.registryAccess()).copyWithCount(1);
            if(!recipe.getIngredients().get(i).test(stack))return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
            selected.add(stack);
        }
        if(!winner(level,holder,selected))return MachineExecutor.FeedResult.fatal("order.recursivecraft.native_recipe_priority");
        var taken=withdraw(actor,grid,level,selected,null);
        if(taken==null)return MachineExecutor.FeedResult.retryable("order.recursivecraft.missing_materials");
        outputs.begin(actor,level,binding.position(),binding.position(),List.of(binding.position()),spec.output(),false);
        var row=outputs.entry(level,binding.position());
        execute(player,level,binding.position(),taken,null,row);
        // Even failed/cancelled world insertion consumed native P/materials; never re-feed or refund them.
        row.putBoolean("touhou",true);outputs.setDirty();
        return MachineExecutor.FeedResult.succeeded(recipe.getResult().getCount(),0,1);
    }
    static String gate(ServerPlayer player,ServerLevel level,BlockPos pos,AltarRecipe recipe) {
        var slots=pillars(level,pos);
        if(slots.isEmpty())return "order.recursivecraft.touhou_unformed";
        if(slots.stream().anyMatch(s->!s.getStorageItem().isEmpty()))return "order.recursivecraft.machine_materials_blocked";
        if(slots.stream().anyMatch(s->!level.mayInteract(player,s.getBlockPos())))return "error.recursivecraft.network_permission";
        if(!Float.isFinite(recipe.getPower())||recipe.getPower()<0)return "order.recursivecraft.recipe_unavailable";
        if(power(player)<recipe.getPower())return "order.recursivecraft.touhou_insufficient_power";
        return "";
    }
    static boolean winner(ServerLevel level,RecipeHolder<?> holder,List<ItemStack> items) {
        if(items.isEmpty()||items.size()>6)return false;
        var all=new ArrayList<>(items);while(all.size()<6)all.add(ItemStack.EMPTY);
        return level.getRecipeManager().getRecipeFor(InitRecipes.ALTAR_CRAFTING.get(),CraftingInput.of(6,1,all),level)
                .filter(h->h.id().equals(holder.id())).isPresent();
    }
    private static List<ItemStack> withdraw(ServerPlayer player,IGrid grid,ServerLevel level,List<ItemStack> selected,CompoundTag job) {
        var taken=new ArrayList<ItemStack>();
        for(var stack:selected) {
            ItemStack got=ItemStack.EMPTY;
            if(job!=null&&job.getBoolean("held_input_escrow")) {
                var items=job.getList("items",Tag.TAG_COMPOUND);
                for(int i=0;i<items.size();i++) {
                    var actual=ItemStack.parseOptional(level.registryAccess(),items.getCompound(i));
                    if(ItemStack.isSameItemSameComponents(actual,stack)&&!actual.isEmpty()){got=actual.split(1);if(actual.isEmpty())items.remove(i);else items.set(i,actual.save(level.registryAccess()));job.putBoolean("held_input_escrow",false);break;}
                }
            }
            if(got.isEmpty())got=NativeOperationJobs.take(player,grid,level,stack);
            if(got.isEmpty()) {
                for(var previous:taken)refund(player,grid,level,previous,job);
                return null;
            }
            taken.add(got);
        }
        return taken;
    }
    private static void refund(ServerPlayer player,IGrid grid,ServerLevel level,ItemStack stack,CompoundTag job) {
        if(job!=null)NativeOperationJobs.product(level,job,stack);
        else {long n=AeStorageAccess.insert(grid,AeStorageAccess.key(CraftResource.exactItem(stack),level.registryAccess()),stack.getCount(),false,player);if(n<stack.getCount())player.getInventory().placeItemBackInInventory(stack.copyWithCount((int)(stack.getCount()-n)));}
    }
    private static void execute(ServerPlayer player,ServerLevel level,BlockPos pos,List<ItemStack> items,CompoundTag job,CompoundTag output) {
        var slots=pillars(level,pos);
        // Public native handlers stage the entire recipe before one real native craft invocation.
        // This prevents a shorter prefix recipe from firing while loading a six-item recipe.
        for(int i=0;i<items.size();i++){slots.get(i).handler.setStackInSlot(0,items.get(i));slots.get(i).refresh();}
        var inventory=slots.stream().map(TileEntityAltar::getStorageItem).toList();
        var winner=level.getRecipeManager().getRecipeFor(InitRecipes.ALTAR_CRAFTING.get(),CraftingInput.of(6,1,inventory),level).orElseThrow();
        var ledger=new ListTag();for(int i=0;i<items.size();i++){var entry=new CompoundTag();entry.putLong("pos",slots.get(i).getBlockPos().asLong());entry.put("stack",items.get(i).save(level.registryAccess()));ledger.add(entry);}
        (job!=null?job:output).put("altar_inputs",ledger);
        SPAWN.set(new Scope(level,pos,job,winner.value().getEntityType()));
        if(job!=null)job.putBoolean("running",true);
        try {((TouhouAltarInvoker)level.getBlockState(pos).getBlock()).recursivecraft$craft(level,slots.getFirst(),player);}
        catch(RuntimeException ex){dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Native Touhou altar operation interrupted at {}",pos,ex);}
        finally {
            SPAWN.remove();
            // Native attachment has no automatic network sync. Update the real owner's native HUD too.
            if(player.server.getPlayerList().getPlayer(player.getUUID())==player)
                com.github.tartaricacid.touhoulittlemaid.network.NetworkHandler.sendToClientPlayer(
                    new com.github.tartaricacid.touhoulittlemaid.network.message.SyncDataPackage(power(player),player.getData(InitDataAttachment.MAID_NUM).get()),player);
        }
        if(output!=null&&!output.getBoolean("finished"))output.putBoolean("native_failed",true);
    }
    /** Called only by original native spawn calls. Ordinary manual crafting has no active scope. */
    public static boolean add(ServerLevel level,Entity entity,boolean passengers) {
        var scope=SPAWN.get();
        if(scope!=null&&scope.level()==level&&scope.job()==null&&entity instanceof ItemEntity
                &&NativeMachineOutputs.capture(level,scope.root(),entity))return true;
        boolean added=passengers?level.tryAddFreshEntityWithPassengers(entity):level.addFreshEntity(entity);
        if(added)recordWorldSpawn(level,entity);
        return added;
    }
    public static void recordWorldSpawn(ServerLevel level,Entity entity) {
        var scope=SPAWN.get();
        if(scope!=null&&scope.level()==level&&scope.job()!=null&&BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).equals(scope.expected())) {
            var row=scope.job();row.putUUID("spawned_entity",entity.getUUID());row.putString("spawned_type",BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());row.putBoolean("native_finished",true);
            var children=new ListTag();entity.getPassengers().forEach(e->{var child=new CompoundTag();child.putUUID("uuid",e.getUUID());children.add(child);});row.put("passengers",children);NativeOperationJobs.get(level.getServer()).setDirty();
        }
    }
    public static boolean valid(ServerLevel level,BlockPos pos,ResourceLocation id) {
        return supports(level,pos)&&!pillars(level,pos).isEmpty()&&level.getRecipeManager().byKey(id)
                .filter(h->h.value() instanceof AltarRecipe r&&!r.isItemCraft()&&r.getIngredients().size()<=6&&!r.getIngredients().isEmpty()).isPresent();
    }
    static ItemStack sample(ServerLevel level,ResourceLocation id,ItemStack held) {
        var recipe=(AltarRecipe)level.getRecipeManager().byKey(id).orElseThrow().value();
        boolean film=recipe.getIngredients().stream().flatMap(i->Arrays.stream(i.getItems())).anyMatch(s->s.getItem() instanceof com.github.tartaricacid.touhoulittlemaid.item.ItemFilm);
        if(!film)return ItemStack.EMPTY;
        return held.getItem() instanceof com.github.tartaricacid.touhoulittlemaid.item.ItemFilm&&held.has(InitDataComponent.MAID_INFO)?held.copyWithCount(1):null;
    }
    static void advance(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos,CompoundTag row) {
        if(row.getBoolean("cancel")||row.getInt("done")>=row.getInt("requested")){reclaimStaged(player,grid,level,row);NativeOperationJobs.finished(player,grid,level,row);return;}
        var holder=level.getRecipeManager().byKey(ResourceLocation.parse(row.getString("recipe"))).orElse(null);
        if(holder==null||!(holder.value() instanceof AltarRecipe recipe)||recipe.isItemCraft()){row.putString("state","recipe_unavailable");return;}
        if(row.getBoolean("running")){row.putString("state","native_operation_interrupted");return;}
        String gate=gate(player,level,pos,recipe);if(!gate.isEmpty()){row.putString("state",gate);return;}
        var selected=new ArrayList<ItemStack>();var amounts=new HashMap<CraftResource,Long>();
        var sample=ItemStack.parseOptional(level.registryAccess(),row.getCompound("sample"));
        for(var ingredient:recipe.getIngredients()) {
            ItemStack choice=ItemStack.EMPTY;
            // Resurrection always selects the actual film, preserving all maid components.
            boolean film=Arrays.stream(ingredient.getItems()).anyMatch(s->s.getItem() instanceof com.github.tartaricacid.touhoulittlemaid.item.ItemFilm);
            if(film) {
                if(sample.isEmpty()||!ingredient.test(sample)||!sample.has(InitDataComponent.MAID_INFO)){row.putString("state","touhou_actual_film_required");return;}
                choice=sample.copyWithCount(1);
            } else for(var available:AeStorageAccess.snapshotStacks(grid))if(ingredient.test(available.key())) {
                var key=CraftResource.exactItem(available.key());if(available.amount()>amounts.getOrDefault(key,0L)){choice=available.key().copyWithCount(1);break;}
            }
            if(choice.isEmpty()){row.putString("state","waiting_inputs");return;}amounts.merge(CraftResource.exactItem(choice),1L,Long::sum);selected.add(choice);
        }
        if(!winner(level,holder,selected)){row.putString("state","native_recipe_priority");return;}
        var taken=withdraw(player,grid,level,selected,row);if(taken==null){row.putString("state","waiting_inputs");return;}
        row.remove("native_finished");execute(player,level,pos,taken,row,null);
        if(row.getBoolean("native_finished")&&row.getString("spawned_type").equals(recipe.getEntityType().toString())) {
            NativeOperationJobs.frameDone(row);row.remove("native_finished");
            if(row.getInt("done")>=row.getInt("requested"))NativeOperationJobs.finished(player,grid,level,row);
        } else row.putString("state","native_operation_interrupted");
    }
    static Map<CraftResource,Long> inputs(ServerLevel level,BlockPos pos) {
        var result=new LinkedHashMap<CraftResource,Long>();for(var slot:pillars(level,pos))if(!slot.getStorageItem().isEmpty())result.merge(CraftResource.exactItem(slot.getStorageItem()),1L,Long::sum);return result;
    }
    static MachineExecutor.CollectResult collect(ServerPlayer player,IGrid grid,CraftOrder.MachineWait wait,long limit) {
        var level=player.server.getLevel(wait.dimension());var row=NativeMachineOutputs.get(player.server).entry(level,wait.position());
        if(row!=null&&row.getBoolean("native_failed"))return MachineExecutor.CollectResult.failed("order.recursivecraft.touhou_native_interrupted");
        return NativeMachineOutputs.get(player.server).collect(player,grid,level,wait.position(),wait.output(),wait.expectedAmount(),limit);
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos pos) {
        var store=NativeMachineOutputs.get(player.server);var row=store.entry(level,pos);
        if(row==null)return new MachineExecutor.ReclaimResult(inputs(level,pos).isEmpty(),"order.recursivecraft.machine_materials_blocked",0);
        var target=CraftResource.item(ItemStack.parseOptional(level.registryAccess(),row.getCompound("output")));
        if(!row.getUUID("owner").equals(player.getUUID()))return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
        reclaimStaged(player,grid,level,row);
        if(row.getBoolean("native_failed"))row.putBoolean("finished",true);
        var result=store.collect(player,grid,level,pos,target,0,Long.MAX_VALUE);
        return new MachineExecutor.ReclaimResult(store.entry(level,pos)==null,result.message(),result.collected());
    }
    private static void reclaimStaged(ServerPlayer player,IGrid grid,ServerLevel level,CompoundTag row) {
        for(var tag:row.getList("altar_inputs",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)tag;var pos=BlockPos.of(entry.getLong("pos"));
            if(!level.isLoaded(pos)||!(level.getBlockEntity(pos) instanceof TileEntityAltar altar))continue;
            var expected=ItemStack.parseOptional(level.registryAccess(),entry.getCompound("stack"));
            if(!expected.isEmpty()&&ItemStack.isSameItemSameComponents(expected,altar.getStorageItem())&&altar.getStorageItem().getCount()==expected.getCount()){
                var actual=altar.handler.extractItem(0,1,false);altar.refresh();
                var items=row.getList("items",Tag.TAG_COMPOUND);if(!actual.isEmpty())items.add(actual.save(level.registryAccess()));row.put("items",items);
            }
        }
        row.remove("altar_inputs");
    }
}
