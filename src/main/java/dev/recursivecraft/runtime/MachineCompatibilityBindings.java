package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;

import dev.recursivecraft.compat.automation.CompatibilityPipeline;
import dev.recursivecraft.runtime.MachineExecutor.FeedResult;
import dev.recursivecraft.runtime.MachineExecutor.CollectResult;
import dev.recursivecraft.runtime.MachineExecutor.ReclaimResult;

/** Native adapter bindings beside package-private transaction helpers; all dispatch uses the compatibility layer. */
final class MachineCompatibilityBindings {
    static final class FeedContext {
        final ServerPlayer player; final IGrid grid; final MachineBinding binding; final RecipeHolder<?> holder;
        final RecipeSpec<CraftResource> spec; final CraftResource outputResource; final List<CraftResource> preferredResources;
        final ServerLevel level; long requestedOperations;
        FeedContext(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,
                RecipeSpec<CraftResource> spec,CraftResource outputResource,List<CraftResource> preferredResources,long operations) {
            this.player=player;this.grid=grid;this.binding=binding;this.holder=holder;this.spec=spec;
            this.outputResource=outputResource;this.preferredResources=preferredResources;requestedOperations=operations;
            level=player.server.getLevel(binding.dimension());
        }
    }
    record CollectContext(ServerPlayer player,IGrid grid,CraftOrder.MachineWait receipt,
            List<RecipeSpec.OutputSpec<CraftResource>> byproducts,long returnLimit,ServerLevel level) {}
    record ReclaimContext(ServerPlayer player,IGrid grid,ServerLevel level,BlockPos position,boolean force) {}
    static final CompatibilityPipeline<FeedContext,FeedResult> FEED = MachineFeedCompatibility.PIPELINE;
    static final CompatibilityPipeline<CollectContext,CollectResult> COLLECT = MachineCollectionCompatibility.PIPELINE;
    static final CompatibilityPipeline<ReclaimContext,ReclaimResult> RECLAIM = MachineRecoveryCompatibility.PIPELINE;
    private MachineCompatibilityBindings() {}
}
