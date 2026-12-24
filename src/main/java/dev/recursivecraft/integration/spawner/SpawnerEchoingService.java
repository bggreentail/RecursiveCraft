package dev.recursivecraft.integration.spawner;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.item.ItemEntity;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

/** Implements Apothic Spawners' echoing loot copies without a hard dependency. */
public final class SpawnerEchoingService {
    public static final String ECHOING_TAG = "recursivecraft:spawner_echoing";

    private SpawnerEchoingService() {
    }

    public static void onLivingDrops(LivingDropsEvent event) {
        int copies = event.getEntity().getPersistentData().getInt(ECHOING_TAG);
        if (copies <= 0 || event.getDrops().isEmpty()) return;
        List<ItemEntity> additions = new ArrayList<>();
        for (ItemEntity drop : List.copyOf(event.getDrops())) {
            for (int copy = 0; copy < copies; copy++) {
                additions.add(new ItemEntity(
                        drop.level(), drop.getX(), drop.getY(), drop.getZ(),
                        drop.getItem().copy()));
            }
        }
        event.getDrops().addAll(additions);
    }
}
