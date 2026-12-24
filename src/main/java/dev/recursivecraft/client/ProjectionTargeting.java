package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Shared extended ray for the hologram and the placement click. */
final class ProjectionTargeting {
    private ProjectionTargeting() { }

    /** The exact cell used both by the live selection preview and by confirmation. */
    static BlockPos selectionCursor(Minecraft mc) {
        if(mc.player==null || mc.level==null)return null;
        return SelectionPreview.cursor(mc.hitResult,mc.player.getEyePosition().add(
                mc.player.getViewVector(1).scale(mc.player.blockInteractionRange())));
    }

    static BlockHitResult hit(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        var eye = mc.player.getEyePosition();
        var end = eye.add(mc.player.getViewVector(1).scale(384));
        BlockHitResult hit = mc.level.clip(new ClipContext(
                eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        BlockPos anchor = hit.getBlockPos().relative(hit.getDirection());
        BlockPos player = mc.player.blockPosition();
        if (Math.abs((anchor.getX() >> 4) - (player.getX() >> 4)) > 1
                || Math.abs((anchor.getZ() >> 4) - (player.getZ() >> 4)) > 1
                || !mc.level.hasChunkAt(anchor)) return null;
        return hit;
    }
}
