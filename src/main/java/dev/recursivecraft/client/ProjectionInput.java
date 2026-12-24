package dev.recursivecraft.client;

import dev.recursivecraft.content.*;
import dev.recursivecraft.network.ProjectionPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Installed projection works without holding the legacy tool; active modes consume use-item first. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class ProjectionInput {
    private ProjectionInput() {}
    private static boolean installed(ItemStack stack){return stack.is(ModContent.NETWORK_LINKER.get())&&NetworkLinkerUpgradeData.load(stack).has(NetworkLinkerUpgradeData.Upgrade.PROJECTION);}
    static boolean available() {
        var p=Minecraft.getInstance().player;if(p==null)return false;
        if(p.getMainHandItem().is(ModContent.PROJECTION_HELPER.get())||p.getOffhandItem().is(ModContent.PROJECTION_HELPER.get()))return true;
        for(var s:p.getInventory().items)if(installed(s)||s.is(ModContent.PROJECTION_HELPER.get()))return true;
        for(var s:p.getInventory().offhand)if(installed(s))return true;
        var curios=p.getCapability(appeng.integration.modules.curios.CuriosIntegration.ITEM_HANDLER);
        if(curios!=null)for(int i=0;i<curios.getSlots();i++)if(installed(curios.getStackInSlot(i))||curios.getStackInSlot(i).is(ModContent.PROJECTION_HELPER.get()))return true;
        return false;
    }
    static boolean mode(){return ProjectionClipboardClient.pending()|| ProjectionClientState.scanning||ProjectionClientState.selecting||ProjectionClientState.ghostSchematic!=null||ProjectionClientState.ghostPreparing;}
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST) public static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        if(MossBusLinkClient.capturing()||event.isUseItem()&&MossBusLinkClient.claimsUse())return;
        var mc=Minecraft.getInstance();
        if(mc.screen!=null||mc.player==null||!mode()||!available())return;
        if (ProjectionClientState.selecting && (event.isAttack() || event.isUseItem())) {
            event.setCanceled(true); event.setSwingHand(false);
            if (event.getHand()!=InteractionHand.MAIN_HAND || ProjectionClientState.selectionReady) return;
            if (event.isAttack()) {
                ProjectionClientState.pointA=ProjectionTargeting.selectionCursor(mc);
                ProjectionClientState.pointB=null;
                RegionSounds.corner();
            } else confirmSelection();
            return;
        }
        if(!event.isUseItem())return;
        event.setCanceled(true);event.setSwingHand(false);
        if(event.getHand()==InteractionHand.MAIN_HAND) {
            BlockHitResult hit = ProjectionClientState.ghostSchematic != null
                    ? ProjectionTargeting.hit(mc)
                    : mc.hitResult instanceof BlockHitResult block && block.getType()==HitResult.Type.BLOCK ? block : null;
            if(hit!=null)RecursiveCraftClient.interactWithProjection(new UseOnContext(mc.player,InteractionHand.MAIN_HAND,hit));
        }
    }
    @SubscribeEvent public static void pause(ScreenEvent.Opening event) {
        if(MossBusLinkClient.blocksOtherInput())return;
        if(!(event.getNewScreen() instanceof PauseScreen)||!mode())return;
        PacketDistributor.sendToServer(new ProjectionPayloads.CancelScan());
        reset();event.setNewScreen(null);
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){reset();}
    static boolean confirmSelection() {
        if(ProjectionClientState.pointA!=null && ProjectionClientState.pointB==null)
            ProjectionClientState.pointB=ProjectionTargeting.selectionCursor(Minecraft.getInstance());
        if (ProjectionClientState.pointA==null || ProjectionClientState.pointB==null) {
            OperationFeedback.show(net.minecraft.network.chat.Component.literal("请先左键选择起点"),true); return false;
        }
        ProjectionClientState.selectionReady=true;
        RegionSounds.confirm();
        OperationFeedback.show(net.minecraft.network.chat.Component.literal("选区已确定"),false);
        return true;
    }
    static void reset(){ProjectionClipboardClient.reset();ProjectionClientState.scanning=false;ProjectionClientState.scanBusy=false;ProjectionClientState.resetSelection();ProjectionClientState.clearGhost();ProjectionScanEffect.clear();SchematicGuiPreview.release();ProjectionGhostRenderer.release();}
}
