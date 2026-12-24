package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.klikli_dev.occultism.crafting.recipe.SpiritFireRecipe;
import com.klikli_dev.occultism.registry.OccultismSounds;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/** Spirit fire is an immediate single-input transformation, not a ticking inventory machine. */
final class SpiritFireExecutor {
    static boolean isRecipe(RecipeHolder<?> holder) {
        return holder != null && holder.value() instanceof SpiritFireRecipe;
    }
    static MachineExecutor.FeedResult feed(
            ServerPlayer player, IGrid grid, MachineBinding binding, RecipeHolder<?> holder,
            RecipeSpec<CraftResource> spec, CraftResource output, List<CraftResource> preferred, long operations) {
        var level = player.server.getLevel(binding.dimension());
        var pos = GlobalPos.of(binding.dimension(), binding.position());
        if (level == null || !level.isLoaded(binding.position())
                || !VanillaStationSupport.isSpiritFire(level.getBlockState(binding.position())))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        if (!(holder.value() instanceof SpiritFireRecipe recipe) || spec == null || operations < 1)
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var buffer = SpiritFireOutputs.get(player.server);
        if (buffer.entry(pos) != null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.clear_machine_output");
        CraftResource wanted = preferred.isEmpty() ? null : preferred.getFirst();
        var selected = AeStorageAccess.matching(grid, recipe.getIngredients().getFirst()).stream()
                .filter(value -> value.amount() > 0 && (wanted == null
                        || wanted.equals(CraftResource.item(value.key().getReadOnlyStack())))).findFirst().orElse(null);
        if (selected == null) return MachineExecutor.FeedResult.retryable("order.recursivecraft.waiting_inputs");
        int count = (int) Math.min(Math.min(operations, selected.amount()), selected.key().toStack().getMaxStackSize());
        var input = new SingleRecipeInput(selected.key().toStack().copyWithCount(count));
        if (!recipe.matches(input, level)) return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        var result = recipe.assemble(input, level.registryAccess());
        if (result.isEmpty() || !output.equals(CraftResource.item(result))
                || result.getCount() != count * spec.outputCount())
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        long taken = AeStorageAccess.extract(grid, selected.key(), count, false, player);
        if (taken != count) {
            MachineRefunds.giveBack(player, grid, binding.networkAnchor(), selected.key(), taken);
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
        }
        buffer.put(pos, player.getUUID(), result);
        level.playSound(null, binding.position(), OccultismSounds.START_RITUAL.get(), SoundSource.BLOCKS, 0.5f, 1f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SOUL_FIRE_FLAME,
                binding.position().getX()+0.5, binding.position().getY()+0.5,
                binding.position().getZ()+0.5, 8, 0.2, 0.2, 0.2, 0.01);
        return MachineExecutor.FeedResult.succeeded(result.getCount(), 0, count);
    }
    static MachineExecutor.CollectResult collect(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        var pos = GlobalPos.of(wait.dimension(), wait.position());
        var buffer = SpiritFireOutputs.get(player.server);
        var entry = buffer.entry(pos);
        if (entry == null || !entry.owner().equals(player.getUUID())
                || !wait.output().equals(CraftResource.item(entry.stack())))
            return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_changed");
        long amount = Math.min(wait.expectedAmount(), entry.stack().getCount());
        long inserted = AeStorageAccess.insert(grid, AEItemKey.of(entry.stack()), amount, false, player);
        buffer.remove(pos, (int) inserted);
        return inserted == 0 ? MachineExecutor.CollectResult.failed("order.recursivecraft.network_full")
                : MachineExecutor.CollectResult.collected(inserted, inserted >= wait.expectedAmount());
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player, IGrid grid, GlobalPos pos) {
        var buffer = SpiritFireOutputs.get(player.server);
        var entry = buffer.entry(pos);
        if (entry == null) return new MachineExecutor.ReclaimResult(true, "", 0);
        if (!entry.owner().equals(player.getUUID()))
            return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.clear_machine_output", 0);
        long count = entry.stack().getCount();
        long inserted = AeStorageAccess.insert(grid, AEItemKey.of(entry.stack()), count, false, player);
        buffer.remove(pos, (int) inserted);
        return new MachineExecutor.ReclaimResult(inserted == count,
                inserted == count ? "" : "order.recursivecraft.network_full", inserted);
    }
}
