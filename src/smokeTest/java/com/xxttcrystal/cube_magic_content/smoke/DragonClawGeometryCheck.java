package com.xxttcrystal.cube_magic_content.smoke;

import com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Offline checks of the actual claw dimensions, spread and continuous hit geometry. */
public final class DragonClawGeometryCheck {
    private static int checks;
    private static void require(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        checks++;
    }
    private static boolean hits(float yaw, int lane, Vec3 start, double distance, AABB target) {
        return hits(0f, yaw, lane, start, distance, target);
    }
    private static boolean hits(float pitch, float yaw, int lane, Vec3 start, double distance, AABB target) {
        return SpellArea.intersectsSweep(BladeAssassinationSpell.body(start),
                BladeAssassinationSpell.direction(pitch, yaw, lane).scale(distance), target);
    }
    private static AABB target(double x, double y, double z) {
        return new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3);
    }
    public static void main(String[] args) {
        Vec3 feet = new Vec3(0, 0.08, 0);
        for (float yaw : new float[] {0, 45, 90, 180, 270}) {
            var forward = BladeAssassinationSpell.direction(yaw, 0);
            var near = feet.add(forward.scale(1.5));
            var far = feet.add(forward.scale(10));
            int nearHits = 0, farHits = 0;
            for (int lane = -1; lane <= 1; lane++) {
                require(Math.abs(BladeAssassinationSpell.direction(yaw, lane).length() - 1) < 1e-6, "Unit movement vector");
                if (hits(yaw, lane, feet, 14, target(near.x, 0, near.z))) nearHits++;
                if (hits(yaw, lane, feet, 14, target(far.x, 0, far.z))) farHits++;
            }
            require(nearHits == 3, "Nearby target receives all three independent claws at yaw " + yaw);
            require(farHits == 1, "Far central target receives only central claw at yaw " + yaw);
            var wing = feet.add(BladeAssassinationSpell.direction(yaw, 1).scale(10));
            require(hits(yaw, 1, feet, 14, target(wing.x, 0, wing.z)), "Wing reaches its far lane");
            require(!hits(yaw, 0, feet, 14, target(wing.x, 0, wing.z)), "Centre excludes far wing");
        }
        require(hits(0, 0, feet, 1, new AABB(-0.01, 0.4, 0.49, 0.01, 1.2, 0.51)), "Sweep cannot tunnel over a thin target");
        require(!hits(0, 0, feet, 14, target(0, 0, 15.2)), "Target beyond range and claw radius is excluded");
        require(!hits(0, 0, feet, 14, target(0, 2.5, 6)), "Target above flat claw is excluded");
        require(!hits(0, 0, feet, 14, target(0, -2, 6)), "Target below flat claw is excluded");
        require(!hits(0, 0, feet, 14, target(0, 0, -2)), "Behind caster is excluded");
        require(!hits(0, 0, feet, 4, target(0, 0, 6)), "Clipped movement cannot damage beyond endpoint");
        // Y-axis (pitch) aiming checks: upward and downward gaze trajectories.
        Vec3 upDir = BladeAssassinationSpell.direction(-45f, 0f, 0);
        require(upDir.y > 0.7 && Math.abs(upDir.length() - 1) < 1e-6, "Upward pitch produces normalized upward vector");
        Vec3 upTarget = feet.add(upDir.scale(8));
        require(hits(-45f, 0f, 0, feet, 14, target(upTarget.x, upTarget.y, upTarget.z)), "Upward pitch hits aerial target");
        Vec3 downDir = BladeAssassinationSpell.direction(35f, 90f, 0);
        require(downDir.y < -0.5 && Math.abs(downDir.length() - 1) < 1e-6, "Downward pitch produces normalized downward vector");
        Vec3 downTarget = feet.add(downDir.scale(8));
        require(hits(35f, 90f, 0, feet, 14, target(downTarget.x, downTarget.y, downTarget.z)), "Downward pitch hits lower target");
        for (int lane = -1; lane <= 1; lane++) {
            require(Math.abs(BladeAssassinationSpell.direction(-45f, 45f, lane).length() - 1) < 1e-6, "Pitched wing vector normalized");
        }
        require(BladeAssassinationSpell.RULE.indicators().isEmpty(), "Blade Assassination has no range indicator");
        require(Math.abs(BladeAssassinationSpell.damageMultiplier(-1) - 1.2) < 1e-9, "Left wing multiplier");
        require(Math.abs(BladeAssassinationSpell.damageMultiplier(1) - 1.2) < 1e-9, "Right wing multiplier");
        require(Math.abs(BladeAssassinationSpell.damageMultiplier(0) - 1.5) < 1e-9, "Central multiplier");
        require(Math.abs(BladeAssassinationSpell.damageMultiplier(-1) + BladeAssassinationSpell.damageMultiplier(0)
                + BladeAssassinationSpell.damageMultiplier(1) - 3.9) < 1e-9, "Three hits total 390% before mitigation");
        require(BladeAssassinationSpell.COOLDOWN == 200, "Base cooldown is ten seconds");
        require(BladeAssassinationSpell.RANGE / BladeAssassinationSpell.SPEED == 14, "Flight lasts fourteen ticks");
        try { BladeAssassinationSpell.direction(0, 2); throw new AssertionError("Invalid lane accepted"); }
        catch (IllegalArgumentException expected) { checks++; }
        System.out.println("Dragon claw geometry: " + checks + " checks passed.");
    }
}
