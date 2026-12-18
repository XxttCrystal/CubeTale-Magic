package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.entity.BloomFlower;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * 花之绽放 flower, Dungeons-style chunky proportions: a short 2px stem with two leaves, a big head of five 5x6 outer
 * petals around five 3x4 inner petals and a 4x4 gold pistil. 64x32 box-UV texture, pixel source in
 * {@code design/bloom_flower/}. Petals open while blooming, flare at every wave and close again while withering.
 */
public final class BloomFlowerModel extends EntityModel<BloomFlower> {
    public static final ModelLayerLocation LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "bloom_flower"), "main");
    public static final int PETALS = 5;
    /** Petal pitch (radians, negative tilts the tip up): bud, open, flared at a wave peak. */
    private static final float OUTER_BUD = -1.35f, OUTER_OPEN = -0.38f, OUTER_FLARE = -0.08f;
    private static final float INNER_BUD = -1.45f, INNER_OPEN = -0.85f, INNER_FLARE = -0.55f;

    private final ModelPart root, head, leftLeaf, rightLeaf;
    private final ModelPart[] outer = new ModelPart[PETALS], inner = new ModelPart[PETALS];

    public BloomFlowerModel(ModelPart root) {
        this.root = root.getChild("root");
        ModelPart stem = this.root.getChild("stem");
        this.head = stem.getChild("head");
        this.leftLeaf = stem.getChild("left_leaf");
        this.rightLeaf = stem.getChild("right_leaf");
        for (int i = 0; i < PETALS; i++) {
            outer[i] = head.getChild("outer_" + i).getChild("petal");
            inner[i] = head.getChild("inner_" + i).getChild("petal");
        }
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot().addOrReplaceChild("root", CubeListBuilder.create(), PartPose.offset(0, 24, 0));
        PartDefinition stem = root.addOrReplaceChild("stem",
                CubeListBuilder.create().texOffs(0, 0).addBox(-1, -9, -1, 2, 9, 2), PartPose.ZERO);
        stem.addOrReplaceChild("left_leaf", CubeListBuilder.create().texOffs(40, 0).addBox(0, -0.5f, -1.5f, 6, 1, 3),
                PartPose.offsetAndRotation(1, -3, 0, 0, 0.35f, -0.45f));
        stem.addOrReplaceChild("right_leaf", CubeListBuilder.create().texOffs(40, 0).addBox(0, -0.5f, -1.5f, 6, 1, 3),
                PartPose.offsetAndRotation(-1, -5, 0, 0, Mth.PI + 0.35f, -0.5f));
        PartDefinition head = stem.addOrReplaceChild("head",
                CubeListBuilder.create().texOffs(0, 16).addBox(-2, -2, -2, 4, 2, 4), PartPose.offset(0, -9, 0));
        for (int i = 0; i < PETALS; i++) {
            float yaw = Mth.TWO_PI * i / PETALS;
            head.addOrReplaceChild("outer_" + i, CubeListBuilder.create(), PartPose.rotation(0, yaw, 0))
                    .addOrReplaceChild("petal", CubeListBuilder.create().texOffs(16, 0).addBox(-2.5f, -0.5f, -6, 5, 1, 6),
                            PartPose.offset(0, -0.5f, -1.5f));
            head.addOrReplaceChild("inner_" + i, CubeListBuilder.create(), PartPose.rotation(0, yaw + Mth.PI / PETALS, 0))
                    .addOrReplaceChild("petal", CubeListBuilder.create().texOffs(16, 8).addBox(-1.5f, -0.5f, -4, 3, 1, 4),
                            PartPose.offset(0, -1.2f, -1));
        }
        return LayerDefinition.create(mesh, 64, 32);
    }

    /** 0 bud .. 1 open, rising with a slight overshoot. */
    public static float bloom(float age) {
        float t = Mth.clamp(age / BloomFlower.BLOOM, 0, 1);
        float back = 1.7f;
        float u = t - 1;
        return 1 + (back + 1) * u * u * u + back * u * u;
    }

    /** 0..1 flare right after each wave, fading over 8 ticks. */
    public static float pulse(float age) {
        float best = 0;
        for (int i = 0; i < BloomFlower.WAVES; i++) {
            float since = age - BloomFlower.waveTick(i);
            if (since >= 0 && since < 8) best = Math.max(best, since < 1.5f ? since / 1.5f : 1 - (since - 1.5f) / 6.5f);
        }
        return best;
    }

    public static float pulse(BloomFlower flower, float age) {
        float best = 0;
        for (int i = 0; i < flower.pulseCount(); i++) {
            float since = age - flower.pulseTick(i);
            if (since >= 0 && since < 8) best = Math.max(best, since < 1.5f ? since / 1.5f : 1 - (since - 1.5f) / 6.5f);
        }
        return best;
    }

    /** 0 alive .. 1 fully withered. */
    public static float wither(float age) {
        return Mth.clamp((age - (BloomFlower.LIFETIME - BloomFlower.WITHER)) / BloomFlower.WITHER, 0, 1);
    }

    public static float wither(BloomFlower flower, float age) {
        return Mth.clamp((age - (flower.lifetimeTicks() - BloomFlower.WITHER)) / BloomFlower.WITHER, 0, 1);
    }

    @Override
    public void setupAnim(BloomFlower entity, float limbSwing, float limbSwingAmount, float ageInTicks, float headYaw, float headPitch) {
        float age = entity.age() + (ageInTicks - entity.tickCount);
        float open = bloom(age) * (1 - wither(entity, age));
        float flare = pulse(entity, age);
        float sway = Mth.sin(age * 0.09f) * 0.06f;
        for (int i = 0; i < PETALS; i++) {
            // A small per-petal wobble keeps the ring from looking stamped.
            float wobble = Mth.sin(age * 0.15f + i * 1.7f) * 0.03f;
            outer[i].xRot = Mth.lerp(open, OUTER_BUD, Mth.lerp(flare, OUTER_OPEN, OUTER_FLARE)) + wobble;
            inner[i].xRot = Mth.lerp(open, INNER_BUD, Mth.lerp(flare, INNER_OPEN, INNER_FLARE)) - wobble;
        }
        head.zRot = sway;
        head.xRot = Mth.cos(age * 0.07f) * 0.04f;
        float squash = 1 + flare * 0.12f;
        head.xScale = head.zScale = squash;
        head.yScale = 1 / squash;
        leftLeaf.zRot = -0.45f + Mth.sin(age * 0.11f) * 0.05f + flare * 0.12f;
        rightLeaf.zRot = -0.5f + Mth.sin(age * 0.11f + 1.3f) * 0.05f + flare * 0.12f;
    }

    @Override
    public void renderToBuffer(PoseStack pose, VertexConsumer consumer, int light, int overlay, int colour) {
        root.render(pose, consumer, light, overlay, colour);
    }
}
