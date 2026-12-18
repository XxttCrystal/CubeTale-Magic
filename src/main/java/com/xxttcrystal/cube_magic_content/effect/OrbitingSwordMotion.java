package com.xxttcrystal.cube_magic_content.effect;

import net.minecraft.world.phys.Vec3;

/** Shared, continuous orbital geometry. Every position is relative to the caster's feet. */
public final class OrbitingSwordMotion {
    public static final int COUNT = 3;
    public static final double ORBIT_RADIUS = 2;
    public static final double ORBIT_TICKS = 40.0 / 1.5;
    /** One full turn opposite the orbit, about each sword's own centre in its orbital frame. */
    public static final double SPIN_TICKS = 20.0 / 3;
    public static final double HEIGHT = 1.05;
    /** NONE item display context, rotated 45 degrees around Z before applying the blade basis. */
    public static final float ITEM_SCALE = 1.35f;
    // Vanilla 16px iron_sword: blade base is the image centre and its tip is at pixel (15.5, 0.5).
    public static final double BLADE_LENGTH = 15 / 16.0 * Math.sqrt(0.5) * ITEM_SCALE;

    /** The centre stays exactly two horizontal blocks from the caster at every time, including sub-ticks. */
    public static Vec3 center(int index, double ageTicks) {
        double angle = angle(index, ageTicks);
        return new Vec3(ORBIT_RADIUS * Math.cos(angle), HEIGHT, ORBIT_RADIUS * Math.sin(angle));
    }

    /**
     * Actual iron blade endpoints, its spinning direction and the face normal. Self-spin is about the sword's
     * centre and face normal; neither it nor the gentle pitch changes the orbit. No hit timer enters this path.
     */
    public static Frame frame(int index, double ageTicks) {
        double angle = angle(index, ageTicks);
        double pitch = 0.12 * Math.sin(ageTicks * Math.PI / 40 + index * Math.PI * 2 / COUNT);
        double cp = Math.cos(pitch), sp = Math.sin(pitch);
        Vec3 radial = new Vec3(Math.cos(angle) * cp, sp, Math.sin(angle) * cp);
        Vec3 normal = new Vec3(-Math.cos(angle) * sp, cp, -Math.sin(angle) * sp);
        double spin = -ageTicks * Math.PI * 2 / SPIN_TICKS;
        Vec3 direction = radial.scale(Math.cos(spin)).add(radial.cross(normal).scale(Math.sin(spin)));
        Vec3 center = center(index, ageTicks);
        return new Frame(center, center, center.add(direction.scale(BLADE_LENGTH)), direction, normal);
    }

    private static double angle(int index, double ageTicks) {
        if (index < 0 || index >= COUNT || !Double.isFinite(ageTicks))
            throw new IllegalArgumentException("Sword index 0..2 and finite age required");
        return ageTicks * Math.PI * 2 / ORBIT_TICKS + index * Math.PI * 2 / COUNT;
    }

    public record Frame(Vec3 center, Vec3 bladeRoot, Vec3 bladeTip, Vec3 direction, Vec3 normal) {}

    private OrbitingSwordMotion() {}
}
