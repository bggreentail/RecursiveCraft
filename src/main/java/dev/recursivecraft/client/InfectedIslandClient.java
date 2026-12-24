package dev.recursivecraft.client;
import dev.recursivecraft.worldgen.InfectedIsland;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
@EventBusSubscriber(modid="recursivecraft",bus=EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class InfectedIslandClient{
    // Uniform tint over the existing texture detail: grey olive -> sage -> young green.
    public static final int LIGHT_TINT=0xDCB1FF, MEDIUM_TINT=0xE8CBFF, HEAVY_TINT=0xF3E5FF;
    @SubscribeEvent public static void blockColors(RegisterColorHandlersEvent.Block event){
        event.register((state,level,pos,tint)->tint==0?LIGHT_TINT:-1,InfectedIsland.SOIL_LIGHT.get());
        event.register((state,level,pos,tint)->tint==0?MEDIUM_TINT:-1,InfectedIsland.SOIL_MEDIUM.get());
        event.register((state,level,pos,tint)->tint==0?HEAVY_TINT:-1,InfectedIsland.SOIL_HEAVY.get());
        event.register((state,level,pos,tint)->0xCCFFE0,InfectedIsland.VINES.get(),InfectedIsland.VINES_BODY.get());
        event.register((state,level,pos,tint)->0xE5FFCC,InfectedIsland.ROOTS.get());
        event.register((state,level,pos,tint)->0xC2D4AD,InfectedIsland.GEODE_SHELL.get());
        event.register((state,level,pos,tint)->0xFFF2CD,InfectedIsland.GEODE_CALCITE.get());
        event.register((state,level,pos,tint)->0xD4EDB8,InfectedIsland.GEODE_LINING.get());
    }
    @SubscribeEvent public static void itemColors(RegisterColorHandlersEvent.Item event){
        event.register((stack,tint)->tint==0?LIGHT_TINT:-1,InfectedIsland.SOIL_LIGHT.get());
        event.register((stack,tint)->tint==0?MEDIUM_TINT:-1,InfectedIsland.SOIL_MEDIUM.get());
        event.register((stack,tint)->tint==0?HEAVY_TINT:-1,InfectedIsland.SOIL_HEAVY.get());
        event.register((stack,tint)->0xCCFFE0,InfectedIsland.VINES.get(),InfectedIsland.VINES_BODY.get());
        event.register((stack,tint)->0xE5FFCC,InfectedIsland.ROOTS.get());
        event.register((stack,tint)->0xC2D4AD,InfectedIsland.GEODE_SHELL.get());
        event.register((stack,tint)->0xFFF2CD,InfectedIsland.GEODE_CALCITE.get());
        event.register((stack,tint)->0xD4EDB8,InfectedIsland.GEODE_LINING.get());
        event.register((stack,tint)->0xBAFFAA,InfectedIsland.STEW.get());
    }
    @SubscribeEvent public static void setup(FMLClientSetupEvent event){event.enqueueWork(()->{
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.GREEN_SMALL.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.GOLD_SMALL.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.VEIN.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.ROOTS.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.BLOSSOM.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.VINES.get(),RenderType.cutout());
        ItemBlockRenderTypes.setRenderLayer(InfectedIsland.VINES_BODY.get(),RenderType.cutout());
    });}
}
