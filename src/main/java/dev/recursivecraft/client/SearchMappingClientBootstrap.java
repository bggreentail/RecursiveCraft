package dev.recursivecraft.client;

import dev.recursivecraft.network.SearchPayloads;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Separate setup avoids coupling search synchronization to terminal UI reply handlers. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class SearchMappingClientBootstrap {
    private SearchMappingClientBootstrap(){}
    @SubscribeEvent public static void setup(FMLClientSetupEvent event){event.enqueueWork(()->SearchPayloads.Mappings.CLIENT_HANDLER=EnhancedSearchCatalog::receive);}
}
