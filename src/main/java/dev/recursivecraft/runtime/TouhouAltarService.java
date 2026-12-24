package dev.recursivecraft.runtime;

import com.github.tartaricacid.touhoulittlemaid.crafting.AltarRecipe;
import dev.recursivecraft.data.CraftlineSavedData;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.network.TouhouAltarPayloads.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-authoritative special entry. All requests use the connector binding's owner and AE anchor. */
public final class TouhouAltarService {
    public static void handle(ServerPlayer player,Action action) {
        var level=player.serverLevel();var clicked=BlockPos.of(action.position());
        if(!level.isLoaded(clicked)||player.blockPosition().distSqr(clicked)>64||!TouhouAltarAccess.supports(level,clicked))return;
        var pos=TouhouAltarAccess.primary(level,clicked);var data=CraftlineSavedData.get(player.server);
        var anchor=TerminalService.linkedAnchor(player).orElse(null);
        var binding=anchor==null?data.bindingAt(level.dimension(),pos):BindingService.bindingAt(player.server,data,anchor,level.dimension(),pos);
        String error="";var entries=new ArrayList<Entry>();
        var network=binding==null?null:AeNetworkLink.resolve(player.server,binding.networkAnchor()).orElse(null);
        if(binding==null)error="error.recursivecraft.machine_not_bound";
        else if(network==null||!AeNetworkLink.canAccess(player,network.grid()))error="error.recursivecraft.network_offline";
        else if(!level.mayInteract(player,pos))error="error.recursivecraft.network_permission";
        else {
            if(action.action().equals("start")) {
                var id=ResourceLocation.tryParse(action.recipe());var holder=id==null?null:level.getRecipeManager().byKey(id).orElse(null);
                if(holder==null||!(holder.value() instanceof AltarRecipe recipe)||recipe.isItemCraft()||action.count()<1||action.count()>1024)error="order.recursivecraft.recipe_unavailable";
                else {
                    error=TouhouAltarAccess.gate(player,level,pos,recipe);
                    if(error.isEmpty()&&TouhouAltarAccess.power(player)<recipe.getPower()*action.count())error="order.recursivecraft.touhou_insufficient_power";
                    if(error.isEmpty()&&TouhouAltarAccess.sample(level,id,player.getMainHandItem())==null)error="order.recursivecraft.touhou_actual_film_required";
                    if(error.isEmpty()&& !NativeOperationJobs.start(player,network.grid(),binding,"altar",id,player.getMainHandItem(),action.count()))error="order.recursivecraft.machine_materials_blocked";
                }
            } else if(action.action().equals("cancel"))NativeOperationJobs.cancel(player,network.grid(),level,pos);
            for(var holder:level.getRecipeManager().getOrderedRecipes())if(holder.value() instanceof AltarRecipe r&&!r.isItemCraft()&&r.getIngredients().size()<=6&&!r.getIngredients().isEmpty()&&entries.size()<64) {
                String type=r.getEntityType().toString();var icon=type.equals("minecraft:lightning_bolt")?Items.LIGHTNING_ROD.getDefaultInstance():type.equals("touhou_little_maid:maid")?com.github.tartaricacid.touhoulittlemaid.init.InitItems.FILM.get().getDefaultInstance():type.equals("touhou_little_maid:box")?Items.CHEST.getDefaultInstance():r.getResult().copy();
                String name=type.equals("minecraft:lightning_bolt")?"召雷":type.equals("touhou_little_maid:maid")?"复活女仆":type.equals("touhou_little_maid:box")?"生成箱装女仆":r.getLangKey();
                var ingredients=r.getIngredients().stream().map(i->i.getItems().length==0?ItemStack.EMPTY:i.getItems()[0].copyWithCount(1)).toList();
                entries.add(new Entry(holder.id().toString(),name,icon,r.getPower(),ingredients));
            }
        }
        var row=NativeOperationJobs.get(player.server).entry(level,pos);if(row!=null&&!row.getUUID("owner").equals(player.getUUID()))row=null;boolean busy=row!=null&&!row.getBoolean("completed");
        String status=error;
        if(error.isEmpty()&&row!=null){var value=row.getString("state");status=value.startsWith("order.recursivecraft.")?value:row.getInt("done")+"/"+row.getInt("requested")+" "+stateName(value);}
        PacketDistributor.sendToPlayer(player,new State(clicked.asLong(),TouhouAltarAccess.power(player),List.copyOf(entries),status,busy));
    }
    private static String stateName(String value){return switch(value){case "complete"->"已完成";case "cancelled"->"已取消";case "waiting_inputs"->"缺少材料";case "touhou_actual_film_required"->"请主手持有记录女仆数据的胶片创建作业";case "native_operation_interrupted"->"原生执行中断，请检查现场";case "native_recipe_priority"->"原生实际优先配方不一致";default->net.minecraft.network.chat.Component.translatable(value).getString();};}
}
