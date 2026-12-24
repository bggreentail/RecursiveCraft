package dev.recursivecraft.runtime;

import java.lang.reflect.Method;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Resolve a machine's native break target for tool choice only; never move the actual break. */
public final class ToolMiningTarget {
    private ToolMiningTarget() { }
    private static final ClassValue<Optional<Method>> REDIRECT = new ClassValue<>() {
        @Override protected Optional<Method> computeValue(Class<?> type) {
            if (!bounding(type)) return Optional.empty();
            try { return Optional.of(type.getMethod("getMainBlockPos", BlockGetter.class, BlockPos.class)); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { return Optional.empty(); }
        }
    };
    private static boolean bounding(Class<?> type) {
        for (; type != null; type = type.getSuperclass())
            if (type.getName().equals("mekanism.common.block.BlockBounding")) return true;
        return false;
    }
    public static BlockState state(Level level, BlockPos position) {
        if (!level.hasChunkAt(position)) return Blocks.AIR.defaultBlockState();
        BlockState hit = level.getBlockState(position);
        var redirect = REDIRECT.get(hit.getBlock().getClass());
        if (redirect.isEmpty()) return hit;
        try {
            Object result = redirect.get().invoke(null, level, position);
            if (result instanceof BlockPos main && !main.equals(position) && level.hasChunkAt(main)) {
                BlockState target = level.getBlockState(main);
                if (!target.isAir() && !bounding(target.getBlock().getClass())) return target;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
        return hit;
    }
}
