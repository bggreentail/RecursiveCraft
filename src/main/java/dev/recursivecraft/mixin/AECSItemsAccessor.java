package dev.recursivecraft.mixin;

import io.github.lounode.ae2cs.common.item.CrystalSeedItem;
import io.github.lounode.ae2cs.common.item.PureCrystalItem;
import java.util.function.Supplier;
import net.neoforged.neoforge.registries.DeferredItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invokes AECS's own registration helper so its seed, item, creative and JEI lists stay aligned. */
@Mixin(targets = "io.github.lounode.ae2cs.common.init.AECSItems", remap = false)
public interface AECSItemsAccessor {
    @Invoker("registerCrystalSeedItem")
    static DeferredItem<CrystalSeedItem> recursivecraft$registerCrystalSeedItem(
            String name, Supplier<CrystalSeedItem> factory) {
        throw new AssertionError("AECSItems accessor was not applied");
    }

    @Invoker("registerPureCrystalItem")
    static DeferredItem<PureCrystalItem> recursivecraft$registerPureCrystalItem(
            String name, Supplier<PureCrystalItem> factory) {
        throw new AssertionError("AECSItems accessor was not applied");
    }
}
