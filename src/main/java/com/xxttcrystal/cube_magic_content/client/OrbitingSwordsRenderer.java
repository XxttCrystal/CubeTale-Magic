package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.xxttcrystal.cube_magic_content.effect.OrbitingSwordMotion;
import com.xxttcrystal.cube_magic_content.entity.OrbitingSwords;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Three vanilla iron swords in uninterrupted orbit, leaving short, sharp blade-swept crescents. */
public final class OrbitingSwordsRenderer extends EntityRenderer<OrbitingSwords> {
    private static final double TRAIL_TICKS = 7;
    private static final int TRAIL_STEPS = 32, MAX_HISTORIES = 64;
    private static final int ROOT_COLOR = 0xB0AFCFFF, TIP_COLOR = 0xE8D6EFFF;
    private final ItemRenderer itemRenderer;
    private final Map<UUID, History> histories = new LinkedHashMap<>(16, 0.75f, true);
    private Level historyLevel;

    public OrbitingSwordsRenderer(EntityRendererProvider.Context context) {
        super(context);
        itemRenderer = context.getItemRenderer();
        shadowRadius = 0;
    }

    @Override
    public boolean shouldRender(OrbitingSwords entity, Frustum frustum, double x, double y, double z) {
        var owner = entity.owner();
        return entity.shouldRender(x, y, z)
                && frustum.isVisible((owner != null ? owner.getBoundingBox() : entity.getBoundingBox()).inflate(4.2));
    }

    @Override
    public void render(OrbitingSwords entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
        double age = entity.age() + partial;
        if (age < 0 || age >= entity.lifetimeTicks()) return;
        var owner = entity.owner();
        Vec3 entityOrigin = entity.getPosition(partial);
        Vec3 origin = owner != null ? owner.getPosition(partial) : entityOrigin;
        History history = history(entity, age, origin);
        pose.pushPose();
        // The server summon follows the feet; match the owner's smooth render interpolation between updates.
        Vec3 correction = origin.subtract(entityOrigin);
        pose.translate(correction.x, correction.y, correction.z);
        for (int i = 0; i < OrbitingSwordMotion.COUNT; i++) {
            OrbitingSwordMotion.Frame frame = OrbitingSwordMotion.frame(i, age);
            pose.pushPose();
            pose.translate(frame.center().x, frame.center().y, frame.center().z);
            pose.mulPose(orientation(frame));
            // The original iron-sword image points diagonally (+X,+Y). NONE adds no hidden display transform.
            pose.mulPose(Axis.ZP.rotationDegrees(45));
            pose.scale(OrbitingSwordMotion.ITEM_SCALE, OrbitingSwordMotion.ITEM_SCALE, OrbitingSwordMotion.ITEM_SCALE);
            itemRenderer.renderStatic(entity.sword(i), ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), entity.getId() * 3 + i);
            pose.popPose();
        }
        if (BladeTrailRenderer.ready()) {
            float visibility = (float) Math.min(smooth(age / 3), smooth((entity.lifetimeTicks() - age) / 8));
            VertexConsumer consumer = buffers.getBuffer(BladeTrailRenderer.renderType());
            for (int i = 0; i < OrbitingSwordMotion.COUNT; i++) {
                List<BladeTrailRenderer.Section> sections = new ArrayList<>(TRAIL_STEPS + 1);
                double span = Math.min(TRAIL_TICKS, age);
                for (int step = 0; step <= TRAIL_STEPS; step++) {
                    double behind = span * step / TRAIL_STEPS;
                    double at = age - behind;
                    OrbitingSwordMotion.Frame frame = OrbitingSwordMotion.frame(i, at);
                    Vec3 displacement = history.originAt(at).subtract(origin);
                    sections.add(new BladeTrailRenderer.Section(frame.bladeRoot().add(displacement),
                            frame.bladeTip().add(displacement), (float) step / TRAIL_STEPS));
                }
                BladeTrailRenderer.draw(consumer, pose.last().pose(), sections, ROOT_COLOR, TIP_COLOR, visibility);
            }
        }
        pose.popPose();
        super.render(entity, yaw, partial, pose, buffers, light);
    }

    /** Model +Y is the blade axis and +Z is the blade face normal. */
    private static Quaternionf orientation(OrbitingSwordMotion.Frame frame) {
        Vec3 side = frame.direction().cross(frame.normal());
        Matrix3f basis = new Matrix3f()
                .setColumn(0, vector(side))
                .setColumn(1, vector(frame.direction()))
                .setColumn(2, vector(frame.normal()));
        return new Quaternionf().setFromNormalized(basis);
    }

    private static Vector3f vector(Vec3 point) { return new Vector3f((float) point.x, (float) point.y, (float) point.z); }

    private static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private History history(OrbitingSwords entity, double age, Vec3 origin) {
        if (historyLevel != entity.level()) {
            histories.clear();
            historyLevel = entity.level();
        }
        long now = entity.level().getGameTime();
        histories.values().removeIf(history -> now < history.lastSeen || now - history.lastSeen > 40);
        History history = histories.get(entity.getUUID());
        if (history == null) {
            if (histories.size() >= MAX_HISTORIES) histories.remove(histories.keySet().iterator().next());
            history = new History();
            histories.put(entity.getUUID(), history);
        }
        history.record(age, origin, now);
        return history;
    }

    private record Origin(double age, Vec3 position) {}

    /** Bounded render-time origin history: moving casters leave the old arc in the world instead of dragging it. */
    private static final class History {
        final ArrayDeque<Origin> points = new ArrayDeque<>();
        long lastSeen;

        void record(double age, Vec3 origin, long now) {
            lastSeen = now;
            Origin newest = points.peekLast();
            // Do not draw a five-tick blade bridge across a teleport, an age correction or a new tracked instance.
            if (newest != null && (age < newest.age() || newest.position().distanceToSqr(origin) > 16)) points.clear();
            newest = points.peekLast();
            if (newest == null || age - newest.age() >= 0.1) points.addLast(new Origin(age, origin));
            while (points.size() > 64 || points.size() > 1 && points.peekFirst().age() < age - TRAIL_TICKS - 1)
                points.removeFirst();
        }

        Vec3 originAt(double age) {
            Origin previous = points.getFirst();
            if (age <= previous.age()) return previous.position();
            for (Origin point : points) {
                if (point.age() >= age) {
                    double span = point.age() - previous.age();
                    return span > 1e-6 ? previous.position().lerp(point.position(), (age - previous.age()) / span) : point.position();
                }
                previous = point;
            }
            return previous.position();
        }
    }

    @Override public ResourceLocation getTextureLocation(OrbitingSwords entity) { return TextureAtlas.LOCATION_BLOCKS; }
}
