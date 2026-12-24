package dev.recursivecraft.client;

import dev.recursivecraft.schematic.Schematic;
import dev.recursivecraft.schematic.SchematicTransforms;
import dev.recursivecraft.network.ProjectionPayloads;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/** Transient client-side selection, transform, hologram and placement-animation state. */
public final class ProjectionClientState {
    public static BlockPos pointA;
    public static BlockPos pointB;
    public static boolean selecting;
    public static boolean selectionReady;
    public static boolean scanning;
    public static boolean preciseScan;
    public static boolean scanBusy;
    public static int scanCompleted, scanTotal;
    public static boolean replaceBlocks;
    public static boolean replaceAir;
    public static String copyName = "";
    public static Schematic sourceSchematic;
    public static Schematic ghostSchematic;
    public static String ghostName;
    public static String ghostWarning = "";
    public static boolean ghostStructure;
    public static boolean ghostSpatialMatrix;
    public static boolean ghostClearPreview;
    public static int rotation;
    public static boolean mirrorX;
    public static boolean mirrorZ;
    public static BlockPos anchorOffset = BlockPos.ZERO;
    private static final List<AnimatedBlock> ANIMATIONS = new ArrayList<>();
    private static Map<Item, Long> materialStock = Map.of();
    private static java.util.BitSet missingBlocks = new java.util.BitSet();
    private static int generation;
    public static boolean ghostPreparing;

    private ProjectionClientState() {
    }

    public static void beginSelection() {
        ProjectionClipboardClient.reset();
        scanning=false;
        resetSelection();
        clearGhost();
        selecting = true;
    }

    public static void beginScan() {
        beginScan(false);
    }
    public static void beginScan(boolean precise) {
        ProjectionClipboardClient.reset();
        resetSelection(); clearGhost(); scanning=true; scanBusy=false;
        preciseScan=precise;
        scanCompleted=scanTotal=0;
    }

    public static void resetSelection() {
        selectionReady = false;
        pointA = null;
        pointB = null;
        selecting = false;
    }

    public static void setGhost(
            Schematic source, String name, int quarterTurns, boolean flipX, boolean flipZ,
            List<ProjectionPayloads.GapEntry> gapEntries) {
        setGhost(source,name,quarterTurns,flipX,flipZ,gapEntries,false);
    }

    public static void setGhost(Schematic source,String name,int quarterTurns,boolean flipX,boolean flipZ,
            List<ProjectionPayloads.GapEntry> gapEntries,boolean clearPreview) {
        ProjectionClipboardClient.reset();
        ghostClearPreview=clearPreview;
        // Applying a blueprint is a distinct mode. Never let a stale copy selection
        // consume the first placement click as point A / point B.
        resetSelection();scanning=false;
        sourceSchematic = source;
        ghostName = name;
        ghostWarning = "";
        ghostStructure = false;
        ghostSpatialMatrix = false;
        rotation = Math.floorMod(quarterTurns, 4);
        mirrorX = flipX;
        mirrorZ = flipZ;
        anchorOffset = BlockPos.ZERO;
        Map<Item, Long> stock = new HashMap<>();
        for (ProjectionPayloads.GapEntry entry : gapEntries) {
            ResourceLocation id = ResourceLocation.tryParse(entry.id());
            if (id != null) stock.put(BuiltInRegistries.ITEM.get(id), entry.stock());
        }
        materialStock = Map.copyOf(stock);
        rebuildGhost();
    }

    public static void setStructureGhost(Schematic source, String name) {
        setGhost(source, name, 0, false, false, List.of());
        ghostStructure = true;
        missingBlocks = new java.util.BitSet();
    }

    public static void useSpatialMatrix(boolean enabled) {
        ghostSpatialMatrix = enabled;
        rebuildGhost();
    }

    public static void rotateGhost(int delta) {
        if (sourceSchematic == null) return;
        rotation = Math.floorMod(rotation + delta, 4);
        rebuildGhost();
    }

    /** Rotates clockwise while keeping the currently pointed world cell stationary. */
    public static void rotateGhostAround(BlockPos pivot, BlockPos currentAnchor) {
        if (ghostSchematic == null || sourceSchematic == null) return;
        int oldLength = ghostSchematic.length();
        int localX = pivot.getX() - currentAnchor.getX();
        int localZ = pivot.getZ() - currentAnchor.getZ();
        int rotatedLocalX = oldLength - 1 - localZ;
        int rotatedLocalZ = localX;
        BlockPos nextAnchor = new BlockPos(
                pivot.getX() - rotatedLocalX,
                currentAnchor.getY(),
                pivot.getZ() - rotatedLocalZ);
        anchorOffset = anchorOffset.offset(nextAnchor.subtract(currentAnchor));
        rotation = Math.floorMod(rotation + 1, 4);
        rebuildGhost();
    }

