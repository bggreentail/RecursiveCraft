package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.recursivecraft.network.UtilityItemPayloads;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Bounded spherical detector scan plus through-wall block/entity outlines. */
public final class ItemDetectorOverlay {
    private static final long REFRESH_MILLIS = 1_000L;
    private static final long PAYLOAD_TIMEOUT_MILLIS = 1_500L;
    private static Map<ResourceLocation, Integer> blockTargets = Map.of();
    private static Map<ResourceLocation, Integer> entityTargets = Map.of();
    private static List<DetectorBlockOutline.Segment> blocks = List.of();
    private static Map<Integer, Integer> entities = Map.of();
    private static final Map<Integer, GlowState> GLOWING = new HashMap<>();
    private static boolean powered;
    private static long expiresAt;
    private static long nextRefresh;
    private static int centerChunkX = Integer.MIN_VALUE;
    private static int centerChunkZ = Integer.MIN_VALUE;
    private static int radius=dev.recursivecraft.content.DetectorSettings.DEFAULT_RANGE;
    private static DetectorBlockScan scan;
    private static ClientLevel scanLevel;

    private ItemDetectorOverlay() { }

    public static void receive(UtilityItemPayloads.DetectorHighlights value) {
        Map<ResourceLocation, Integer> nextBlocks = new HashMap<>();
        Map<ResourceLocation, Integer> nextEntities = new HashMap<>();
        for (UtilityItemPayloads.TargetHighlight target : value.targets()) {
            if (target.key().length() < 3) continue;
            ResourceLocation id = ResourceLocation.tryParse(target.key().substring(2));
            if (id == null) continue;
            if (target.key().startsWith("B:")) nextBlocks.put(id, target.color());
            else if (target.key().startsWith("E:")) nextEntities.put(id, target.color());
        }
        boolean changed = !blockTargets.equals(nextBlocks) || !entityTargets.equals(nextEntities) || radius!=value.range();
        radius=value.range();
        blockTargets = Map.copyOf(nextBlocks);
        entityTargets = Map.copyOf(nextEntities);
        powered = value.powered();
        expiresAt = Util.getMillis() + PAYLOAD_TIMEOUT_MILLIS;
        if (changed) { nextRefresh = 0L;scan=null;blocks=List.of(); }
        refreshTargets(Minecraft.getInstance(), changed);
    }

    /** Used by the Minecraft mixin to enter the normal vanilla outline pass. */
    public static boolean shouldGlow(Entity entity) {
        return powered && Util.getMillis() <= expiresAt && entities.containsKey(entity.getId());
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            clear(minecraft.level);
            return;
        }
        if (Util.getMillis() > expiresAt) {
            powered = false;
            blockTargets = Map.of();
            entityTargets = Map.of();
        }
        refreshTargets(minecraft, false);
        syncEntityTeams(minecraft);
        if (!powered || blocks.isEmpty()) return;

        PoseStack pose = event.getPoseStack();
        var camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource source = minecraft.renderBuffers().bufferSource();
        RenderType layer = DetectorRenderTypes.THROUGH_WALL_LINES;
        VertexConsumer lines = source.getBuffer(layer);
        pose.pushPose();
        for (DetectorBlockOutline.Segment highlight : blocks) {
            int color = highlight.color();
            float x=(float)(highlight.x()-camera.x),y=(float)(highlight.y()-camera.y),z=(float)(highlight.z()-camera.z);
            int dx=highlight.axis()==0?1:0,dy=highlight.axis()==1?1:0,dz=highlight.axis()==2?1:0;
            lines.addVertex(pose.last(),x,y,z).setColor(0xff000000|color).setNormal(pose.last(),dx,dy,dz);
            lines.addVertex(pose.last(),x+dx*highlight.length(),y+dy*highlight.length(),z+dz*highlight.length())
                    .setColor(0xff000000|color).setNormal(pose.last(),dx,dy,dz);
        }
        source.endBatch(layer);
        pose.popPose();
    }

    private static void refreshTargets(Minecraft minecraft, boolean force) {
        if (minecraft.level == null || minecraft.player == null || !powered) {
            blocks = List.of();
            scan = null;
            entities = Map.of();
            return;
        }
        ClientLevel level = minecraft.level;
        if (scanLevel!=level) {scanLevel=level;scan=null;blocks=List.of();nextRefresh=0;}
        ChunkPos center = minecraft.player.chunkPosition();
        long now = Util.getMillis();
        boolean movedChunk = center.x != centerChunkX || center.z != centerChunkZ;
        if (force) scan=null;
        if (scan==null && (force || movedChunk || now >= nextRefresh)) {
            centerChunkX = center.x;
            centerChunkZ = center.z;
            scan = new DetectorBlockScan(level,minecraft.player.blockPosition(),radius,blockTargets);
        }
        if(scan!=null && scan.advance()) {
            blocks=scan.result();scan=null;nextRefresh=now+REFRESH_MILLIS;
        }
        Map<Integer, Integer> foundEntities = new HashMap<>();
        if (!entityTargets.isEmpty()) {
            for (Entity entity : level.entitiesForRendering()) {
                if (!entity.isAlive()) continue;
                if (entity.distanceToSqr(minecraft.player) > (double)radius*radius) continue;
                ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
                Integer color = entityTargets.get(id);
                if (color != null) foundEntities.put(entity.getId(), color);
            }
        }
        entities = Map.copyOf(foundEntities);
    }

    private static void syncEntityTeams(Minecraft minecraft) {
        if (minecraft.level == null) return;
        Scoreboard scoreboard = minecraft.level.getScoreboard();
        for (Integer id : List.copyOf(GLOWING.keySet())) {
            if (entities.containsKey(id) && powered) continue;
            restore(scoreboard, GLOWING.remove(id));
        }
        if (!powered) return;
        for (Map.Entry<Integer, Integer> target : entities.entrySet()) {
            Entity entity = minecraft.level.getEntity(target.getKey());
            if (entity == null || !entity.isAlive()) continue;
            GLOWING.computeIfAbsent(target.getKey(), ignored ->
                    new GlowState(entity.getScoreboardName(), entity.getTeam()));
            PlayerTeam team = detectorTeam(scoreboard, target.getValue());
            if (entity.getTeam() != team) scoreboard.addPlayerToTeam(entity.getScoreboardName(), team);
        }
    }

    private static PlayerTeam detectorTeam(Scoreboard scoreboard, int color) {
        int index = DetectorColorPalette.index(color);
        String name = "rc_detect_" + Integer.toHexString(index);
        PlayerTeam team = scoreboard.getPlayerTeam(name);
        if (team == null) team = scoreboard.addPlayerTeam(name);
        if (team.getColor() != DetectorColorPalette.format(color)) {
            team.setColor(DetectorColorPalette.format(color));
        }
        return team;
    }

    private static void restore(Scoreboard scoreboard, GlowState state) {
        scoreboard.removePlayerFromTeam(state.scoreboardName());
        if (state.originalTeam() != null) {
            scoreboard.addPlayerToTeam(state.scoreboardName(), state.originalTeam());
        }
    }

    private static void clear(ClientLevel level) {
        if (level != null) {
            Scoreboard scoreboard = level.getScoreboard();
            for (GlowState state : GLOWING.values()) restore(scoreboard, state);
        }
        GLOWING.clear();
        blocks = List.of();
        entities = Map.of();
        powered = false;
        scan = null;
        scanLevel = null;
    }

    private record GlowState(String scoreboardName, PlayerTeam originalTeam) { }
}
