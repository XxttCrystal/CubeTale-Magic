package com.xxttcrystal.cube_magic_content.spell;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Launch points around a caster, clipped against nearby blocks. */
final class Launch {
    private Launch() {}

    /** Just in front of the eyes, slightly low so the shot does not cover the first-person view. */
    static Vec3 inFront(LivingEntity caster) {
        Vec3 eye = caster.getEyePosition();
        Vec3 look = caster.getViewVector(1);
        Vec3 up = up(look);
        return reachable(caster, eye.add(look.scale(0.8)).subtract(up.scale(0.25)));
    }

    /** Different radii and golden-angle directions scatter extra shots across a plane behind the caster. */
    static Vec3 scatteredBehind(LivingEntity caster, int index, int count, double phase) {
        Vec3 eye = caster.getEyePosition();
        Vec3 look = caster.getViewVector(1);
        Vec3 up = up(look), right = look.cross(up).normalize();
        double angle = phase + index * Math.PI * (3 - Math.sqrt(5));
        double radius = 0.55 + Math.sqrt((index + 0.5) / Math.max(1, count));
        Vec3 point = eye.subtract(look.scale(0.55)).subtract(up.scale(0.15))
                .add(right.scale(Math.cos(angle) * radius)).add(up.scale(Math.sin(angle) * radius * 0.8));
        return reachable(caster, point);
    }

    /** Camera-up direction perpendicular to {@code look}. */
    private static Vec3 up(Vec3 look) {
        Vec3 worldUp = Math.abs(look.y) > 0.99 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
        Vec3 right = look.cross(worldUp).normalize();
        return right.cross(look).normalize();
    }

    /** A point inside a wall is pulled back to just before the wall, so shots never start inside blocks. */
    private static Vec3 reachable(LivingEntity caster, Vec3 point) {
        Vec3 eye = caster.getEyePosition();
        var hit = caster.level().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        if (hit.getType() == HitResult.Type.MISS) return point;
        return eye.lerp(hit.getLocation(), 0.8);
    }
}
