package dev.recursivecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.recursivecraft.content.MimeticToolItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep native harvesting and wear, but hand the real tool snapshot to block loot rules. */
@Mixin(ServerPlayerGameMode.class)
public abstract class MimeticHarvestMixin {
    @Shadow @Final protected ServerPlayer player;
    @Inject(method="destroyBlock", at=@At("HEAD"), cancellable=true, require=1)
    private void recursivecraft$prepareEachBlock(BlockPos position, CallbackInfoReturnable<Boolean> result) {
        if (!dev.recursivecraft.runtime.ToolMiningGuard.prepare(player,position)) result.setReturnValue(false);
    }
    @WrapOperation(method="destroyBlock", at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/block/Block;playerDestroy(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/item/ItemStack;)V"), require=1)
    private void recursivecraft$harvestTool(Block block, Level level, Player player, BlockPos position,
            BlockState state, BlockEntity blockEntity, ItemStack snapshot, Operation<Void> original) {
        original.call(block, level, player, position, state, blockEntity,
                MimeticToolItem.harvestTool(snapshot, level.registryAccess()));
    }
}
