package dev.recursivecraft.content;

import io.github.lounode.ae2cs.common.item.CrystalSeedItem;
import io.github.lounode.ae2cs.common.item.PureCrystalItem;
import dev.recursivecraft.mixin.AECSItemsAccessor;
import io.github.lounode.ae2cs.common.init.AECSItems;
import java.util.function.Supplier;
import net.minecraft.world.item.Item;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.DeferredItem;

/** Kept separate so the base mod never resolves Crystal Science classes when it is absent. */
final class MossCrystalScienceIntegration {
    private MossCrystalScienceIntegration() {}

    static DeferredItem<PureCrystalItem> registerPureCrystal() {
        return AECSItemsAccessor.recursivecraft$registerPureCrystalItem(
                "purified_moss_crystal", () -> new PureCrystalItem(new Item.Properties()));
    }

    static DeferredItem<CrystalSeedItem> registerSeed(Supplier<? extends Item> growTo) {
        AECSItems.ITEMS.addAlias(ResourceLocation.parse("recursivecraft:moss_crystal_seed"),
                ResourceLocation.parse("ae2cs:moss_crystal_seed"));
        return AECSItemsAccessor.recursivecraft$registerCrystalSeedItem(
                "moss_crystal_seed", () -> new CrystalSeedItem(new Item.Properties(), growTo));
    }
}
