package dev.recursivecraft.client;

import dev.recursivecraft.network.MimeticChainPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Vector3f;

/** Tea-green moving core and fine trail, without spawning a projectile for every particle. */
final class MimeticChainEffects {
    private static final DustParticleOptions TRAIL = new DustParticleOptions(new Vector3f(.38F,.68F,.43F), .55F);
    private static final DustParticleOptions CORE = new DustParticleOptions(new Vector3f(.7F,.92F,.62F), 1F);
    static void trace(MimeticChainPayloads.Trace trace) {
        var level = Minecraft.getInstance().level; if (level == null) return;
        double length = trace.from().distanceTo(trace.to());
        if (!Double.isFinite(length) || length > 4) return;
        int points = Math.clamp((int)Math.ceil(length / .18), 1, 12);
        for (int i=0;i<points;i++) {
            var position = trace.from().lerp(trace.to(), (double)i/points);
            level.addParticle(TRAIL, position.x, position.y, position.z, 0, 0, 0);
        }
        var position = trace.to();
        level.addParticle(CORE, position.x, position.y, position.z, 0, 0, 0);
        level.addParticle(ParticleTypes.END_ROD, position.x, position.y, position.z, 0, .01, 0);
        if (trace.impact()) for (int i=0;i<8;i++) {
            double angle = i * Math.PI / 4;
            level.addParticle(TRAIL, position.x, position.y, position.z, Math.cos(angle)*.08, .025, Math.sin(angle)*.08);
        }
    }
}
