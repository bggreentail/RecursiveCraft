package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Renders an inactive bag shell, or the exact selected tool while keeping the bag item identity. */
public final class ToolBagItemRenderer extends BlockEntityWithoutLevelRenderer {
    public ToolBagItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(),
                Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(
            ItemStack bag,
            ItemDisplayContext context,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            int packedOverlay) {
        ItemStack display = new ItemStack(ModContent.TOOL_BAG_SHELL.get());
        Minecraft minecraft = Minecraft.getInstance();
        // ItemRenderer already translated the custom-rendered bag by -0.5.
        // Undo that before applying the selected item's own GUI/hand transform.
        poseStack.pushPose();
        poseStack.translate(0.5F, 0.5F, 0.5F);
        minecraft.getItemRenderer().renderStatic(display, context, packedLight, packedOverlay,
                poseStack, buffer, minecraft.level, 0);
        poseStack.popPose();
    }
}
