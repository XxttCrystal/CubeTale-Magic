package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.DomainSuppressionSpell;
import com.xxttcrystal.cube_magic_content.spell.GaleLightningSpell;
import com.xxttcrystal.cube_magic_content.spell.LifeBloomSpell;
import com.xxttcrystal.cube_magic_content.spell.OrbitingSwordsSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastResult;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastSource;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCaster;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.client.animation.ClientAnimations;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Focused check of the cast animations added to 领域压制, 生命绽放, 环绕飞剑 and 疾风掣电 only: every animation loads,
 * each cast phase starts the expected animation on the caster's client, and front-view third-person plus first-person
 * screenshots of every pose are written for visual review. Report:
 * {@code runs/spell-animation-smoke/spell-animation-smoke-report.json}.
 */
public final class SpellAnimationSmokeClient {
    private static final Vec3 START = new Vec3(0.5, -60, 0.5), GROUND = new Vec3(0.5, -60, 6.5);
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final List<Pose> poses = new ArrayList<>();
    private final String world = "spell-animation-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 240_000_000_000L;
    private boolean requested, finished, loadChecked;
    private int pose, phaseTicks, settle;

    /**
     * One pose to capture: {@code cast} starts the spell on the server at tick 0, then at {@code at} ticks the client
     * must be playing {@code expected} and two screenshots are taken (third person front, then first person).
     */
    private record Pose(String name, Function<ServerPlayer, CastResult> cast, int at, ResourceLocation expected, float pitch) {}

    public SpellAnimationSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        var domainTarget = new SpellTarget.PositionTarget(GROUND);
        poses.add(new Pose("domain-chant", p -> SpellCaster.cast(p, ContentSpells.DOMAIN_SUPPRESSION, CastSource.API, domainTarget, 1),
                30, DomainSuppressionSpell.CHANT_ANIMATION, 10));
        poses.add(new Pose("domain-cast", p -> SpellCaster.cast(p, ContentSpells.DOMAIN_SUPPRESSION, CastSource.API, domainTarget, 1),
                64, DomainSuppressionSpell.CAST_ANIMATION, 20));
        poses.add(new Pose("bloom-chant", p -> SpellCaster.cast(p, ContentSpells.LIFE_BLOOM, CastSource.API, domainTarget, 1),
                3, LifeBloomSpell.CHANT_ANIMATION, 10));
        poses.add(new Pose("bloom-cast", p -> SpellCaster.cast(p, ContentSpells.LIFE_BLOOM, CastSource.API, domainTarget, 1),
                10, LifeBloomSpell.CAST_ANIMATION, 10));
        poses.add(new Pose("swords-chant", p -> SpellCaster.cast(p, ContentSpells.ORBITING_SWORDS, CastSource.API, 1),
                12, OrbitingSwordsSpell.CHANT_ANIMATION, 0));
        poses.add(new Pose("swords-cast", p -> SpellCaster.cast(p, ContentSpells.ORBITING_SWORDS, CastSource.API, 1),
                25, OrbitingSwordsSpell.CAST_ANIMATION, 0));
        poses.add(new Pose("gale-wind", p -> SpellCaster.castChain(p, ContentSpells.GALE_LIGHTNING_CHAIN, CastSource.API),
                4, GaleLightningSpell.WIND_ANIMATION, 0));
        // The wind pose leaves the chain waiting, so this cast is its second (dash) segment.
        poses.add(new Pose("gale-dash", p -> {
            check("gale wind leaves the dash segment waiting", SpellCaster.chainStatus(p).isPresent(), "");
            return SpellCaster.castChain(p, ContentSpells.GALE_LIGHTNING_CHAIN, CastSource.API);
        }, 2, GaleLightningSpell.DASH_ANIMATION, 0));
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true; mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = true; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(31L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            if (mc.player.tickCount < 60) return;
            if (!loadChecked) {
                loadChecked = true;
                for (var p : poses) check(p.expected() + " is loaded", ClientAnimations.library().containsKey(p.expected()),
                        ClientAnimations.library().keySet());
            }
            if (pose >= poses.size()) { finish(mc); return; }
            step(mc, poses.get(pose));
        } catch (Throwable error) {
            check("client failure", false, error);
            LogUtils.getLogger().error("Spell animation smoke", error);
            finish(mc);
        }
    }

    private void step(Minecraft mc, Pose current) throws Exception {
        if (phaseTicks == 0) {
            if (settle++ < 20) return;
            settle = 0;
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            mc.getSingleplayerServer().execute(() -> {
                var player = mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst();
                var level = player.serverLevel();
                level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
                level.setDayTime(6000);
                // The dash continues the chain left waiting by the wind pose, so it must not be cancelled.
                if (!current.name().equals("gale-dash")) {
                    SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); player.removeAllEffects();
                }
                player.teleportTo(START.x, START.y, START.z);
                player.setYRot(0); player.setYHeadRot(0); player.setYBodyRot(0); player.setXRot(current.pitch());
                player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
                Mana.set(player, 1000);
                var result = current.cast().apply(player);
                check(current.name() + " cast starts", result.succeeded(), result.failureReason());
            });
        }
        mc.player.setYRot(0); mc.player.setYHeadRot(0); mc.player.setYBodyRot(0); mc.player.setXRot(current.pitch());
        phaseTicks++;
        if (phaseTicks == current.at()) {
            var playing = ClientAnimations.playing(mc.player.getId());
            check(current.name() + " plays " + current.expected(),
                    playing.map(p -> p.id().equals(current.expected()) && p.stoppedAt() < 0).orElse(false), playing);
            shot(mc, current.name() + "-third.png");
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        } else if (phaseTicks == current.at() + 1) {
            shot(mc, current.name() + "-first.png");
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
            pose++; phaseTicks = 0;
        }
    }

    private static void shot(Minecraft mc, String file) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file));
        }
    }

    private synchronized void check(String name, boolean ok, Object detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name); entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", String.valueOf(detail));
        checks.add(entry);
        LogUtils.getLogger().info("Spell animation smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        boolean passed;
        synchronized (this) {
            passed = pose == poses.size() && !checks.isEmpty() && checks.stream().allMatch(c -> c.get("status").equals("passed"));
            report.put("status", passed ? "passed" : "failed");
            report.put("completedAt", Instant.now().toString());
            report.put("checks", List.copyOf(checks));
        }
        report.put("notCovered", List.of("other spells", "dedicated-server tracking", "spell gameplay effects"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("spell-animation-smoke-report.json"),
                StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) {
            LogUtils.getLogger().error("Spell animation smoke report", error);
        }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }
}
