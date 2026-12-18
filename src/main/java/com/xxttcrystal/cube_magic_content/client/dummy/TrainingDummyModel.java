package com.xxttcrystal.cube_magic_content.client.dummy;

import com.google.common.collect.ImmutableList;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.resources.ResourceLocation;

/**
 * Training dummy: a burlap target-face sack head on a hay-bale torso, straw arms on a crossbar with wooden stick
 * ends, one oak post and a square plank foot. Head and torso use player proportions so worn armor fits; the legs are
 * empty so leggings and boots wrap the post like on an armor stand. 64x64 box-UV texture, pixel source in
 * {@code design/training_dummy/}. The renderer draws the base on its own so it stays flat while the dummy wobbles.
 */
public final class TrainingDummyModel extends HumanoidModel<TrainingDummy> {
    public static final ModelLayerLocation LAYER =
            new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "training_dummy"), "main");
    /** Straw arms droop 10 degrees below horizontal. */
    private static final float ARM_ROLL = 1.396f;
    private final ModelPart post, base;

    public TrainingDummyModel(ModelPart root) {
        super(root);
        this.post = root.getChild("post");
        this.base = root.getChild("base");
        this.young = false;
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        root.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 0).addBox(-4, -8, -4, 8, 8, 8), PartPose.ZERO);
        root.addOrReplaceChild("hat", CubeListBuilder.create(), PartPose.ZERO);
        root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 16).addBox(-4, 0, -2, 8, 12, 4), PartPose.ZERO);
        root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(32, 0).addBox(-2, -1, -1.5f, 3, 9, 3),
                        PartPose.offsetAndRotation(-4, 1.5f, 0, 0, 0, ARM_ROLL))
                .addOrReplaceChild("hand", CubeListBuilder.create().texOffs(44, 0).addBox(-1.5f, 8, -1, 2, 3, 2), PartPose.ZERO);
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(32, 0).mirror().addBox(-1, -1, -1.5f, 3, 9, 3),
                        PartPose.offsetAndRotation(4, 1.5f, 0, 0, 0, -ARM_ROLL))
                .addOrReplaceChild("hand", CubeListBuilder.create().texOffs(44, 0).mirror().addBox(-0.5f, 8, -1, 2, 3, 2), PartPose.ZERO);
        root.addOrReplaceChild("right_leg", CubeListBuilder.create(), PartPose.offset(-1.9f, 12, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create(), PartPose.offset(1.9f, 12, 0));
        root.addOrReplaceChild("post", CubeListBuilder.create().texOffs(52, 0).addBox(-1, 12, -1, 2, 10, 2), PartPose.ZERO);
        root.addOrReplaceChild("base", CubeListBuilder.create().texOffs(0, 34).addBox(-5, -2, -5, 10, 2, 10),
                PartPose.offset(0, 24, 0));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    protected Iterable<ModelPart> bodyParts() {
        return ImmutableList.of(body, rightArm, leftArm, rightLeg, leftLeg, hat, post, base);
    }

    public ModelPart base() { return base; }

    /** A fixed pose: no walking, head turning or held-item arm poses. */
    @Override
    public void setupAnim(TrainingDummy entity, float limbSwing, float limbSwingAmount, float age, float headYaw, float headPitch) {
        head.xRot = head.yRot = head.zRot = 0;
        body.xRot = body.yRot = body.zRot = 0;
        rightArm.xRot = rightArm.yRot = 0;
        leftArm.xRot = leftArm.yRot = 0;
        rightArm.zRot = ARM_ROLL;
        leftArm.zRot = -ARM_ROLL;
        rightLeg.xRot = leftLeg.xRot = 0;
        hat.copyFrom(head);
    }
}
