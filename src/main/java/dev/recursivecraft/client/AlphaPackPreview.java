package dev.recursivecraft.client;

import dev.recursivecraft.content.AlphaPackItem;
import dev.recursivecraft.content.AlphaPackLayout;
import dev.recursivecraft.schematic.Schematic;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Uses the projection renderer's native models, transparency and invalid-position tint. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class AlphaPackPreview {
    private static SchematicMesh mesh;
    private static Direction facing;
    private static boolean lastValid;
    private AlphaPackPreview() { }
    private static void release() { if (mesh != null) mesh.close(); mesh = null; }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null
                || (!(mc.player.getMainHandItem().getItem() instanceof AlphaPackItem)
                    && !(mc.player.getOffhandItem().getItem() instanceof AlphaPackItem))
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) { release(); return; }
        var layout = AlphaPackLayout.at(mc.level, hit, mc.player.getDirection()); var cells = layout.cells();
        boolean valid = mc.player.mayBuild() && cells.stream().allMatch(c -> AlphaPackLayout.free(mc.level, c));
        int x = Math.min(layout.controller().getX(), layout.drive().getX()), z = Math.min(layout.controller().getZ(), layout.drive().getZ());
        int width = Math.abs(layout.controller().getX()-layout.drive().getX())+1;
        int length = Math.abs(layout.controller().getZ()-layout.drive().getZ())+1;
        if (mesh == null || facing != layout.front() || lastValid != valid) {
            release(); facing = layout.front(); lastValid = valid; int[] blocks = new int[2];
            blocks[(layout.drive().getZ()-z)*width+layout.drive().getX()-x] = 1;
            mesh = new SchematicMesh(new Schematic(width, 1, length,
                    cells.stream().map(AlphaPackLayout.Cell::state).toList(), blocks, Map.of(), List.of()), i -> !valid);
        }
        mesh.advance(); var pose = event.getPoseStack(); var camera = event.getCamera().getPosition(); pose.pushPose();
        try {
            pose.translate(x-camera.x, layout.controller().getY()-camera.y, z-camera.z);
            mesh.draw(pose, true, bounds -> event.getFrustum().isVisible(bounds.move(x, layout.controller().getY(), z)));
        } finally { pose.popPose(); }
    }
}
