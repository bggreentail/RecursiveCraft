package dev.recursivecraft.client;

import com.klikli_dev.modonomicon.api.multiblock.Multiblock;
import com.klikli_dev.modonomicon.api.multiblock.StateMatcher;
import com.klikli_dev.modonomicon.client.render.MultiblockPreviewRenderer;
import com.klikli_dev.modonomicon.multiblock.DenseMultiblock;
import com.klikli_dev.modonomicon.multiblock.matcher.BlockStateMatcher;
import dev.recursivecraft.content.PentaclePackageItem;
import dev.recursivecraft.runtime.PentacleBlueprint;
import dev.recursivecraft.runtime.PentaclePackagePlacement;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="recursivecraft", value=Dist.CLIENT)
public final class PentaclePackagePreview {
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        if(net.neoforged.fml.ModList.get().isLoaded("occultism")) NativePreview.tick(event);
    }
    // Keep optional library types off the event subscriber's reflective method surface.
    private static final class NativePreview {
    private static ItemStack previous=ItemStack.EMPTY;
    private static Multiblock owned;
    public static void tick(ClientTickEvent.Post event) {
        var mc=Minecraft.getInstance();
        var held=mc.player==null?ItemStack.EMPTY:mc.player.getMainHandItem();
        if (mc.player != null && !(held.getItem() instanceof PentaclePackageItem)) held=mc.player.getOffhandItem();
        if(!(held.getItem() instanceof PentaclePackageItem item) || mc.level==null || !(mc.hitResult instanceof BlockHitResult hit)) {
            if(owned!=null && MultiblockPreviewRenderer.getMultiblock()==owned) MultiblockPreviewRenderer.hasMultiblock=false;
            previous=ItemStack.EMPTY; owned=null; return;
        }
        if(!ItemStack.isSameItemSameComponents(previous,held) || owned==null) {
            var recipe=PentaclePackagePlacement.recipe(mc.level,item.pentacle);
            if(recipe==null) return;
            var blueprint=PentacleBlueprint.get(recipe);
            var palette=PentaclePackagePlacement.palette(blueprint,held,mc.player.isCreative());
            if(palette.isEmpty()) palette=blueprint.groups().stream().map(g->g.choices().getFirst()).toList();
            owned=preview(blueprint,palette);
            previous=held.copy();
            MultiblockPreviewRenderer.setMultiblock(owned,held.getHoverName(),true,java.util.function.Function.identity());
        }
        if (MultiblockPreviewRenderer.getMultiblock()!=owned)
            MultiblockPreviewRenderer.setMultiblock(owned,held.getHoverName(),true,java.util.function.Function.identity());
        var rotation=PentaclePackagePlacement.rotation(mc.player.getDirection());
        var anchor=PentaclePackagePlacement.anchor(mc.level,hit.getBlockPos(),hit.getDirection());
        var correction=new BlockPos(owned.getViewOffset()).subtract(owned.getOffset()).rotate(rotation).below();
        MultiblockPreviewRenderer.anchorTo(anchor.offset(correction),rotation);
        MultiblockPreviewRenderer.hasMultiblock=true;
    }
    /** Feed exact paid variants and input bowls through the native preview renderer. */
    private static Multiblock preview(PentacleBlueprint blueprint,List<PentacleBlueprint.Choice> palette) {
        var matchers=new LinkedHashMap<BlockPos,StateMatcher>();
        for(var part:blueprint.multiblock().simulate(null,BlockPos.ZERO,Rotation.NONE,false,false).getSecond())
            matchers.put(part.getWorldPosition(),part.getStateMatcher());
        for(var cell:blueprint.cells()) matchers.put(cell.offset(),BlockStateMatcher.from(palette.get(cell.group()).state()));
        int minX=matchers.keySet().stream().mapToInt(BlockPos::getX).min().orElse(0);
        int maxX=matchers.keySet().stream().mapToInt(BlockPos::getX).max().orElse(0);
        int minY=matchers.keySet().stream().mapToInt(BlockPos::getY).min().orElse(0);
        int maxY=matchers.keySet().stream().mapToInt(BlockPos::getY).max().orElse(0);
        int minZ=matchers.keySet().stream().mapToInt(BlockPos::getZ).min().orElse(0);
        int maxZ=matchers.keySet().stream().mapToInt(BlockPos::getZ).max().orElse(0);
        String[][] pattern=new String[maxY-minY+1][maxX-minX+1];
        Map<Character,StateMatcher> mapping=new HashMap<>();
        char next=256;
        for(int y=maxY;y>=minY;y--) for(int x=minX;x<=maxX;x++) {
            var row=new StringBuilder();
            for(int z=minZ;z<=maxZ;z++) {
                var pos=new BlockPos(x,y,z); var matcher=matchers.get(pos);
                if(matcher==null){row.append('_');continue;}
                char character=pos.equals(BlockPos.ZERO)?'0':next++;
                mapping.put(character,matcher);row.append(character);
            }
            pattern[maxY-y][x-minX]=row.toString();
        }
        return new DenseMultiblock(pattern,mapping).setId(blueprint.multiblock().getId()).setSymmetrical(false);
    }
}
}
