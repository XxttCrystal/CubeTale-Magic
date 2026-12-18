package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.DragonRoarPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSector;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public final class DragonRoarSpell extends Spell {
    public static final ResourceLocation CAST_ANIMATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_roar_cast");
    public static final int COOLDOWN = 240;
    public static final int STUN_TICKS = 20;
    public static final int FEAR_TICKS = 120;
    private static final float RADIUS = 3, REACH = 6, ANGLE = 42;
    private static final double HALF_HEIGHT = 2.5;
    private static final SpellVolume CIRCLE = SpellVolume.cylinder(RADIUS, HALF_HEIGHT * 2);
    private static final TargetRule RULE = TargetRule.SELF.withIndicators(
            SpellIndicator.circle(SpellIndicator.Anchor.CASTER, RADIUS, 0xA0D07AF4), SpellIndicator.cone(REACH, ANGLE, 0xB0F3A4FF));
    private static final Shockwave PRIMARY_WAVE = Shockwave.builder().outward(0.35f, RADIUS + 0.45f).duration(10)
            .width(0.34f).color(0xFBE8FF, 0x8A32CC).alpha(0.95f, 0).pixel(8).additive().build();
    private static final Shockwave SHADOW_WAVE = Shockwave.builder().outward(0.55f, RADIUS + 0.85f).duration(16)
            .width(0.52f).color(0x631F9E, 0x1E0836).alpha(0.82f, 0).pixel(8).build();
    private static final Shockwave SONIC_RING_NEAR = Shockwave.builder().outward(0.25f, 1.35f).duration(9)
            .width(0.26f).color(0xFBE8FF, 0xB45BFF).alpha(0.92f, 0).pixel(10).additive().build();
    private static final List<ResourceLocation> DRAGON_SONIC_FRAMES = List.of(
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/particle/dragon_sonic_boom_9.png"),
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/particle/dragon_sonic_boom_10.png"),
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/particle/dragon_sonic_boom_11.png"),
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/particle/dragon_sonic_boom_12.png"));
    private static final Shockwave SONIC_RING_MID = Shockwave.builder().outward(0.45f, 2.15f).duration(12)
            .width(0.32f).color(0xFFFFFF, 0xD282FF).alpha(0.92f, 0).sprite(DRAGON_SONIC_FRAMES).additive().build();
    private static final Shockwave SONIC_RING_FAR = Shockwave.builder().outward(0.65f, 2.85f).duration(15)
            .width(0.36f).color(0xCA75FF, 0x4E1380).alpha(0.76f, 0).pixel(8).additive().build();

    public DragonRoarSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).manaCost(0).cooldown(COOLDOWN).noBook()
                .primaryElement(ElementTypes.DARK.getKey())
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.ENDER_DRAGON_GROWL).volume(1.2f).pitch(0.8f))
                .animation(SpellPhase.RESOLVE, CAST_ANIMATION)
                .build());
    }

    @Override public boolean characterSkill() { return true; }
    @Override public TargetRule targetRule() { return RULE; }

    @Override
    public void onResolve(SpellCastContext context) {
        LivingEntity caster = context.caster();
        Vec3 origin = caster.position();
        Vec3 forward = Vec3.directionFromRotation(0, caster.getYRot());
        AABB bounds = new AABB(origin, origin).inflate(REACH, HALF_HEIGHT, REACH).inflate(1e-7);
        for (LivingEntity target : context.level().getEntitiesOfClass(LivingEntity.class, bounds, entity ->
                entity.isAlive() && !entity.isSpectator() && entity.isAttackable() && !entity.isInvulnerable()
                        && !SpellRelations.isAlly(caster, entity) && SpellRelations.canDamage(caster, entity))) {
            if (!hits(origin, forward, target.getBoundingBox())) continue;
            target.addEffect(new MobEffectInstance(ContentEffects.STUN, STUN_TICKS), caster);
            target.addEffect(new MobEffectInstance(ContentEffects.DRAGON_FEAR, FEAR_TICKS), caster);
        }
        Vec3 waveOrigin = origin.add(0, 0.18, 0);
        Shockwaves.spawn(context.level(), waveOrigin, PRIMARY_WAVE);
        Shockwaves.spawn(context.level(), origin.add(0, 0.08, 0), SHADOW_WAVE);
        Vec3 mouth = origin.add(0, caster.getBbHeight() * 0.68, 0);
        Shockwaves.spawn(context.level(), mouth.add(forward.scale(1.1)), forward, SONIC_RING_NEAR);
        Shockwaves.spawn(context.level(), mouth.add(forward.scale(2.6)), forward, SONIC_RING_MID);
        Shockwaves.spawn(context.level(), mouth.add(forward.scale(4.3)), forward, SONIC_RING_FAR);

        int seed = context.level().getRandom().nextInt();
        PacketDistributor.sendToPlayersNear(context.level(), null, origin.x, origin.y, origin.z, 72.0,
                new DragonRoarPayload(origin, forward, seed, 1.0f));
        context.level().playSound(null, origin.x, origin.y, origin.z, SoundEvents.WARDEN_SONIC_BOOM,
                SoundSource.PLAYERS, 0.72f, 0.72f);
        context.level().playSound(null, origin.x, origin.y, origin.z, SoundEvents.ENDER_DRAGON_FLAP,
                SoundSource.PLAYERS, 0.85f, 0.65f);
    }

    public static boolean hits(Vec3 origin, Vec3 forward, AABB box) {
        return CIRCLE.intersects(origin.add(0, -HALF_HEIGHT, 0), box)
                || SpellSector.intersects(origin, forward, REACH, ANGLE / 2, HALF_HEIGHT, box);
    }
}
