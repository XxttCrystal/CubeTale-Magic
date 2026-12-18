package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageTransformEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.LivingDeathConfirmedEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.NeoForge;

/** Associates the two components and confirmed death with exactly one synchronous judgment attack. */
public final class LightningJudgmentDamage {
    private static final ThreadLocal<Hit> CURRENT = new ThreadLocal<>();
    private LightningJudgmentDamage() {}

    private static final class Hit {
        final LivingEntity target;
        final DamageSource primary, secondary;
        final float extra;
        DamageTransformEvent primaryTransform, secondaryTransform;
        boolean killed;
        Hit(LivingEntity target, DamageSource primary, DamageSource secondary, float extra) {
            this.target = target; this.primary = primary; this.secondary = secondary; this.extra = extra;
        }
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(LightningJudgmentDamage::transform);
        NeoForge.EVENT_BUS.addListener(LightningJudgmentDamage::died);
    }

    private static void transform(DamageTransformEvent event) {
        Hit hit = CURRENT.get();
        if (hit == null || event.getEntity() != hit.target) return;
        if (event.getOriginalSource() == hit.primary && hit.primaryTransform == null) {
            hit.primaryTransform = event;
            if (hit.extra > 0) event.addSecondaryDamage(hit.secondary, hit.extra);
        } else if (event.getOriginalSource() == hit.secondary && hit.secondaryTransform == null) {
            hit.secondaryTransform = event;
        }
    }

    private static void died(LivingDeathConfirmedEvent event) {
        Hit hit = CURRENT.get();
        if (hit == null || event.getEntity() != hit.target) return;
        DamageSource primary = hit.primaryTransform == null ? hit.primary : hit.primaryTransform.getSource();
        DamageSource secondary = hit.secondaryTransform == null ? hit.secondary : hit.secondaryTransform.getSource();
        if (event.source() == primary || event.source() == secondary) hit.killed = true;
    }

    /** Returns confirmed death, never merely health <= 0 or an accepted hit. Nested attacks retain their scope. */
    public static boolean hurt(LivingEntity target, DamageSource primary, float amount,
                               DamageSource secondary, float extra) {
        Hit previous = CURRENT.get(), hit = new Hit(target, primary, secondary, extra);
        CURRENT.set(hit);
        try {
            SpellDamage.hurt(target, primary, amount);
            return hit.killed;
        } finally {
            if (previous == null) CURRENT.remove(); else CURRENT.set(previous);
        }
    }
}
