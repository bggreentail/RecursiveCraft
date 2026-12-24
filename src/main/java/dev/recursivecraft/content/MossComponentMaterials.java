package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Stable component IDs; enclosed components are now real universal storage cells. */
@EventBusSubscriber(modid = "recursivecraft", bus = EventBusSubscriber.Bus.MOD)
public final class MossComponentMaterials {
    private MossComponentMaterials() {}
    // One shared order for item registration (JEI fallback) and the creative tab:
    // all bare components first, then all storage cells, each from 1K to 256M.
    public static final List<String> PATHS = List.of(
        "moss_cell_component_1k",
        "moss_cell_component_4k",
        "moss_cell_component_16k",
        "moss_cell_component_64k",
        "moss_cell_component_256k",
        "moss_cell_component_1m",
        "moss_cell_component_4m",
        "moss_cell_component_16m",
        "moss_cell_component_64m",
        "moss_cell_component_256m",
        "moss_storage_component_1k",
        "moss_storage_component_4k",
        "moss_storage_component_16k",
        "moss_storage_component_64k",
        "moss_storage_component_256k",
        "moss_storage_component_1m",
        "moss_storage_component_4m",
        "moss_storage_component_16m",
        "moss_storage_component_64m",
        "moss_storage_component_256m");

    /** Capacities are binary: 1M = 1024K; constructor accepts KiB. */
    public static int capacityKiB(String path) {
        String tier = path.substring("moss_storage_component_".length());
        int magnitude = Integer.parseInt(tier.substring(0, tier.length() - 1));
        return Math.multiplyExact(magnitude, tier.endsWith("m") ? 1024 : 1);
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> PATHS.forEach(path ->
            helper.register(id(path), path.startsWith("moss_storage_component_")
                    ? new dev.recursivecraft.storage.MossStorageCellItem(capacityKiB(path))
                    : new MaterialItem())));
        event.register(Registries.CREATIVE_MODE_TAB, helper -> helper.register(id("component_materials"),
            CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.recursivecraft.component_materials"))
                .icon(() -> new ItemStack(BuiltInRegistries.ITEM.get(id(PATHS.getFirst()))))
                .displayItems((parameters, output) -> PATHS.forEach(path ->
                    output.accept(BuiltInRegistries.ITEM.get(id(path)))))
                .build()));
    }

    private static final class MaterialItem extends Item {
        MaterialItem() { super(new Item.Properties()); }
        @Override
        public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
            super.appendHoverText(stack, context, tooltip, flag);
            tooltip.add(Component.translatable("tooltip.recursivecraft.component_material_only").withStyle(ChatFormatting.GRAY));
        }
    }
}
