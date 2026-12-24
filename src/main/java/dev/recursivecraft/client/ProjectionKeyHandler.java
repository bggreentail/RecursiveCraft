package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ModContent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import dev.recursivecraft.network.ProjectionPayloads;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/** Customizable in-world transform and offset shortcuts for the active projection. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class ProjectionKeyHandler {
    private static boolean trackingMouse;
    private static float lastYaw, lastPitch, accumulatedX, accumulatedY;
    private ProjectionKeyHandler() {
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null) return;
        boolean holding = ProjectionInput.available();
        if (!holding) return;

        boolean control=Screen.hasControlDown()||(event.getModifiers()&GLFW.GLFW_MOD_CONTROL)!=0;
        if (control && event.getKey() == GLFW.GLFW_KEY_V) {
            ProjectionClipboardClient.requestPaste(); return;
        }
        if (ProjectionClientState.selecting && (event.getKey() == GLFW.GLFW_KEY_ENTER || event.getKey()==GLFW.GLFW_KEY_KP_ENTER)) {
            ProjectionInput.confirmSelection(); return;
        }
        if (control && (event.getKey() == GLFW.GLFW_KEY_C || event.getKey() == GLFW.GLFW_KEY_X)) {
            if (!ProjectionClientState.selecting || !ProjectionInput.confirmSelection()) return;
            if(event.getKey()==GLFW.GLFW_KEY_C) mc.setScreen(new ProjectionNameScreen());
            else PacketDistributor.sendToServer(new dev.recursivecraft.network.ProjectionClipboardPayloads.Action(
                    1, ProjectionClientState.pointA.asLong(), ProjectionClientState.pointB.asLong()));
            return;
        }
        if (control && event.getKey() == GLFW.GLFW_KEY_Z) {
            PacketDistributor.sendToServer(new ProjectionPayloads.Undo(""));
            feedback(mc, "正在撤销最近一次投影操作");
            return;
        }
        if (control && event.getKey() == GLFW.GLFW_KEY_Y) {
            PacketDistributor.sendToServer(new ProjectionPayloads.Redo());
            feedback(mc,"正在重建最近撤回的建筑");
            return;
        }
        if (ProjectionClientState.ghostSchematic == null) return;

        if (Screen.hasControlDown() && event.getKey() == GLFW.GLFW_KEY_R
                && mc.hitResult instanceof BlockHitResult hit) {
            BlockPos currentAnchor = ProjectionClientState.resolveAnchor(hit);
            BlockPos pivot = hit.getBlockPos().relative(hit.getDirection());
            ProjectionClientState.rotateGhostAround(pivot, currentAnchor);
            feedback(mc, "围绕指向位置旋转 " + (ProjectionClientState.rotation * 90) + "°");
        } else if (Screen.hasControlDown() && event.getKey() == GLFW.GLFW_KEY_UP) {
            move(mc, mc.player.getDirection());
        } else if (Screen.hasControlDown() && event.getKey() == GLFW.GLFW_KEY_DOWN) {
            move(mc, mc.player.getDirection().getOpposite());
        } else if (Screen.hasControlDown() && event.getKey() == GLFW.GLFW_KEY_LEFT) {
            move(mc, mc.player.getDirection().getCounterClockWise());
        } else if (Screen.hasControlDown() && event.getKey() == GLFW.GLFW_KEY_RIGHT) {
            move(mc, mc.player.getDirection().getClockWise());
        } else if (!Screen.hasControlDown()
                && RecursiveCraftClient.PROJECTION_ROTATE_KEY.matches(event.getKey(), event.getScanCode())) {
            ProjectionClientState.rotateGhost(1);
            feedback(mc, "旋转 " + (ProjectionClientState.rotation * 90) + "°");
        }
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getAction() != GLFW.GLFW_PRESS || mc.screen != null || mc.player == null
                || ProjectionClientState.ghostSchematic == null
                || !RecursiveCraftClient.PROJECTION_ROTATE_KEY.matchesMouse(event.getButton())) return;
        boolean holding = ProjectionInput.available();
        if (!holding) return;
        ProjectionClientState.rotateGhost(1);
        feedback(mc, "旋转 " + (ProjectionClientState.rotation * 90) + "°");
    }

    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen==null && mc.player!=null && ProjectionClientState.selecting && ProjectionInput.available()
                && (Screen.hasShiftDown() || Screen.hasAltDown()) && event.getScrollDeltaY()!=0
                && ProjectionClientState.pointA!=null && ProjectionClientState.pointB!=null) {
            BlockPos a=ProjectionClientState.pointA, b=ProjectionClientState.pointB;
            var box=new net.minecraft.world.phys.AABB(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()),
                    Math.max(a.getX(),b.getX())+1,Math.max(a.getY(),b.getY())+1,Math.max(a.getZ(),b.getZ())+1);
            if (!box.contains(mc.player.position()) && !box.contains(mc.player.getEyePosition())) return;
            event.setCanceled(true);
            Direction face=Direction.getNearest(mc.player.getLookAngle().x,mc.player.getLookAngle().y,mc.player.getLookAngle().z);
            int amount=(Screen.hasAltDown()?16:1)*(event.getScrollDeltaY()>0?1:-1);
            int[] lo={(int)box.minX,(int)box.minY,(int)box.minZ}, hi={(int)box.maxX-1,(int)box.maxY-1,(int)box.maxZ-1};
            int axis=face.getAxis()==Direction.Axis.X?0:face.getAxis()==Direction.Axis.Y?1:2;
            if(face.getAxisDirection()==Direction.AxisDirection.POSITIVE) hi[axis]=Math.max(lo[axis],hi[axis]+amount);
            else lo[axis]=Math.min(hi[axis],lo[axis]-amount);
            BlockPos nextA=new BlockPos(lo[0],lo[1],lo[2]), nextB=new BlockPos(hi[0],hi[1],hi[2]);
            if(!dev.recursivecraft.schematic.ProjectionSelectionBounds.valid(nextA,nextB)) {feedback(mc,"选区已达到大小上限");return;}
            if(nextA.equals(new BlockPos((int)box.minX,(int)box.minY,(int)box.minZ)) && nextB.equals(new BlockPos((int)box.maxX-1,(int)box.maxY-1,(int)box.maxZ-1))) {
                feedback(mc,"选区至少保留一格");return;
            }
            ProjectionClientState.pointA=nextA;ProjectionClientState.pointB=nextB;
            RegionSounds.step(amount>0);
            return;
        }
        if (!Screen.hasControlDown() || mc.screen != null || mc.player == null
                || ProjectionClientState.ghostSchematic == null || event.getScrollDeltaY() == 0) return;
        boolean holding = ProjectionInput.available();
        if (!holding) return;
        move(mc, event.getScrollDeltaY() > 0 ? Direction.UP : Direction.DOWN);
        event.setCanceled(true);
    }

    /** The captured game cursor has no GUI position; camera deltas represent Ctrl+mouse movement. */
    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null || ProjectionClientState.ghostSchematic == null
                || !ProjectionInput.available() || !Screen.hasControlDown()) {
            trackingMouse = false;
            accumulatedX = accumulatedY = 0;
            return;
        }
        float yaw = mc.player.getYRot(), pitch = mc.player.getXRot();
        if (!trackingMouse) {
            trackingMouse = true;
            lastYaw = yaw;
            lastPitch = pitch;
            return;
        }
        float dx = Mth.wrapDegrees(yaw - lastYaw), dy = pitch - lastPitch;
        lastYaw = yaw;
        lastPitch = pitch;
        if (Math.abs(dx) > 45 || Math.abs(dy) > 45) { accumulatedX = accumulatedY = 0; return; }
        accumulatedX += dx;
        accumulatedY += dy;
        Direction forward = mc.player.getDirection();
        for (int i = 0; i < 4 && accumulatedX >= 6; i++, accumulatedX -= 6)
            ProjectionClientState.moveGhost(forward.getClockWise().getStepX(), 0, forward.getClockWise().getStepZ());
        for (int i = 0; i < 4 && accumulatedX <= -6; i++, accumulatedX += 6)
            ProjectionClientState.moveGhost(forward.getCounterClockWise().getStepX(), 0, forward.getCounterClockWise().getStepZ());
        for (int i = 0; i < 4 && accumulatedY <= -6; i++, accumulatedY += 6)
            ProjectionClientState.moveGhost(forward.getStepX(), 0, forward.getStepZ());
        for (int i = 0; i < 4 && accumulatedY >= 6; i++, accumulatedY -= 6)
            ProjectionClientState.moveGhost(-forward.getStepX(), 0, -forward.getStepZ());
    }

    private static void move(Minecraft mc, Direction direction) {
        ProjectionClientState.moveGhost(
                direction.getStepX(), direction.getStepY(), direction.getStepZ());
        feedback(mc, "投影位移 " + ProjectionClientState.anchorOffset.toShortString());
    }

    private static void feedback(Minecraft mc, String text) {
        mc.player.displayClientMessage(Component.literal(text), true);
    }

}
