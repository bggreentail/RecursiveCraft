package dev.recursivecraft.command;

import dev.recursivecraft.replenishment.*;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** A recovery entry point, not an automatic duplication/loss compensation button. */
@EventBusSubscriber(modid="recursivecraft")
public final class ReplenishmentCommands {
    private ReplenishmentCommands() {}
    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("recursivecraft").then(Commands.literal("replenishment")
            .requires(s->s.hasPermission(2))
            .then(Commands.literal("audit").executes(ctx->{
                var s=ctx.getSource();var data=ReplenishmentSavedData.get(s.getServer());
                s.sendSuccess(()->Component.literal("检查点："+ReplenishmentJournal.path(s.getServer())+"；仅核对，不移动物品"),false);
                if((!data.unresolved.isEmpty()||!data.unresolvedSupplies.isEmpty()))s.sendSuccess(()->Component.literal("存在 "+(data.unresolved.size()+data.unresolvedSupplies.size())+" 条无法解析的原始规则，NBT 完整保留；恢复对应模组/组件后再重启核对。"),false);
                try{var journal=new ReplenishmentJournal(ReplenishmentJournal.path(s.getServer()));s.sendSuccess(()->Component.literal("待核对玩家："+journal.pending()+" / "+data.frozen),false);}catch(Exception failure){s.sendFailure(Component.literal(failure.getMessage()));return 0;}
                for(var r:data.rules)if(data.frozen.contains(r.owner)||!r.escrow.isEmpty())s.sendSuccess(()->Component.literal("规则 "+r.id+" 玩家 "+r.owner+" 网络 "+r.network+" revision "+r.demand.revision+" 已交付 "+r.demand.delivered+" 托管 "+r.escrow+" 转移 "+r.transfer),false);
                for(var r:data.supplies)if(data.frozen.contains(r.owner)||!r.escrow.isEmpty())s.sendSuccess(()->Component.literal("供货 "+r.id+" 玩家 "+r.owner+" 网络 "+r.network+" 槽位 "+r.destination+" revision "+r.revision+" 托管 "+r.escrow),false);
                return 1;
            }))
            .then(Commands.literal("accept_checkpoint_after_manual_audit").executes(ctx->{
                var s=ctx.getSource();var server=s.getServer();var data=ReplenishmentSavedData.get(server);
                try {
                    var journal=new ReplenishmentJournal(ReplenishmentJournal.path(server));
                    if((!data.unresolved.isEmpty()||!data.unresolvedSupplies.isEmpty())){s.sendFailure(Component.literal("仍有无法解析的托管/规则，先恢复对应模组与组件；不能直接接受检查点。"));return 0;}
                    if(journal.pending().isEmpty()&&data.frozen.isEmpty()){s.sendFailure(Component.literal("没有待核对检查点"));return 0;}
                    // The operator explicitly accepts CURRENT ownership after inspecting/restoring assets.
                    // All demands remain paused; no item is generated, erased, or presumed delivered here.
                    var owners=new java.util.HashSet<>(journal.pending());owners.addAll(data.frozen);
                    for(var r:data.rules)if(owners.contains(r.owner)){r.demand.enabled=false;r.demand.revision++;r.demand.state="paused";}
                    for(var r:data.supplies)if(owners.contains(r.owner)){r.enabled=false;r.revision++;r.state="paused";}
                    data.frozen.clear();data.setDirty();ReplenishmentCheckpoint.saveAndVerify(server,data,owners,java.util.List.of());
                    journal.complete();ReplenishmentService.resetJournal(server);
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Operator {} accepted replenishment checkpoint after manual audit for {}",s.getTextName(),owners);
                    s.sendSuccess(()->Component.literal("已接受人工核对后的当前存档。所有受影响规则保持暂停；请逐条恢复。"),true);return 1;
                } catch(Exception failure){s.sendFailure(Component.literal("仍保持待核对："+failure.getMessage()));return 0;}
            }))));
    }
}
