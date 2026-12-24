package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/** Soft diffuse for sampled artwork. The vanilla lightmap and fog remain active. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class CarpetReliefShader {
    private static ShaderInstance shader;
    static ShaderInstance get(){return shader;}
    @SubscribeEvent public static void register(RegisterShadersEvent event)throws java.io.IOException {
        event.registerShader(new ShaderInstance(event.getResourceProvider(),ResourceLocation.parse("recursivecraft:mycelial_carpet"),DefaultVertexFormat.NEW_ENTITY),value->shader=value);
    }
}
