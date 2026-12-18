package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.JsonParser;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell.Release;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell.WingState;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastEndReason;
import com.xxttcrystal.cube_tale_magic_lib.client.animation.PlayerAnimation;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellPipeline;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public final class DragonPowerCheck {
    private static int checks;

    private DragonPowerCheck() {}

    public static void main(String[] args) throws Exception {
        require(DragonPowerSpell.BURN_INTERVAL == 10, "Burn every half second");
        require(DragonPowerSpell.COOLDOWN == 320, "Base cooldown 16 seconds");
        require(SpellPipeline.scaledTicks(DragonPowerSpell.COOLDOWN, 0.75) == 240, "Dragon Roar cooldown 12 seconds");
        require(DragonPowerSpell.FIELD_TICKS == 40, "Two-second field");
        for (int phase = 0; phase <= 4; phase++) {
            var wingState = new WingState(phase, 0, Vec3.ZERO, 0, 0);
            float expectedSpeed = phase == 1 || phase == 2 ? 0.20f : 1f;
            require(wingState.airMovementScale() == expectedSpeed, "Air movement speed for wing phase " + phase);
        }
        require(Release.forEnd(false, 0, CastEndReason.CANCELLED) == Release.SWEEP, "Immediate tap ends with sweep");
        require(Release.forEnd(false, 50, CastEndReason.REPLACED) == Release.SWEEP, "Dragon Momentum triggers sweep");
        require(Release.forEnd(false, 100, CastEndReason.COMPLETED) == Release.SWEEP, "Ground timeout sweeps");
        require(Release.forEnd(true, 39, CastEndReason.COMPLETED) == Release.NONE, "Early API release does not burst");
        require(Release.forEnd(true, 40, CastEndReason.COMPLETED) == Release.FIELD, "Air charge completes at tick 40");
        require(Release.forEnd(true, 39, CastEndReason.REPLACED) == Release.NONE, "Air replacement has no field");
        require(Release.forEnd(true, 39, CastEndReason.CANCELLED) == Release.NONE, "Air cancel has no field");
        for (var reason : new CastEndReason[]{CastEndReason.DEATH, CastEndReason.DIMENSION_CHANGE, CastEndReason.LOGOUT,
                CastEndReason.INTERRUPTED_CONDITION, CastEndReason.UNLOADED}) {
            require(Release.forEnd(false, 50, reason) == Release.NONE, "Ground cleanup only: " + reason);
            require(Release.forEnd(true, 40, reason) == Release.NONE, "Air cleanup only: " + reason);
        }
        checkDamage(0, 1.20, 0.80);
        checkDamage(50, 1.50, 1.00);
        checkDamage(100, 1.80, 1.20);
        checkDamage(104, 1.80, 1.20);
        pose("dragon_power_ground", DragonPowerSpell.GROUND_TICKS);
        pose("dragon_power_air", DragonPowerSpell.AIR_TICKS);
        pose("dragon_power_sweep", DragonPowerSpell.RELEASE_TICKS);
        pose("dragon_power_burst", DragonPowerSpell.RELEASE_TICKS);
        System.out.println("Dragon Power offline check: " + checks + " checks passed.");
    }

    private static void checkDamage(int ticks, double physical, double fire) {
        double scale = Release.sweepMultiplier(ticks);
        require(Math.abs(scale * 1.20 - physical) < 1e-9, "Physical damage at tick " + ticks);
        require(Math.abs(scale * 0.80 - fire) < 1e-9, "Fire damage at tick " + ticks);
    }

    private static void pose(String name, int length) throws Exception {
        var id = ResourceLocation.fromNamespaceAndPath("cube_magic_content", name);
        String path = "/assets/" + id.getNamespace() + "/player_animations/" + id.getPath() + ".json";
        try (var stream = Objects.requireNonNull(DragonPowerCheck.class.getResourceAsStream(path), path);
             var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            PlayerAnimation animation = PlayerAnimation.parse(JsonParser.parseReader(reader).getAsJsonObject());
            require(animation.length() == length && !animation.loop(), "Pose spans its full stage: " + id);
            require(animation.bones().containsKey(PlayerAnimation.Bone.BODY) && animation.firstPerson().size() == 2,
                    "Body and both first-person hands animate: " + id);
        }
    }

    private static void require(boolean condition, String failure) {
        if (!condition) throw new AssertionError(failure);
        checks++;
    }
}
