package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.SpellProjectile;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.SpellTrail;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Fireball spell shot: drawn with the vanilla fire charge texture, sheds flame particles and leaves an orange
 * glow ribbon. Flight emits no smoke; the impact retains its short smoke burst. Never sets blocks on fire.
 */
public class FireballShot extends SpellProjectile implements ItemSupplier {
    private static final ItemStack SPRITE = new ItemStack(Items.FIRE_CHARGE);
    private static final List<SpellTrail> TRAILS = List.of(
            SpellTrail.glow(0.32f, 9, 0xE0FFA040, 0x00FF4A10));

    public FireballShot(EntityType<? extends FireballShot> type, Level level) {
        super(type, level);
    }

    @Override
    public List<SpellTrail> trails() { return TRAILS; }

    /** Drawn with the vanilla fire charge sprite. */
    @Override
    public ItemStack getItem() { return SPRITE; }

    @Override
    protected void clientTick(Vec3 from, Vec3 to) {
        // Particles spawned right at the caster's face would cover the first-person view.
        if (tickCount < 3) return;
        var random = level().random;
        double y = getBbHeight() / 2;
        for (int i = 0; i < 2; i++) {
            Vec3 p = from.lerp(to, random.nextDouble());
            level().addParticle(ParticleTypes.FLAME, p.x + (random.nextDouble() - 0.5) * 0.15, p.y + y + (random.nextDouble() - 0.5) * 0.15,
                    p.z + (random.nextDouble() - 0.5) * 0.15, 0, 0.01, 0);
        }
    }

    @Override
    protected void impact(ServerLevel level, Vec3 point, HitResult hit) {
        level.sendParticles(ParticleTypes.FLAME, point.x, point.y, point.z, 12, 0.15, 0.15, 0.15, 0.06);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, point.x, point.y, point.z, 3, 0.1, 0.1, 0.1, 0.02);
    }
}
