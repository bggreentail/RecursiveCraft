package dev.recursivecraft.schematic;

import java.util.*;
import dev.recursivecraft.content.ModContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Blocks;

/** Counts actual occupied cells, not unused palette entries or material items. */
public final class SchematicStatistics {
    public record ModBlocks(String id,long blocks,int kinds) {}
    public static List<ModBlocks> count(Schematic schematic) {
        long[] counts=new long[schematic.palette().size()];
        for(int index:schematic.blocks())counts[index]++;
        Map<String,Long> blocks=new TreeMap<>();Map<String,Set<String>> kinds=new HashMap<>();
        for(int i=0;i<counts.length;i++) {
            var state=schematic.palette().get(i);
            if(counts[i]==0||state.isAir()||state.is(Blocks.STRUCTURE_VOID)||state.is(ModContent.PROJECTION_AIR.get()))continue;
            var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
            blocks.merge(id.getNamespace(),counts[i],Long::sum);
            kinds.computeIfAbsent(id.getNamespace(),k->new HashSet<>()).add(id.toString());
        }
        return blocks.entrySet().stream().map(e->new ModBlocks(e.getKey(),e.getValue(),kinds.get(e.getKey()).size()))
                .sorted(Comparator.comparingLong(ModBlocks::blocks).reversed().thenComparing(ModBlocks::id)).toList();
    }
}
