package dev.recursivecraft.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Compatibility for Ultimine 2101.1.12/15: stale cached positions are not mining work. */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbultimine.FTBUltimine", remap = false)
public abstract class FtbUltimineCostsMixin {
    @Unique private static final ThreadLocal<Boolean> recursivecraft$lastBreakSucceeded =
            ThreadLocal.withInitial(() -> false);

    @Redirect(method = "blockBroken", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroySpeed(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
    private float recursivecraft$skipStaleCandidate(BlockState state, BlockGetter level, BlockPos pos) {
        // The existing negative-hardness branch continues the loop without counting
        // a block, charging experience/exhaustion, or stopping 'cancel on failure' mode.
        return state.isAir() ? -1 : state.getDestroySpeed(level, pos);
    }

    @Inject(method = "tryBreakBlock", at = @At("HEAD"), cancellable = true)
    private static void recursivecraft$skipGoneBlocks(ServerPlayer player, BlockPos pos, BlockState originalState,
            @Coerce Object shape, BlockHitResult hit, CallbackInfoReturnable<Boolean> callback) {
        recursivecraft$lastBreakSucceeded.set(false);
        // A preceding multiblock removal, tree fall or area-mining tool may already
        // have cleared this position. Do not call tool mineBlock/third-party handlers again.
        if (!player.level().hasChunkAt(pos) || player.level().getBlockState(pos).isAir())
            callback.setReturnValue(false);
        else if (!dev.recursivecraft.runtime.ToolMiningGuard.prepare(player,pos)) callback.setReturnValue(false);
    }

    @Inject(method = "tryBreakBlock", at = @At("RETURN"))
    private static void recursivecraft$rememberResult(CallbackInfoReturnable<Boolean> callback) {
        recursivecraft$lastBreakSucceeded.set(callback.getReturnValue());
    }

    @ModifyArg(method = "blockBroken", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;causeFoodExhaustion(F)V"), index = 0)
    private float recursivecraft$chargeSuccessfulBreakOnly(float exhaustion) {
        // Ultimine's default 'continue on failure' branch otherwise charges the failed attempt.
        return recursivecraft$lastBreakSucceeded.get() ? exhaustion : 0;
    }

    @Inject(method = "blockBroken", at = @At("RETURN"))
    private void recursivecraft$clearBreakResult(CallbackInfoReturnable<Object> callback) {
        recursivecraft$lastBreakSucceeded.remove();
    }
}
