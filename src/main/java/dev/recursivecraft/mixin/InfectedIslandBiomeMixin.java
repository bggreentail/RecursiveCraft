package dev.recursivecraft.mixin;
import com.mojang.datafixers.util.Pair;
import dev.recursivecraft.worldgen.InfectedIsland;
import java.util.ArrayList;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.biome.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(MultiNoiseBiomeSourceParameterList.class)
public abstract class InfectedIslandBiomeMixin {
    @Shadow @Final @Mutable private Climate.ParameterList<Holder<Biome>> parameters;
    @Inject(method="<init>",at=@At("RETURN"),require=1)
    private void recursivecraft$splitMushrooms(MultiNoiseBiomeSourceParameterList.Preset preset, HolderGetter<Biome> biomes, CallbackInfo ci){
        if (!preset.equals(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD)) return;
        // Bootstrap holders are unresolved; only augment a loaded registry containing JSON biomes.
        var vanilla = biomes.get(Biomes.MUSHROOM_FIELDS);
        if (vanilla.isEmpty() || !vanilla.get().isBound()) return;
        var infected = biomes.get(InfectedIsland.BIOME);
        if (infected.isEmpty() || !infected.get().isBound()) return;
        var cave=biomes.get(InfectedIsland.CAVE);
        var entries = new ArrayList<Pair<Climate.ParameterPoint,Holder<Biome>>>();
        for(var entry : parameters.values()) {
            if(!entry.getSecond().is(Biomes.MUSHROOM_FIELDS)){entries.add(entry);continue;}
            var p=entry.getFirst();
            entries.add(Pair.of(new Climate.ParameterPoint(p.temperature(),Climate.Parameter.span(-1.0F,0.0F),p.continentalness(),p.erosion(),p.depth(),p.weirdness(),p.offset()),entry.getSecond()));
            // Keep native depth distances exactly: widening these ranges steals neighboring
            // ordinary mushroom/ocean climate points, even when their humidity is negative.
            Holder<Biome> replacement=p.depth().min()>0&&cave.isPresent()&&cave.get().isBound()?cave.get():infected.get();
            entries.add(Pair.of(new Climate.ParameterPoint(p.temperature(),Climate.Parameter.span(0,1),p.continentalness(),p.erosion(),p.depth(),p.weirdness(),p.offset()),replacement));
        }
        parameters = new Climate.ParameterList<>(entries);
    }
}
