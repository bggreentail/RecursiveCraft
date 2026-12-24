package dev.recursivecraft.command;

import com.mojang.brigadier.arguments.*;
import dev.recursivecraft.data.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.runtime.NativeOperationJobs;
import java.util.*;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Explicit native processing requests, separate from ordinary AE item crafting targets. */
@EventBusSubscriber(modid="recursivecraft")
public final class NativeOperationCommands {
    @SubscribeEvent public static void register(RegisterCommandsEvent event){
        var root=Commands.literal("native");
        for(String operation:List.of("repair","disenchant","uncurse","reanimate","spirit_loot","capture","summon","ritual","altar")){
            var task=Commands.literal(operation).then(Commands.argument("machine",BlockPosArgument.blockPos()).then(Commands.argument("recipe_or_entity",net.minecraft.commands.arguments.ResourceLocationArgument.id()).then(Commands.argument("count",IntegerArgumentType.integer(1,1024)).executes(ctx->{
                var player=ctx.getSource().getPlayerOrException();var level=player.serverLevel();var pos=dev.recursivecraft.runtime.TouhouAltarAccess.primary(level,BlockPosArgument.getLoadedBlockPos(ctx,"machine"));if(player.blockPosition().distSqr(pos)>64){ctx.getSource().sendFailure(Component.literal("请在机器 8 格内创建作业。"));return 0;}
                var target=net.minecraft.commands.arguments.ResourceLocationArgument.getId(ctx,"recipe_or_entity");
                var linked=AeNetworkLink.read(player.getOffhandItem()).orElse(null);var registered=CraftlineSavedData.get(player.server).bindingAt(level.dimension(),pos);
                if(linked==null&&registered!=null&&registered.owner().equals(player.getUUID()))linked=registered.networkAnchor();if(linked==null){ctx.getSource().sendFailure(Component.literal("副手持已连接 AE 的连接工具，主手物品作为处理样本；也可使用你已绑定的机器。"));return 0;}
                var network=AeNetworkLink.resolve(player.server,linked).orElse(null);if(network==null||!AeNetworkLink.canAccess(player,network.grid()))return 0;
                var binding=new MachineBinding(UUID.randomUUID(),player.getUUID(),linked,level.dimension(),pos,BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()),Set.of(),Set.of(),List.of(),level.getGameTime());
                boolean started=NativeOperationJobs.start(player,network.grid(),binding,operation,target,player.getMainHandItem(),IntegerArgumentType.getInteger(ctx,"count"));if(started)ctx.getSource().sendSuccess(()->Component.literal("原生作业已建立，领取真实材料并将实际产物返回 AE。"),false);else ctx.getSource().sendFailure(Component.literal("作业未建立：检查机器类型、处理样本、已有作业和原生配方。"));return started?1:0;
            }))));root.then(task);
        }
        for(String action:List.of("status","cancel"))root.then(Commands.literal(action).then(Commands.argument("machine",BlockPosArgument.blockPos()).executes(ctx->{var player=ctx.getSource().getPlayerOrException();var level=player.serverLevel();var pos=dev.recursivecraft.runtime.TouhouAltarAccess.primary(level,BlockPosArgument.getLoadedBlockPos(ctx,"machine"));var row=NativeOperationJobs.get(player.server).entry(level,pos);if(row==null||!row.getUUID("owner").equals(player.getUUID()))return 0;if(action.equals("cancel")){var dimension=ResourceLocation.parse(row.getString("network_dimension"));var anchor=GlobalPos.of(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,dimension),BlockPos.of(row.getLong("network_position")));var network=AeNetworkLink.resolve(player.server,anchor).orElse(null);if(network==null||!AeNetworkLink.canAccess(player,network.grid()))return 0;NativeOperationJobs.cancel(player,network.grid(),level,pos);}ctx.getSource().sendSuccess(()->Component.literal(row.getString("operation")+" "+row.getInt("done")+"/"+row.getInt("requested")+" "+row.getString("state")),false);return 1;})));
        event.getDispatcher().register(Commands.literal("recursivecraft").then(root));
    }
    private NativeOperationCommands(){}
}
