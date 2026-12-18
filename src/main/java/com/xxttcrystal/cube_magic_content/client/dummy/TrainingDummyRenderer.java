package com.xxttcrystal.cube_magic_content.client.dummy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Training dummy renderer. Hits never tint the model red: the dummy wobbles about its foot, away from the hit, on a
 * damped spring simulated by the entity. Finite-mode deaths topple it over in the last push direction. The round
 * base is drawn separately so it stays flat on the ground while the rest tilts.
 */
public class TrainingDummyRenderer extends LivingEntityRenderer<TrainingDummy, TrainingDummyModel> {
    public static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/entity/training_dummy.png");

    public TrainingDummyRenderer(EntityRendererProvider.Context context) {
        super(context, new TrainingDummyModel(context.bakeLayer(TrainingDummyModel.LAYER)), 0.4f);
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new ItemInHandLayer<>(this, context.getItemInHandRenderer()));
        addLayer(new CustomHeadLayer<>(this, context.getModelSet(), context.getItemInHandRenderer()));
    }

    @Override
    public void render(TrainingDummy entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        model.base().visible = false;
        super.render(entity, yaw, partial, pose, buffers, light);
        model.base().visible = true;
        if (entity.isInvisible()) return;
        // The flat base: yaw only, same model transform as LivingEntityRenderer without the tilt.
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(180 - Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot)));
        pose.scale(-1, -1, 1);
        pose.translate(0, -1.501f, 0);
        model.base().render(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light, OverlayTexture.NO_OVERLAY);
        pose.popPose();
        renderChestStats(entity, partial, pose, buffers);
    }

    @Override
    protected void setupRotations(TrainingDummy entity, PoseStack pose, float bob, float bodyYaw, float partial, float scale) {
        pose.mulPose(bodyRotation(entity, bodyYaw, partial));
    }

    private static Quaternionf bodyRotation(TrainingDummy entity, float bodyYaw, float partial) {
        // World-space tilt about the foot: positive x/z lean the top toward +X/+Z.
        float tiltX = entity.tiltX(partial), tiltZ = entity.tiltZ(partial);
        float death = entity.deathTicks() > 0
                ? Mth.clamp((entity.deathTicks() + partial - 1) / (TrainingDummy.DEATH_TICKS * 0.6f), 0, 1) : 0;
        if (death > 0) {
            float fall = Mth.HALF_PI * 0.94f * death * death;
            tiltX += entity.fallX() * fall;
            tiltZ += entity.fallZ() * fall;
        }
        float angle = Mth.sqrt(tiltX * tiltX + tiltZ * tiltZ);
        Quaternionf rotation = new Quaternionf();
        if (angle > 1.0E-4f) rotation.mul(Axis.of(new Vector3f(tiltZ / angle, 0, -tiltX / angle)).rotation(angle));
        return rotation.mul(Axis.YP.rotationDegrees(180 - bodyYaw));
    }

    /** Always present in the world, even without targeting the dummy or opening its report. */
    private void renderChestStats(TrainingDummy entity, float partial, PoseStack pose, MultiBufferSource buffers) {
        if (entityRenderDispatcher.distanceToSqr(entity) > 32 * 32) return;
        Component dps = Component.translatable("gui.cube_magic_content.dummy.chest_dps", DummyScreen.num(entity.recentDps()));
        Component health = Component.translatable("gui.cube_magic_content.dummy.chest_health",
                DummyScreen.num(Vitality.getLogicalHealth(entity)), DummyScreen.num(entity.getMaxHealth()));
        Font font = getFont();
        float scale = Math.min(0.012f, 0.8f / Math.max(1, Math.max(font.width(dps), font.width(health))));
        float bodyYaw = Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        float entityScale = entity.getScale();
        Vector3f chest = new Vector3f(0, 1.12f, 0).rotate(bodyRotation(entity, bodyYaw, partial)).mul(entityScale);
        Vec3 anchor = new Vec3(chest.x, chest.y, chest.z);
        // Place the billboard on the viewer's side of the chest, clear of armor even at oblique angles.
        Vec3 towardCamera = entityRenderDispatcher.camera.getPosition().subtract(entity.getPosition(partial)).subtract(anchor).normalize();
        anchor = anchor.add(towardCamera.scale(0.7 * entityScale));
        pose.pushPose();
        pose.translate(anchor.x, anchor.y, anchor.z);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        pose.scale(scale * entityScale, -scale * entityScale, scale * entityScale);
        font.drawInBatch8xOutline(dps.getVisualOrderText(), -font.width(dps) / 2f, -11, 0xFFFFF07A, 0xFF242430,
                pose.last().pose(), buffers, LightTexture.FULL_BRIGHT);
        font.drawInBatch8xOutline(health.getVisualOrderText(), -font.width(health) / 2f, 2, 0xFFFFFFFF, 0xFF242430,
                pose.last().pose(), buffers, LightTexture.FULL_BRIGHT);
        pose.popPose();
    }

    /** No red hurt/death overlay; the white overlay channel stays off too. */
    @Override
    protected float getWhiteOverlayProgress(TrainingDummy entity, float partial) { return 0; }

    @Override
    protected boolean shouldShowName(TrainingDummy entity) {
        return entity.hasCustomName() && super.shouldShowName(entity);
    }

    @Override
    public ResourceLocation getTextureLocation(TrainingDummy entity) { return TEXTURE; }
}
