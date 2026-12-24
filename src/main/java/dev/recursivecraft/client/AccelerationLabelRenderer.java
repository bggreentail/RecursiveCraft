package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.recursivecraft.content.AccelerationLabelEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 把加速状态画在方块<b>六个面</b>上，抄的是无用之物（useless_mod）
 * {@code BeefTimeAccelerationRenderer} 的画法：两行字、每行都从面中心往外挪 0.506 格、
 * 整行按字宽水平居中、缩放固定 1/50。
 *
 * <p>唯一与参考不同的是<b>内容</b>：这里保留本模组原来的文案
 * 「加速 ×N」（白字）与「剩余 N 秒」（灰字），不是参考的 {@code x4.0} / {@code 2.35s}。
 * 参考那两行本来就是「倍率 + 剩余秒数」，所以拆行不丢信息，还能避免中文那一长串横向顶出方块面。
 */
@OnlyIn(Dist.CLIENT)
public final class AccelerationLabelRenderer extends EntityRenderer<AccelerationLabelEntity> {
    /** 与参考实现相同的缩放：1/50，9px 的默认字宽正好落在方块面内。 */
    private static final float TEXT_SCALE = 0.02F;
    /** 与方块面的距离：0.5 是半格，多出的 0.006 防止与面共面闪烁。 */
    private static final float FACE_OFFSET = 0.506F;
    /** 两行分别落在面中心上下：参考实现就是 -0.08 / +0.12。 */
    private static final float SPEED_Y = -0.08F;
    private static final float TIME_Y = 0.12F;
    private static final int SPEED_COLOR = 0xFFFFFF;
    private static final int TIME_COLOR = 0xD3D3D3;

    private final Font font;

    public AccelerationLabelRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.font = context.getFont();
        this.shadowRadius = 0f;
    }

    @Override
    public void render(AccelerationLabelEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        // 机器被拆掉后锚点会是空气：这时不该在虚空里画字。
        if (entity.level().getBlockState(entity.anchor()).isAir()) return;
        String speed = "加速 ×" + entity.getFactor();
        String remaining = dev.recursivecraft.runtime.AccelerationTimeText.remaining(entity.getSeconds());
        for (Direction face : Direction.values()) {
            renderText(poseStack, buffer, speed, face, SPEED_Y, SPEED_COLOR, packedLight);
            renderText(poseStack, buffer, remaining, face, TIME_Y, TIME_COLOR, packedLight);
        }
    }

    private void renderText(PoseStack poseStack, MultiBufferSource buffer, String text, Direction face,
                            float y, int color, int packedLight) {
        poseStack.pushPose();
        moveToFace(poseStack, face);
        poseStack.scale(TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE);
        float x = -this.font.width(text) / 2f;
        // 参考实现把世界单位的 y 换算回缩放前的像素单位再交给字体，这里照抄。
        this.font.drawInBatch(text, x, y / TEXT_SCALE, color, false, poseStack.last().pose(), buffer,
                Font.DisplayMode.NORMAL, 0, packedLight);
        poseStack.popPose();
    }

    private static void moveToFace(PoseStack poseStack, Direction face) {
        switch (face) {
            case UP -> {
                poseStack.translate(0f, FACE_OFFSET, 0f);
                poseStack.mulPose(Axis.XP.rotationDegrees(-90f));
            }
            case DOWN -> {
                poseStack.translate(0f, -FACE_OFFSET, 0f);
                poseStack.mulPose(Axis.XP.rotationDegrees(90f));
            }
            case NORTH -> {
                poseStack.translate(0f, 0f, -FACE_OFFSET);
                poseStack.mulPose(Axis.YP.rotationDegrees(180f));
            }
            case SOUTH -> poseStack.translate(0f, 0f, FACE_OFFSET);
            case WEST -> {
                poseStack.translate(-FACE_OFFSET, 0f, 0f);
                poseStack.mulPose(Axis.YP.rotationDegrees(-90f));
            }
            case EAST -> {
                poseStack.translate(FACE_OFFSET, 0f, 0f);
                poseStack.mulPose(Axis.YP.rotationDegrees(90f));
            }
        }
    }

    @Override
    public ResourceLocation getTextureLocation(AccelerationLabelEntity entity) {
        return null;
    }
}
