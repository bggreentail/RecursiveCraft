package dev.recursivecraft.runtime;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
public final class ToolBagInteraction {
    private ToolBagInteraction(){}
    public static void onAttack(AttackEntityEvent event){
        if (MimeticChainAttack.isSecondary()) return;
        if(!event.isCanceled()&&event.getTarget() instanceof net.minecraft.world.entity.LivingEntity) {
            ToolCombatGuard.engage(event.getEntity());
            if(event.getEntity() instanceof ServerPlayer p) {
                if (p.getMainHandItem().is(dev.recursivecraft.content.ModContent.MIMETIC_TOOL.get())) {
                    if (!MimeticToolRuntime.select(p,null)) event.setCanceled(true);
                }
                else ToolAutoSwitch.select(p,null);
            }
        }
    }
    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event){
        if(event.getAction()!=PlayerInteractEvent.LeftClickBlock.Action.ABORT&&ToolCombatGuard.active(event.getEntity())) {
            event.setCanceled(true);return;
        }
        if(!event.isCanceled()&&event.getAction()==PlayerInteractEvent.LeftClickBlock.Action.START) {
            var p=event.getEntity();
            boolean mimetic=p.getMainHandItem().is(dev.recursivecraft.content.ModContent.MIMETIC_TOOL.get());
            // Client START also runs when holding attack and moving to the next block.
            boolean selected=mimetic ? MimeticToolRuntime.selectBlock(p,event.getPos())
                    : !(p instanceof ServerPlayer server) || ToolAutoSwitch.select(server,ToolMiningTarget.state(p.level(),event.getPos()));
            if(!selected) {
                event.setCanceled(true);
                if(p instanceof ServerPlayer) p.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        mimetic
                                ? "没有符合当前采集规则且耐久充足的内部工具"
                                : "该方块只允许精准采集，请准备合适且耐久充足的工具"),true);
            }
        }
    }
}
