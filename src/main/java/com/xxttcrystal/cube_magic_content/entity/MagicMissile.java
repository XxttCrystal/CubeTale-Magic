package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.SpellProjectile;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.SpellTrail;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Magic missile shot: a blue-white glowing bolt with a light trail; bursts into sparks on impact. */
public class MagicMissile extends SpellProjectile {
    private static final List<SpellTrail> TRAILS = List.of(
            SpellTrail.glow(0.34f, 10, 0xD07FB2FF, 0x002A5CFF),
            SpellTrail.glow(0.12f, 6, 0xFFFFFFFF, 0x00A8D4FF));

    public MagicMissile(EntityType<? extends MagicMissile> type, Level level) {
        super(type, level);
    }

    @Override
    public List<SpellTrail> trails() { return TRAILS; }

    @Override
    protected void impact(ServerLevel level, Vec3 point, HitResult hit) {
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, point.x, point.y, point.z, 10, 0.1, 0.1, 0.1, 0.25);
        level.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 4, 0.05, 0.05, 0.05, 0.04);
    }
}
