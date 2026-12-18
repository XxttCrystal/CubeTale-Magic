package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.SmokeSheetOptions;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.SmokeSheetParticle;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/** Client-thread-only checks of the reusable smoke particle; called by the judgment fixture in its existing world. */
public final class SmokeSheetChecks {
    @FunctionalInterface public interface Checker { void check(String name, boolean passed, Object detail); }
    private SmokeSheetChecks() {}

    public static void run(Minecraft minecraft, Checker checks) {
        if (minecraft.level == null || minecraft.player == null) throw new IllegalStateException("Requires an existing client world");
        var options = new SmokeSheetOptions(0xAA5511, 0.75f, 0.625f, 16, 2);
        checks.check("smoke sheet registered in core namespace", BuiltInRegistries.PARTICLE_TYPE.getKey(options.getType())
                .toString().equals("cube_tale_magic_lib:smoke_sheet"), options.getType());
        var json = SmokeSheetOptions.CODEC.codec().encodeStart(JsonOps.INSTANCE, options).getOrThrow();
        checks.check("smoke sheet parameter JSON round trip", SmokeSheetOptions.CODEC.codec()
                .parse(JsonOps.INSTANCE, json).getOrThrow().equals(options), json);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), minecraft.level.registryAccess());
        try {
            SmokeSheetOptions.STREAM_CODEC.encode(buffer, options);
            checks.check("smoke sheet parameter network round trip", SmokeSheetOptions.STREAM_CODEC.decode(buffer).equals(options), options);
            checks.check("smoke sheet network consumes exactly its fields", buffer.readableBytes() == 0, buffer.readableBytes());
        } finally { buffer.release(); }
        rejects(checks, "ARGB colour rejected", () -> new SmokeSheetOptions(0xFF000000, 1, 1, 20, 1));
        rejects(checks, "NaN size rejected", () -> new SmokeSheetOptions(0, 1, Float.NaN, 20, 1));
        rejects(checks, "infinite alpha rejected", () -> new SmokeSheetOptions(0, Float.POSITIVE_INFINITY, 1, 20, 1));
        rejects(checks, "zero lifetime rejected", () -> new SmokeSheetOptions(0, 1, 1, 0, 1));
        rejects(checks, "oversize rejected", () -> new SmokeSheetOptions(0, 1, SmokeSheetOptions.MAX_SIZE + 1, 20, 1));
        rejects(checks, "excess growth rejected", () -> new SmokeSheetOptions(0, 1, 1, 20, SmokeSheetOptions.MAX_GROWTH + 1));
        var invalidJson = JsonParser.parseString("{\"rgb\":0,\"alpha\":0.5,\"size\":1,\"lifetime\":0,\"growth\":1}");
        checks.check("smoke sheet data codec rejects invalid lifetime", SmokeSheetOptions.CODEC.codec()
                .parse(JsonOps.INSTANCE, invalidJson).error().isPresent(), invalidJson);

        List<Particle> created = new ArrayList<>();
        try {
            Vec3 origin = minecraft.player.getEyePosition().add(0, 0.5, 0);
            Vec3 velocity = new Vec3(0.125, 0.0625, -0.25);
            Particle raw = minecraft.particleEngine.createParticle(options, origin.x, origin.y, origin.z,
                    velocity.x, velocity.y, velocity.z);
            if (raw != null) created.add(raw);
            checks.check("actual particle engine creates custom smoke sheet", raw instanceof SmokeSheetParticle, raw);
            if (!(raw instanceof SmokeSheetParticle particle)) return;
            var initial = particle.state();
            checks.check("actual smoke tint matches configurable RGB", initial.rgb() == options.rgb(), initial);
            close(checks, "actual initial quad size is configurable", initial.radius(), options.size());
            close(checks, "actual opacity uses configurable alpha", initial.alpha(), options.opacityAt(0));
            checks.check("actual lifetime is configurable", initial.lifetime() == options.lifetime(), initial);
            checks.check("actual initial velocity is exact", initial.velocity().distanceTo(velocity) < 1e-9, initial.velocity());
            checks.check("actual sprite uses independent core smoke sheet texture", initial.sprite().getNamespace().equals("cube_tale_magic_lib")
                    && initial.sprite().getPath().startsWith("smoke_sheet_"), initial.sprite());
            var vertices = new Vertices();
            particle.render(vertices, minecraft.gameRenderer.getMainCamera(), 0);
            checks.check("actual smoke emits both horizontal sheet faces", vertices.points.size() == 8
                    && vertices.points.stream().mapToDouble(Vec3::y).max().orElseThrow()
                    - vertices.points.stream().mapToDouble(Vec3::y).min().orElseThrow() < 0.0001, vertices.points);
            if (vertices.points.size() == 8) {
                double firstNormal = normalY(vertices.points, 0), secondNormal = normalY(vertices.points, 4);
                checks.check("smoke sheet face windings point above and below", firstNormal * secondNormal < 0,
                        firstNormal + "," + secondNormal);
            }
            for (int i = 0; i < 8; i++) particle.tick();
            var halfway = particle.state();
            close(checks, "actual smoke smoothly expands", halfway.radius(), 0.9375);
            close(checks, "actual smoke keeps requested tint while aging", halfway.rgb(), options.rgb());
            checks.check("actual sprite animates by age", !halfway.sprite().equals(initial.sprite()), halfway.sprite());
            checks.check("actual smoke sheet rotates in its plane", Math.abs(halfway.roll() - initial.roll()) > 0.001, halfway.roll());
            Vec3 expected = origin.add(velocity.scale((1 - Math.pow(0.94f, 8)) / (1 - 0.94f)));
            checks.check("motion damps without attracting to nearby player", halfway.position().distanceTo(expected) < 1e-5, halfway.position());
            for (int i = 8; i < 16; i++) particle.tick();
            checks.check("actual smoke expires at configured lifetime", !particle.isAlive() && particle.state().age() == 16, particle.state());
            close(checks, "opacity reaches zero at lifetime", options.opacityAt(16), 0);

            var stationary = new SmokeSheetOptions(0x2277EE, 0.3f, 0.25f, 12, 1);
            Particle second = minecraft.particleEngine.createParticle(stationary, origin.x, origin.y, origin.z, 0, 0, 0);
            if (second != null) created.add(second);
            if (second instanceof SmokeSheetParticle other) {
                for (int i = 0; i < 4; i++) other.tick();
                checks.check("zero-velocity smoke does not rise or follow players", other.state().position().distanceTo(origin) < 1e-9, other.state());
                close(checks, "another smoke instance keeps independent size", other.state().radius(), 0.25);
                checks.check("another smoke instance keeps independent tint", other.state().rgb() == 0x2277EE, other.state());
            } else checks.check("second custom smoke instance exists", false, second);
        } finally { created.forEach(Particle::remove); }
    }

    private static void rejects(Checker checks, String name, Runnable body) {
        boolean rejected = false;
        try { body.run(); } catch (IllegalArgumentException expected) { rejected = true; }
        checks.check("smoke sheet " + name, rejected, "");
    }

    private static double normalY(List<Vec3> points, int offset) {
        return points.get(offset + 1).subtract(points.get(offset))
                .cross(points.get(offset + 2).subtract(points.get(offset))).y;
    }

    private static final class Vertices implements VertexConsumer {
        private final List<Vec3> points = new ArrayList<>();
        @Override public VertexConsumer addVertex(float x, float y, float z) { points.add(new Vec3(x, y, z)); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
    }

    private static void close(Checker checks, String name, double actual, double expected) {
        checks.check(name, Math.abs(actual - expected) < 0.0001, actual + " expected " + expected);
    }
}
