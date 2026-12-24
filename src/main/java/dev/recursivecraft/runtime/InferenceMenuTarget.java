package dev.recursivecraft.runtime;

import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Reads the menu's own machine reference. Never trusts a position supplied by the client. */
public final class InferenceMenuTarget {
    private InferenceMenuTarget() { }

    public static BlockPos find(AbstractContainerMenu menu) {
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        BlockPos result = find(menu, 0, seen);
        if (result != null) return result;
        for (var slot : menu.slots) {
            if (slot.container instanceof BlockEntity block) return block.getBlockPos();
        }
        return null;
    }

    private static BlockPos find(Object value, int depth, Set<Object> seen) {
        if (value == null || !seen.add(value)) return null;
        if (value instanceof BlockEntity block) return block.getBlockPos();
        if (value instanceof ContainerLevelAccess access) return access.evaluate((level, pos) -> pos).orElse(null);
        if (depth > 1) return null;
        for (Class<?> type = value.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getType().isPrimitive()) continue;
                try {
                    if (!field.trySetAccessible()) continue;
                    Object nested = field.get(value);
                    // Inspect direct references and known menu wrappers only, not an arbitrary world object graph.
                    if (nested instanceof BlockEntity || nested instanceof ContainerLevelAccess
                            || nested instanceof appeng.api.parts.IPart) {
                        BlockPos result = find(nested, depth + 1, seen);
                        if (result != null) return result;
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) { }
            }
        }
        return null;
    }
}
