package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/** Machine binding wins while holding a linker; ordinary blocks fall back to pick-block. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class MachineBindingMouseHandler {
    private MachineBindingMouseHandler() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        Minecraft minecraft = Minecraft.getInstance();
        if(MossBusLinkClient.capturing())return;
        if (event.getAction() != GLFW.GLFW_PRESS
                || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_MIDDLE
                || minecraft.screen != null || minecraft.player == null
                || !(minecraft.hitResult instanceof BlockHitResult hit)) return;
        if (minecraft.player.getMainHandItem().is(ModContent.MIMETIC_TOOL.get())) return;
        boolean holding = minecraft.player.getMainHandItem().is(ModContent.NETWORK_LINKER.get())
                || minecraft.player.getOffhandItem().is(ModContent.NETWORK_LINKER.get());
        if (holding && RecursiveCraftClient.interactWithMachine(
                hit.getBlockPos().immutable(), Screen.hasShiftDown(), Screen.hasControlDown())) {
            event.setCanceled(true);
            return;
        }
        // Region settings own middle-click whenever a visible upgrade region is aimed.
        // The generic terminal pick-block fallback must not consume that event first.
        if (RegionClientState.magnetAimed() != null || RegionClientState.accelAimed() != null
                || RegionClientState.miningAimed() != null) return;
        if (minecraft.player.isCreative() || !ownsTerminal(minecraft.player)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new dev.recursivecraft.network.TerminalConveniencePayloads.PickBlock(hit.getBlockPos()));
        event.setCanceled(true);
    }

    private static boolean ownsTerminal(net.minecraft.world.entity.player.Player player) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            if (isTerminal(player.getInventory().getItem(slot))) return true;
        var curios = player.getCapability(appeng.integration.modules.curios.CuriosIntegration.ITEM_HANDLER);
        if (curios != null) for (int slot = 0; slot < curios.getSlots(); slot++)
            if (isTerminal(curios.getStackInSlot(slot))) return true;
        return false;
    }

    private static boolean isTerminal(net.minecraft.world.item.ItemStack stack) {
        return stack.is(ModContent.NETWORK_LINKER.get()) || (stack.is(ModContent.TOOL_BAG.get())
                && dev.recursivecraft.content.ToolBagData.selectedShadow(stack).is(ModContent.NETWORK_LINKER.get()));
    }
}
