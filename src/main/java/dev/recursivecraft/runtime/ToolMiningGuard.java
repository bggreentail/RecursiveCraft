package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** Every actual break must re-evaluate eligibility and durability, including batch mining. */
public final class ToolMiningGuard {
    private ToolMiningGuard() { }
    public static boolean prepare(ServerPlayer player, BlockPos position) {
        if (!player.level().hasChunkAt(position)) return false;
        var state=ToolMiningTarget.state(player.level(),position);
        if (state.isAir()) return false;
        if (player.isCreative()) return true;
        var held=player.getMainHandItem();
        // A delegated tool may itself break an area. Keep the owning host's protection,
        // and never let terminal auto-switching replace that temporary internal tool.
        if (MimeticToolSafety.delegating(held)) return MimeticToolSafety.safeDelegatedMining(held);
        if (ToolCombatGuard.active(player)) return false;
        return held.is(ModContent.MIMETIC_TOOL.get())
                ? MimeticToolRuntime.select(player,state) : ToolAutoSwitch.select(player,state);
    }
}
