package dev.recursivecraft.content;

import appeng.api.AECapabilities;
import appeng.menu.implementations.MenuTypeBuilder;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.*;

public final class MossInterfaceContent {
    private MossInterfaceContent(){}
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks("recursivecraft");
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems("recursivecraft");
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,"recursivecraft");
    private static final DeferredRegister<MenuType<?>> MENUS=DeferredRegister.create(Registries.MENU,"recursivecraft");
    public static final DeferredBlock<MossInterfaceBlock> BLOCK=BLOCKS.register("moss_interface",()->new MossInterfaceBlock(BlockBehaviour.Properties.of().strength(2.5f,6)));
    public static final DeferredItem<BlockItem> ITEM=ITEMS.register("moss_interface",()->new BlockItem(BLOCK.get(),new Item.Properties()));
    public static final Supplier<BlockEntityType<MossIOInterfaceBlockEntity>> ENTITY=ENTITIES.register("moss_interface",()->BlockEntityType.Builder.of(MossIOInterfaceBlockEntity::new,BLOCK.get()).build(null));
    public static final Supplier<MenuType<MossIOBusMenu>> MENU=MENUS.register("moss_interface",()->MenuTypeBuilder.<MossIOBusMenu,MossIOInterfaceBlockEntity>create(MossIOBusMenu::new,MossIOInterfaceBlockEntity.class).withMenuTitle(be->net.minecraft.network.chat.Component.translatable("block.recursivecraft.moss_interface")).buildUnregistered(ResourceLocation.parse("recursivecraft:moss_interface")));
    public static void register(IEventBus bus){BLOCKS.register(bus);ITEMS.register(bus);ENTITIES.register(bus);MENUS.register(bus);bus.addListener(MossInterfaceContent::capabilities);bus.addListener(MossInterfaceContent::creative);}
    private static void capabilities(RegisterCapabilitiesEvent event){
        event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST,ENTITY.get(),(be,side)->be);
        // Legacy virtual inventory is intentionally suspended. Keep its implementation and saved data,
        // but expose no item inventory / ME storage capability from the replacement interface.
    }
    private static void creative(BuildCreativeModeTabContentsEvent event){if(event.getTabKey()==CreativeModeTabs.REDSTONE_BLOCKS)event.accept(ITEM.get());}
}