    public static void flipGhostX() {
        if (sourceSchematic == null) return;
        mirrorX = !mirrorX;
        rebuildGhost();
    }

    public static void flipGhostZ() {
        if (sourceSchematic == null) return;
        mirrorZ = !mirrorZ;
        rebuildGhost();
    }

    public static void moveGhost(int x, int y, int z) {
        if (ghostSchematic == null) return;
        anchorOffset = anchorOffset.offset(x, y, z);
    }

    public static BlockPos resolveAnchor(BlockHitResult hit) {
        return hit.getBlockPos().relative(hit.getDirection()).offset(anchorOffset);
    }

    public static void clearGhost() {
        ghostClearPreview=false;
        generation++;ghostPreparing=false;
        sourceSchematic = null;
        ghostSchematic = null;
        ghostName = null;
        ghostWarning = "";
        ghostStructure = false;
        rotation = 0;
        ghostSpatialMatrix = false;
        mirrorX = false;
        mirrorZ = false;
        anchorOffset = BlockPos.ZERO;
        materialStock = Map.of();
        missingBlocks = new java.util.BitSet();
    }

    public static void receiveStock(ProjectionPayloads.Gap gap) {
        if(sourceSchematic==null || !gap.name().equals(ghostName))return;
        Map<Item,Long> stock=new HashMap<>();
        for(var entry:gap.entries()) {
            var id=ResourceLocation.tryParse(entry.id());
            if(id!=null)stock.put(BuiltInRegistries.ITEM.get(id),entry.stock());
        }
        materialStock=Map.copyOf(stock);rebuildGhost();
    }

    public static boolean isMissingBlock(int x, int y, int z) {
        return ghostSchematic!=null && missingBlocks.get(ghostSchematic.index(x,y,z));
    }

    public static void addAnimation(BlockPos pos, BlockState state, int durationTicks, boolean reverse) {
        if(ANIMATIONS.size()>=2048)ANIMATIONS.removeFirst();
        ANIMATIONS.add(new AnimatedBlock(
                pos.immutable(), state, Util.getMillis(), Math.max(1, durationTicks) * 50L, reverse));
    }

    public static List<AnimatedBlock> activeAnimations() {
        long now = Util.getMillis();
        Iterator<AnimatedBlock> iterator = ANIMATIONS.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().finished(now)) iterator.remove();
        }
        return List.copyOf(ANIMATIONS);
    }

    private record Prepared(Schematic schematic,java.util.BitSet missing) {}
    private static void rebuildGhost() {
        int token=++generation;
        var source=sourceSchematic;
        if(source==null){ghostSchematic=null;ghostPreparing=false;return;}
        int turns=rotation;boolean flipX=mirrorX,flipZ=mirrorZ,free=ghostSpatialMatrix||ghostStructure||ghostClearPreview;
        Map<Item,Long> stock=materialStock;
        java.util.function.Supplier<Prepared> prepare=()->{
            var transformed=SchematicTransforms.transform(source,turns,flipX,flipZ);
            var missing=new java.util.BitSet();
            if(!free){
                var remaining=new HashMap<>(stock);
                Item[] paletteItems=transformed.palette().stream().map(st->st.isAir()||st.is(net.minecraft.world.level.block.Blocks.STRUCTURE_VOID)?null:st.getBlock().asItem()).toArray(Item[]::new);
                int[] cells=transformed.blocks();
                for(int index=0;index<cells.length;index++){
                    Item item=paletteItems[cells[index]];if(item==null)continue;
                    long left=remaining.getOrDefault(item,0L);
                    if(left>0)remaining.put(item,left-1);else missing.set(index);
                }
            }
            return new Prepared(transformed,missing);
        };
        if((long)source.width()*source.height()*source.length()<=32768){var p=prepare.get();ghostSchematic=p.schematic();missingBlocks=p.missing();ghostPreparing=false;}
        else {
            ghostSchematic=null;ghostPreparing=true;
            java.util.concurrent.CompletableFuture.supplyAsync(prepare,Util.backgroundExecutor()).whenComplete((p,error)->
                net.minecraft.client.Minecraft.getInstance().execute(()->{
                    if(token!=generation)return;ghostPreparing=false;
                    if(error!=null){OperationFeedback.show(net.minecraft.network.chat.Component.literal("投影准备失败"),true);return;}
                    ghostSchematic=p.schematic();missingBlocks=p.missing();
                }));
        }
    }

    public record AnimatedBlock(
            BlockPos pos, BlockState state, long startedAt, long durationMillis, boolean reverse) {
        public float progress(long now) {
            return Math.min(1.0F, Math.max(0.0F, (float) (now - startedAt) / durationMillis));
        }

        boolean finished(long now) {
            return now - startedAt >= durationMillis;
        }
    }
}
