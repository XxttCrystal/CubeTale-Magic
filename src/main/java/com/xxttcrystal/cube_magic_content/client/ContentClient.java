package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.entity.BloomFlower;
import com.xxttcrystal.cube_magic_content.entity.FireballShot;
import com.xxttcrystal.cube_magic_content.entity.MagicMissile;
import com.xxttcrystal.cube_magic_content.client.dummy.DummyScreen;
import com.xxttcrystal.cube_magic_content.client.dummy.TrainingDummyModel;
import com.xxttcrystal.cube_magic_content.client.dummy.TrainingDummyRenderer;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentMenus;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellEffectRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/** Client registrations of the content mod. */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class ContentClient {
    private ContentClient() {}

    @SubscribeEvent
    static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ContentEntities.MAGIC_MISSILE.get(), MagicMissileRenderer::new);
        event.registerEntityRenderer(ContentEntities.FIREBALL.get(), FireballRenderer::new);
        event.registerEntityRenderer(ContentEntities.BLOOM_FLOWER.get(), BloomFlowerRenderer::new);
        event.registerEntityRenderer(ContentEntities.ORBITING_SWORDS.get(), OrbitingSwordsRenderer::new);
        event.registerEntityRenderer(ContentEntities.WATER_RIPPLE.get(), WaterRippleRenderer::new);
        event.registerEntityRenderer(ContentEntities.DRAGON_CLAW.get(), DragonClawRenderer::new);
        event.registerEntityRenderer(ContentEntities.TRAINING_DUMMY.get(), TrainingDummyRenderer::new);
    }

    @SubscribeEvent
    static void screens(RegisterMenuScreensEvent event) {
        event.register(ContentMenus.TRAINING_DUMMY.get(), DummyScreen::new);
    }

    @SubscribeEvent
    static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(BloomFlowerModel.LAYER, BloomFlowerModel::createLayer);
        event.registerLayerDefinition(TrainingDummyModel.LAYER, TrainingDummyModel::createLayer);
    }

    /**
     * Dungeons-style glowing bolt: a white core cube inside a spinning blue shell, both with a bright rim, wrapped in
     * a soft blue-white halo.
     */
    static final class MagicMissileRenderer extends EntityRenderer<MagicMissile> {
        MagicMissileRenderer(EntityRendererProvider.Context context) { super(context); }

        @Override
        public void render(MagicMissile entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            // Like vanilla throwables: hidden for the first ticks while it is still in the caster's face.
            if (entity.tickCount < 2 && entityRenderDispatcher.camera.getEntity().distanceToSqr(entity) < 12.25) return;
            float age = entity.tickCount + partial;
            pose.pushPose();
            pose.translate(0, entity.getBbHeight() / 2, 0);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(-Mth.lerp(partial, entity.yRotO, entity.getYRot())));
            pose.mulPose(Axis.XP.rotationDegrees(Mth.lerp(partial, entity.xRotO, entity.getXRot())));
            pose.mulPose(Axis.ZP.rotationDegrees(age * 24));
            pose.mulPose(Axis.XP.rotationDegrees(45));
            SpellEffectRenderer.cube(pose, buffers, 0.12f, 0x904F8FFF);
            pose.mulPose(Axis.YP.rotationDegrees(-age * 37));
            SpellEffectRenderer.cube(pose, buffers, 0.06f, 0xE0E8F4FF);
            pose.popPose();
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            SpellEffectRenderer.orb(pose, buffers, 0.3f, 0x704F8FFF);
            pose.popPose();
            super.render(entity, yaw, partial, pose, buffers, light);
        }

        @Override
        protected int getBlockLightLevel(MagicMissile entity, BlockPos pos) { return 15; }

        @Override
        public ResourceLocation getTextureLocation(MagicMissile entity) { return TextureAtlas.LOCATION_BLOCKS; }
    }

    /**
     * 花之绽放 flower at 1.4x model scale: rises out of the ground while blooming, shrinks into it while withering,
     * with a soft gold-pink glow over the pistil that brightens at every wave.
     */
    static final class BloomFlowerRenderer extends EntityRenderer<BloomFlower> {
        static final ResourceLocation TEXTURE =
                ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/entity/bloom_flower.png");
        private static final float SCALE = 1.4f;
        private final BloomFlowerModel model;

        BloomFlowerRenderer(EntityRendererProvider.Context context) {
            super(context);
            model = new BloomFlowerModel(context.bakeLayer(BloomFlowerModel.LAYER));
            shadowRadius = 0.35f;
        }

        @Override
        public void render(BloomFlower entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            float age = entity.age() + partial;
            float grow = Mth.clamp(age / BloomFlower.BLOOM, 0, 1);
            float size = SCALE * (0.35f + 0.65f * grow) * (1 - 0.85f * BloomFlowerModel.wither(entity, age));
            model.setupAnim(entity, 0, 0, entity.tickCount + partial, 0, 0);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(180 - entity.getYRot()));
            pose.scale(-size, -size, size);
            pose.translate(0, -1.501, 0);
            model.renderToBuffer(pose, buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE)), light, OverlayTexture.NO_OVERLAY, -1);
            pose.popPose();
            // Pistil top sits 11px above the ground in model space.
            float glow = 0.3f + 0.7f * BloomFlowerModel.pulse(entity, age);
            if (size > 0.05f) {
                pose.pushPose();
                pose.translate(0, 11 / 16f * size, 0);
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                SpellEffectRenderer.orb(pose, buffers, 0.35f * size * (0.8f + 0.4f * glow),
                        (int) (0x60 * glow) << 24 | 0xFFD38A);
                pose.popPose();
            }
            super.render(entity, yaw, partial, pose, buffers, light);
        }

        @Override
        public ResourceLocation getTextureLocation(BloomFlower entity) { return TEXTURE; }
    }

    /** Vanilla fire charge sprite (as the blaze small fireball draws it) with an orange GLSL glow behind it. */
    static final class FireballRenderer extends ThrownItemRenderer<FireballShot> {
        FireballRenderer(EntityRendererProvider.Context context) { super(context, 0.75f, true); }

        @Override
        public void render(FireballShot entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            // Only hide shots directly in the local first-person view; third-person cameras must see the volley origins.
            var minecraft = net.minecraft.client.Minecraft.getInstance();
            if (entity.tickCount < 2 && minecraft.options.getCameraType().isFirstPerson()
                    && entity.getOwner() == minecraft.player && minecraft.getCameraEntity() == minecraft.player
                    && entityRenderDispatcher.camera.getPosition().distanceToSqr(entity.position()) < 1) return;
            pose.pushPose();
            pose.translate(0, entity.getBbHeight() / 2, 0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            SpellEffectRenderer.orb(pose, buffers, 0.45f, 0x70FF7A20);
            pose.popPose();
            super.render(entity, yaw, partial, pose, buffers, light);
        }
    }
}
