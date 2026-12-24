package dev.recursivecraft.content;

import appeng.api.AECapabilities;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.*;
import java.util.function.Supplier;

public final class PowerContent {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("recursivecraft");
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("recursivecraft");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"recursivecraft");
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"recursivecraft");
    public static final DeferredBlock<PowerNodeBlock> INPUT=BLOCKS.register("power_input",()->new PowerNodeBlock(BlockBehaviour.Properties.of().strength(2.5f,6).noOcclusion(),true));
    public static final DeferredBlock<PowerNodeBlock> OUTPUT=BLOCKS.register("power_output",()->new PowerNodeBlock(BlockBehaviour.Properties.of().strength(2.5f,6).noOcclusion(),false));
    public static final DeferredItem<BlockItem> INPUT_ITEM=ITEMS.register("power_input",()->new BlockItem(INPUT.get(),new Item.Properties()));
    public static final DeferredItem<BlockItem> OUTPUT_ITEM=ITEMS.register("power_output",()->new BlockItem(OUTPUT.get(),new Item.Properties()));
    public static final Supplier<BlockEntityType<PowerNodeBlockEntity>> NODE=ENTITIES.register("power_node",()->BlockEntityType.Builder.of(PowerNodeBlockEntity::new,INPUT.get(),OUTPUT.get()).build(null));
    public static final Supplier<MenuType<PowerNodeMenu>> MENU=MENUS.register("power_node",()->IMenuTypeExtension.create(PowerNodeMenu::new));
    public static void register(IEventBus bus){BLOCKS.register(bus);ITEMS.register(bus);ENTITIES.register(bus);MENUS.register(bus);}
    public static void capabilities(RegisterCapabilitiesEvent e){
        e.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,NODE.get(),(be,side)->be);
        e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,NODE.get(),PowerNodeBlockEntity::energy);
    }
}
