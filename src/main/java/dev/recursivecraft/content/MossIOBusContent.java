package dev.recursivecraft.content;

import appeng.items.parts.PartItem;
import appeng.menu.implementations.MenuTypeBuilder;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

public final class MossIOBusContent {
    private MossIOBusContent() {}
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("recursivecraft");
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU,"recursivecraft");
    public static final DeferredItem<PartItem<MossIOBusPart>> BUS = ITEMS.register("moss_io_bus", () -> new PartItem<>(new Item.Properties(),MossIOBusPart.class,MossIOBusPart::new));
    public static final Supplier<MenuType<MossIOBusMenu>> MENU = MENUS.register("moss_io_bus", () -> MenuTypeBuilder.<MossIOBusMenu,MossIOBusPart>create(MossIOBusMenu::new,MossIOBusPart.class).buildUnregistered(ResourceLocation.parse("recursivecraft:moss_io_bus")));
    public static void register(IEventBus bus) {
        appeng.api.parts.PartModels.registerModels(appeng.items.parts.PartModelsHelper.createModels(MossIOBusPart.class));
        ITEMS.register(bus); MENUS.register(bus); bus.addListener(MossIOBusContent::creative);
    }
    public static void setup() {
        registerUpgrades(BUS.get());
        registerUpgrades(MossInterfaceContent.ITEM.get());
    }
    private static void registerUpgrades(net.minecraft.world.level.ItemLike item){
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.SPEED_CARD,item,4);
        appeng.api.upgrades.Upgrades.add(ModContent.SPEED_CARD,item,1);
        appeng.api.upgrades.Upgrades.add(ModContent.SPEED_CARD_2,item,1);
        appeng.api.upgrades.Upgrades.add(ModContent.SPEED_CARD_3,item,1);
        appeng.api.upgrades.Upgrades.add(ModContent.SPEED_CARD_4,item,1);
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.CAPACITY_CARD,item,5);
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.FUZZY_CARD,item,1);
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.REDSTONE_CARD,item,1);
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.INVERTER_CARD,item,1);
        appeng.api.upgrades.Upgrades.add(appeng.core.definitions.AEItems.CRAFTING_CARD,item,1);
    }
    private static void creative(BuildCreativeModeTabContentsEvent event) { } // Legacy parts remain loadable; new interfaces are blocks.
}
