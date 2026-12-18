package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.*;
import com.xxttcrystal.cube_magic_content.entity.WaterRipple;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** A translucent curling crest with pale foam and two fading water bands, following the simulated front. */
public final class WaterRippleRenderer extends EntityRenderer<WaterRipple> {
    private static final RenderType WATER = RenderType.create("cube_magic_content_ripple",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 16384, false, true,
            RenderType.CompositeState.builder().setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL).setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    public WaterRippleRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0; }

    @Override public void render(WaterRipple wave, float yaw, float partial, PoseStack pose,
                                 MultiBufferSource buffers, int light) {
        var out = buffers.getBuffer(WATER);
        Matrix4f matrix = pose.last().pose();
        Vec3 origin = wave.getPosition(partial);
        double fade = Math.min(1, wave.remainingLifetimeTicks() / 8.0);
        var dirs = wave.directions();
        for (int i = 1; i < WaterRipple.SAMPLES; i++) {
            if (!wave.active(i - 1) || !wave.active(i)) continue;
            Vec3 a = wave.renderPoint(i - 1, partial).subtract(origin);
            Vec3 b = wave.renderPoint(i, partial).subtract(origin);
            Vec3 da = dirs.get(i - 1), db = dirs.get(i);
            // Independent rays can split around a wall; never bridge the two sides with a phantom sheet.
            if (a.distanceToSqr(b) > 0.8 * 0.8 || Math.abs(a.y - b.y) > 0.7 || da.dot(db) < 0.3) continue;
            double crestA = 0.30 + 0.045 * Math.sin(i * 1.7 + (wave.age() + partial) * 0.7);
            double crestB = 0.30 + 0.045 * Math.sin((i + 1) * 1.7 + (wave.age() + partial) * 0.7);
            Vec3 rootA = a.add(0, 0.045, 0), rootB = b.add(0, 0.045, 0);
            Vec3 topA = a.subtract(da.scale(0.12)).add(0, crestA, 0);
            Vec3 topB = b.subtract(db.scale(0.12)).add(0, crestB, 0);
            quad(out, matrix, rootA, rootB, topB, topA, color(0x60369ACF, fade), color(0xB074E3F2, fade));
            quad(out, matrix, topA, topB, topB.subtract(db.scale(0.08)).add(0, -0.035, 0),
                    topA.subtract(da.scale(0.08)).add(0, -0.035, 0), color(0xD6D4FCFF, fade), color(0xA09CEBF5, fade));
            quad(out, matrix, topA.subtract(da.scale(0.08)), topB.subtract(db.scale(0.08)),
                    rootB.subtract(db.scale(0.55)), rootA.subtract(da.scale(0.55)),
                    color(0x8052CBDD, fade), color(0x103488B8, fade));
            for (int band = 0; band < 2; band++) {
                double back = 0.7 + band * 0.33;
                quad(out, matrix, rootA.subtract(da.scale(back)), rootB.subtract(db.scale(back)),
                        rootB.subtract(db.scale(back + 0.08)), rootA.subtract(da.scale(back + 0.08)),
                        color(band == 0 ? 0x507ACFE8 : 0x303CADD2, fade), 0x003AAACF);
            }
        }
        super.render(wave, yaw, partial, pose, buffers, light);
    }

    private static int color(int argb, double fade) { return ((int) ((argb >>> 24) * fade) << 24) | (argb & 0xFFFFFF); }
    private static void quad(VertexConsumer out, Matrix4f matrix, Vec3 a, Vec3 b, Vec3 c, Vec3 d, int front, int back) {
        vertex(out, matrix, a, front); vertex(out, matrix, b, front);
        vertex(out, matrix, c, back); vertex(out, matrix, d, back);
    }
    private static void vertex(VertexConsumer out, Matrix4f matrix, Vec3 p, int color) {
        out.addVertex(matrix, (float) p.x, (float) p.y, (float) p.z).setColor(color);
    }
    @Override public ResourceLocation getTextureLocation(WaterRipple wave) { return TextureAtlas.LOCATION_BLOCKS; }
}
