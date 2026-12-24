package dev.recursivecraft.data;

import dev.recursivecraft.runtime.CraftResource;
import java.util.UUID;
import net.minecraft.core.GlobalPos;

public record SavedPlan(
        UUID id,
        UUID owner,
        GlobalPos networkAnchor,
        CraftResource target,
        long count,
        boolean readyNotified) {

    public SavedPlan notified() {
        return new SavedPlan(id, owner, networkAnchor, target, count, true);
    }
}
