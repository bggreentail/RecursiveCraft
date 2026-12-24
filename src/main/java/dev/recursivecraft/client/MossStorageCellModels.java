package dev.recursivecraft.client;

import appeng.api.client.StorageCellModels;
import java.util.List;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ModelEvent;

/** Models for cells mounted in AE drives; the native drive still owns slots and status LEDs. */
@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class MossStorageCellModels {
    private static final List<String> TIERS = List.of("1k", "4k", "16k", "64k", "256k", "1m", "4m", "16m", "64m", "256m");
    private MossStorageCellModels() { }
    public static ResourceLocation model(int tier) {
        return model(tier + "k");
    }
    public static ResourceLocation model(String tier) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "block/drive/cells/moss_storage_cell_" + tier);
    }
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            for (String tier : TIERS) {
                var id = ResourceLocation.fromNamespaceAndPath("recursivecraft", "moss_storage_component_" + tier);
                var item = BuiltInRegistries.ITEM.getOptional(id).orElseThrow(() -> new IllegalStateException("Missing storage cell " + id));
                StorageCellModels.registerModel(item, model(tier));
            }
        });
    }
    @SubscribeEvent
    public static void registerAdditional(ModelEvent.RegisterAdditional event) {
        for (String tier : TIERS) event.register(ModelResourceLocation.standalone(model(tier)));
    }
}
