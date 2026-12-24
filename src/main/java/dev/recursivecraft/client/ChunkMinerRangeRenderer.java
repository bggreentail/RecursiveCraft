package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.ChunkMinerBlockEntity;
import dev.recursivecraft.content.ModContent;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class ChunkMinerRangeRenderer {
    private static BlockPos selected;

    private ChunkMinerRangeRenderer() {
    }

    static void select(BlockPos position) {
        selected = position.immutable();
    }

    static void clear(BlockPos position) {
        if (selected != null && selected.equals(position)) selected = null;
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return;
        boolean holdingLinker = minecraft.player.getMainHandItem().is(ModContent.NETWORK_LINKER.get())
                || minecraft.player.getOffhandItem().is(ModContent.NETWORK_LINKER.get());
        if (holdingLinker && minecraft.hitResult instanceof BlockHitResult hit
                && minecraft.level.getBlockEntity(hit.getBlockPos()) instanceof ChunkMinerBlockEntity) {
            selected = hit.getBlockPos().immutable();
        }
        if (selected == null || !(minecraft.level.getBlockEntity(selected) instanceof ChunkMinerBlockEntity miner)
                || !miner.previewVisible()) return;
        if (minecraft.player.distanceToSqr(selected.getCenter()) > 512.0 * 512.0) return;

        int homeChunkX = selected.getX() >> 4;
        int homeChunkZ = selected.getZ() >> 4;
        double minX = (homeChunkX + miner.minChunkX()) << 4;
        double maxX = (homeChunkX + miner.maxChunkX() + 1) << 4;
        double minZ = (homeChunkZ + miner.minChunkZ()) << 4;
        double maxZ = (homeChunkZ + miner.maxChunkZ() + 1) << 4;
        AABB bounds = new AABB(minX, miner.minY(), minZ, maxX, miner.maxY() + 1.0, maxZ);
        Vec3 cameraPosition = event.getCamera().getPosition();
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        poseStack.translate(-cameraPosition.x, -cameraPosition.y, -cameraPosition.z);
        VertexConsumer lines = minecraft.renderBuffers().bufferSource().getBuffer(RenderType.lines());
        LevelRenderer.renderLineBox(poseStack, lines, bounds, 0.40F, 0.90F, 1.0F, 1.0F);
        minecraft.renderBuffers().bufferSource().endBatch(RenderType.lines());
        poseStack.popPose();
    }
}
