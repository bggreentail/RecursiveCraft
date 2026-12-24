package dev.recursivecraft.content;

import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

public final class ContainerPlannerContent {
    private ContainerPlannerContent() {}
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("recursivecraft");
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("recursivecraft");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, "recursivecraft");
    public static final DeferredBlock<ContainerPlannerBlock> BLOCK = BLOCKS.register("container_planner",
            () -> new ContainerPlannerBlock(BlockBehaviour.Properties.of().strength(2.5F, 3600000F)));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.register("container_planner", () -> new BlockItem(BLOCK.get(), new Item.Properties()));
    public static final Supplier<BlockEntityType<ContainerPlannerBlockEntity>> ENTITY = ENTITIES.register("container_planner",
            () -> BlockEntityType.Builder.of(ContainerPlannerBlockEntity::new, BLOCK.get()).build(null));
    public static void register(IEventBus bus) {
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.REDSTONE_BLOCKS) event.accept(ITEM.get());
        });
        // Deliberately no world node/item capability: the private grid cannot join a cable or feed itself.
    }
}
