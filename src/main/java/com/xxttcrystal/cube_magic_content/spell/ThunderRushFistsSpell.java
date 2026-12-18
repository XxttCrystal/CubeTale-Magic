package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.ThunderFistPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentSounds;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 奔雷连拳: one segment of a five-punch manual chain (registered as the chain of the same ID). Each punch hits every
 * living entity in the 2.5 x 3.75 rectangle in front of the caster for lightning damage. Punches alternate arms; the chain
 * pays the mana cost once and applies the 8 s cooldown when it ends. Every punch plays one of three hit sounds.
 */
public final class ThunderRushFistsSpell extends Spell {
    public static final int SEGMENTS = 5;
    /** Ticks after a punch before the next is accepted, and the window after which the combo ends. */
    public static final int MIN_INTERVAL = 1, WINDOW = 20;
    /** Horizontal width, forward depth and vertical height of each punch's hit rectangle. */
    public static final float WIDTH = 2.5f, DEPTH = 3.75f, HEIGHT = 2.5f;
    public static final int INDICATOR_COLOR = 0xB07CC8FF;
    public static final SpellFormula DAMAGE = SpellFormula.attribute(Attributes.ATTACK_DAMAGE)
            .plus(ContentSpellScaling.output("lightning", 6, 0.25)).plus(ContentSpellScaling.LEVEL_BONUS);
    public static final ResourceLocation PUNCH_MAIN = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "punch_main");
    public static final ResourceLocation PUNCH_OFF = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "punch_off");
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.NONE, SpellIndicator.line(DEPTH, WIDTH, INDICATOR_COLOR));
    /** Current strands drawn per punch; hit entities each get one, the rest spread over the area. */
    private static final int STRANDS = 6;

    public ThunderRushFistsSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).manaCost(13).manaCostPerLevel(2.7).cooldown(160)
                .primaryElement(ElementTypes.LIGHTNING.getKey()).interrupt(SpellInterruptRules.NONE)
                .rarity(SpellRarity.B).level(1, 9)
                .sound(SpellPhase.RESOLVE, SpellSound.of(ContentSounds.THUNDER_FIST_PUNCH.getId()).pitchVariance(0.08f)).build());
    }

    @Override
    public TargetRule targetRule() { return RULE; }

    @Override
    public List<SpellFormula> descriptionValues() { return List.of(DAMAGE); }

    @Override
    public void onResolve(SpellCastContext context) {
        var caster = context.caster();
        var level = context.level();
        int segment = context.chain() == null ? 0 : context.chain().segment();
        boolean mainArm = segment % 2 == 0;
        PlayerAnimations.play(caster, mainArm ? PUNCH_MAIN : PUNCH_OFF);

        float damage = (float) DAMAGE.evaluate(SpellFormula.Env.of(context));
        var source = DamageHelper.source(level, ModDamageTypes.LIGHTNING, null, caster, caster, null);
        List<Vec3> ends = new ArrayList<>();
        for (Entity victim : SpellArea.inRect(caster, caster.position(), context.aimYaw(), WIDTH, DEPTH, HEIGHT,
                TargetingSpec.LIVING_OTHERS.and(SpellRelations::canDamage))) {
            SpellDamage.hurt(victim, source, damage);
            Vec3 centre = victim.getBoundingBox().getCenter();
            if (ends.size() < STRANDS) ends.add(centre);
        }

        double yaw = Math.toRadians(-context.aimYaw());
        Vec3 forward = new Vec3(Math.sin(yaw), 0, Math.cos(yaw)), side = new Vec3(forward.z, 0, -forward.x);
        var random = caster.getRandom();
        while (ends.size() < STRANDS) {
            ends.add(caster.position().add(forward.scale(0.8 + random.nextDouble() * (DEPTH - 0.8)))
                    .add(side.scale((random.nextDouble() - 0.5) * WIDTH)).add(0, 0.3 + random.nextDouble() * 1.4, 0));
        }
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new ThunderFistPayload(caster.getId(), fist(caster, mainArm, forward, side), ends, random.nextInt()));
    }

    /** The punching fist, ahead of the shoulder of the arm in use. */
    private static Vec3 fist(net.minecraft.world.entity.LivingEntity caster, boolean mainArm, Vec3 forward, Vec3 side) {
        boolean right = (caster.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT) == mainArm;
        // side points to the caster's left; the right fist sits on the negative side.
        return caster.position().add(0, caster.getBbHeight() * 0.62, 0).add(forward.scale(0.75))
                .add(side.scale(right ? -0.3 : 0.3));
    }
}
