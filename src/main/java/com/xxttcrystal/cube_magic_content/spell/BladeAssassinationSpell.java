package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.entity.DragonClaw;
import com.xxttcrystal.cube_magic_content.network.BladeAssassinationPayload;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Three independent, piercing physical claws; Dark is the character skill's display element. */
public final class BladeAssassinationSpell extends Spell {
    public static final ResourceLocation CAST_ANIMATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "blade_assassination_cast");
    public static final int COOLDOWN = 200;
    public static final double RANGE = 14;
    public static final double SPEED = 1;
    public static final float WING_ANGLE = 16;
    public static final float WIDTH = 1.5f, HEIGHT = 2.2f;
    public static final TargetRule RULE = TargetRule.SELF;

    public BladeAssassinationSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).manaCost(0).cooldown(COOLDOWN)
                .primaryElement(ElementTypes.DARK.getKey()).noBook()
                .animation(SpellPhase.RESOLVE, CAST_ANIMATION).build());
    }

    @Override public boolean characterSkill() { return true; }
    @Override public TargetRule targetRule() { return RULE; }

    @Override public void onResolve(SpellCastContext context) {
        Vec3 aim = context.aimDirection();
        float aimPitch = aimPitch(aim);
        float aimYaw = aimYaw(aim, context.aimYaw());
        for (int lane = -1; lane <= 1; lane++) DragonClaw.launch(context, lane, aimPitch, aimYaw);
        var origin = context.caster().position();
        var level = context.level();
        PacketDistributor.sendToPlayersNear(level, null, origin.x, origin.y + 1.1, origin.z, 64,
                new BladeAssassinationPayload(BladeAssassinationPayload.KIND_CAST, origin, aimPitch, aimYaw,
                        0, context.caster().getId(), level.getRandom().nextInt()));
        level.playSound(null, origin.x, origin.y + 0.9, origin.z,
                SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.15f, 0.62f);
        level.playSound(null, origin.x, origin.y + 0.9, origin.z,
                SoundEvents.PHANTOM_BITE, SoundSource.PLAYERS, 0.75f, 0.58f);
        level.playSound(null, origin.x, origin.y + 0.9, origin.z,
                SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.65f, 1.35f);
    }

    public static float aimPitch(Vec3 look) {
        if (look.lengthSqr() <= 1e-12) return 0f;
        Vec3 unit = look.normalize();
        return (float) Math.toDegrees(-Math.asin(Mth.clamp(unit.y, 0.0, 1.0)));
    }

    public static float aimYaw(Vec3 look, float fallbackYaw) {
        return look.horizontalDistanceSqr() > 1e-10
                ? (float) Math.toDegrees(Math.atan2(-look.x, look.z))
                : fallbackYaw;
    }

    public static Vec3 direction(float yaw, int lane) {
        return direction(0f, yaw, lane);
    }

    public static Vec3 direction(float pitch, float yaw, int lane) {
        damageMultiplier(lane); // Reject malformed lane indices before deriving an aim.
        Vec3 forward = Vec3.directionFromRotation(pitch, yaw).normalize();
        if (lane == 0) return forward;
        Vec3 right = Vec3.directionFromRotation(0f, yaw + 90f).normalize();
        double angle = Math.toRadians(lane * WING_ANGLE);
        return forward.scale(Math.cos(angle)).add(right.scale(Math.sin(angle))).normalize();
    }

    public static AABB body(Vec3 feet) {
        return new AABB(feet.x - WIDTH / 2, feet.y, feet.z - WIDTH / 2,
                feet.x + WIDTH / 2, feet.y + HEIGHT, feet.z + WIDTH / 2);
    }

    public static double damageMultiplier(int lane) {
        if (lane < -1 || lane > 1) throw new IllegalArgumentException("claw lane must be -1, 0 or 1");
        return lane == 0 ? 1.5 : 1.2;
    }
}
