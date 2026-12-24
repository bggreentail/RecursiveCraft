package dev.recursivecraft.mixin;
import dev.recursivecraft.worldgen.InfectedIsland;
import java.util.List;
import java.util.ArrayList;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.SurfaceRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
@Mixin(SurfaceRules.class)
public abstract class InfectedIslandSurfaceMixin {
    @ModifyVariable(method="isBiome(Ljava/util/List;)Lnet/minecraft/world/level/levelgen/SurfaceRules$BiomeConditionSource;",at=@At("HEAD"),argsOnly=true,require=1)
    private static List<ResourceKey<Biome>> recursivecraft$keepVanillaMycelium(List<ResourceKey<Biome>> biomes){
        if(biomes.contains(Biomes.MUSHROOM_FIELDS)&&!biomes.contains(InfectedIsland.BIOME)){
            var expanded=new ArrayList<>(biomes);expanded.add(InfectedIsland.BIOME);return expanded;
        }
        return biomes;
    }
}
