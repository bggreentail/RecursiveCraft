package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.InventoryMenu;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Baked solid shell plus actual translucent optics, not a picture of the world. */
public final class ScannerItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final ModelResourceLocation BODY=ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath("recursivecraft","item/entity_scanner_body"));
    private static final RenderType GLASS=RenderType.entityTranslucentEmissive(
            ResourceLocation.fromNamespaceAndPath("recursivecraft","textures/block/spawner/white.png"),false);
    public ScannerItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),Minecraft.getInstance().getEntityModels());
    }
    @Override public void renderByItem(ItemStack stack,ItemDisplayContext context,PoseStack pose,
                                       MultiBufferSource buffers,int light,int overlay) {
        var mc=Minecraft.getInstance();
        var body=mc.getModelManager().getModel(BODY);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(),
                buffers.getBuffer(RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS)),null,body,
                1,1,1,light,overlay,ModelData.EMPTY,null);
        boolean held=context==ItemDisplayContext.FIRST_PERSON_RIGHT_HAND || context==ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                || context==ItemDisplayContext.THIRD_PERSON_RIGHT_HAND || context==ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        boolean localHeld=held && mc.player!=null && (stack==mc.player.getMainHandItem() || stack==mc.player.getOffhandItem());
        boolean scanning=localHeld && ScannerOverlay.active();
        float time=mc.level==null?0:mc.level.getGameTime()+mc.getTimer().getGameTimeDeltaPartialTick(false);
        var out=buffers.getBuffer(GLASS);
        panel(pose,out,.135F,.305F,.865F,.875F,.50F,0x6ddde8,.075F);
        float sweep=.31F+((time%(scanning?24:100))/(scanning?24:100))*.555F;
        panel(pose,out,.142F,sweep,.858F,sweep+.007F,.497F,scanning?0x62ffac:0x63d9ff,scanning?.85F:.25F);
        for(int x=0;x<2;x++) for(int y=0;y<2;y++) {
            float px=x==0?.155F:.81F,py=y==0?.325F:.833F;
            panel(pose,out,px,py,px+.035F,py+.004F,.496F,0x94e8ff,.75F);
            panel(pose,out,px,py,px+.004F,py+.027F,.496F,0x94e8ff,.75F);
        }
        if (localHeld && (scanning || ScannerOverlay.flash()>0)) {
            panel(pose,out,.18F,.313F,.18F+.64F*ScannerOverlay.progress(),.320F,.495F,0x62ff83,.95F);
            if (ScannerOverlay.flash()>0) panel(pose,out,.135F,.305F,.865F,.875F,.494F,0x62ff83,.12F*ScannerOverlay.flash());
        }
    }
    private static void panel(PoseStack p,VertexConsumer v,float x,float y,float xx,float yy,float z,int c,float a) {
        float[][] corners={{x,y},{xx,y},{xx,yy},{x,yy}};
        for(int i=0;i<4;i++) v.addVertex(p.last(),corners[i][0],corners[i][1],z)
                .setColor(c>>16&255,c>>8&255,c&255,Math.round(a*255)).setUv(i==1||i==2?1:0,i>=2?1:0)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(p.last(),0,0,-1);
    }
}
