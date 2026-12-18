package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.client.LightningJudgmentEffects;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.LightningJudgmentSpell;
import com.xxttcrystal.cube_magic_content.spell.LightningJudgmentDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.LivingDeathConfirmedEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlash;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.EntityAshRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ScreenFlashRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.SmokeSheetParticle;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Only the lightning judgment spell and its new learning/visual primitives; no integration suite. */
public final class LightningJudgmentSmokeClient {
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Float> hits = new ArrayList<>();
    private final List<Float> dummyHits = new ArrayList<>();
    private final List<CastEndReason> endings = new ArrayList<>();
    private final Set<String> screenshots = new HashSet<>();
    private final String world = "lightning-judgment-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done, visualRequested, visualDone;
    private boolean requested, finished, cancelDeath;
    private int index, ticks, resolves, deathConfirmed, deathCancelled;
    private int visualTicks, cloudBaseline, strikeBaseline, renderBaseline, flashBaseline, captureBaseline;
    private int duplicateBaseline, visualPhase, phaseTick, maxAsh, maxPrepared;
    private int smokeCreatedBaseline, smokeRenderedBaseline;
    private Boolean savedLightningFlashOption;
    private ServerPlayer player;
    private Husk victim;
    private TrainingDummy dummy;
    private record Step(String name, BooleanSupplier body) {}

    public LightningJudgmentSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((SpellEvent.Resolved event) -> {
            if (event.context().spell() != ContentSpells.LIGHTNING_JUDGMENT.get()) return;
            resolves++;
            close("resolve " + resolves + " occurs after 30 world ticks",
                    event.context().level().getGameTime() - event.context().startTick(), 30);
            close("resolve " + resolves + " has chant progress 30", event.context().progress(), 30);
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.LIGHTNING_JUDGMENT.get()) endings.add(event.reason());
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() == victim && event.getSource().getEntity() == player) hits.add(event.getNewDamage());
            if (event.getEntity() == dummy && event.getSource().getEntity() == player) dummyHits.add(event.getNewDamage());
        });
        NeoForge.EVENT_BUS.addListener((LivingDeathConfirmedEvent event) -> {
            if (event.getEntity() == victim) deathConfirmed++;
        });
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent event) -> {
            if (event.getEntity() == victim && cancelDeath) {
                deathCancelled++;
                event.setCanceled(true);
                victim.setHealth(5);
            }
        });
        buildSteps();
    }

    private void once(String name, Runnable action) { steps.add(new Step(name, () -> { action.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private CastResult cast(int level) {
        return SpellCaster.cast(player, ContentSpells.LIGHTNING_JUDGMENT, CastSource.API,
                SpellTarget.EntityTarget.of(victim), level);
    }

    private void buildSteps() {
        once("contract, formulas and targeting", () -> {
            player.teleportTo(0.5, -60, 0.5);
            player.setNoGravity(true);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            var spell = ContentSpells.LIGHTNING_JUDGMENT.get();
            var props = spell.properties();
            check("registered content spell", ContentSpells.LIGHTNING_JUDGMENT.getId()
                    .equals(ResourceLocation.parse("cube_magic_content:lightning_judgment")), ContentSpells.LIGHTNING_JUDGMENT.getId());
            check("1.5 second interruptible chant and 25 second cooldown", props.mode() == CastMode.CHANT_RELEASE
                    && props.chantTicks() == 30 && props.cooldownTicks() == 500 && props.interrupt().interruptOnDamage(), props);
            check("lightning S rarity levels one through five", props.primaryElement().equals(ElementTypes.LIGHTNING.getKey())
                    && props.rarity() == SpellRarity.S && props.level() == 1 && props.maxLevel() == 5, props);
            var targeting = spell.targetRule().targeting();
            check("strict sixteen block entity lock and LOS", targeting.kind() == SpellTarget.Kind.ENTITY
                    && targeting.range() == 16 && targeting.lockedRange() == 16 && targeting.requireLineOfSight(), targeting);
            reset();
            for (int n = 1; n <= 5; n++) {
                close("level " + n + " linear mana", props.manaCost(n), 100 + 45 * (n - 1));
                close("level " + n + " default lightning formula", LightningJudgmentSpell.DAMAGE
                        .evaluate(SpellFormula.Env.of(player, spell, n)), 12 + 6 * Math.sqrt(n));
            }
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(2.5);
            player.getAttribute(ModAttributes.get("lightning_power")).setBaseValue(3);
            for (int n = 1; n <= 5; n++) close("level " + n + " custom formula follows operator precedence",
                    LightningJudgmentSpell.DAMAGE.evaluate(SpellFormula.Env.of(player, spell, n)), 9 * (1 + Math.sqrt(4.5)) + 6 * (Math.sqrt(n) - 1));
            close("full health execution damage", LightningJudgmentSpell.executionDamage(100, 100), 0);
            close("half health execution damage is twenty times original", LightningJudgmentSpell.executionDamage(100, 50), 10);
            close("zero health execution damage", LightningJudgmentSpell.executionDamage(100, 0), 20);
            close("negative logical health clamps missing ratio", LightningJudgmentSpell.executionDamage(100, -20), 20);
            close("above maximum health has no execution component", LightningJudgmentSpell.executionDamage(100, 120), 0);
            reset(); spawn(100);
            check("hostile monster accepted", LightningJudgmentSpell.canTarget(player, victim), victim);
            var pig = EntityType.PIG.create(level);
            check("passive animal rejected", !LightningJudgmentSpell.canTarget(player, pig), pig);
            var fake = new ServerPlayer(player.server, level,
                    new com.mojang.authlib.GameProfile(UUID.randomUUID(), "JudgmentOpponent"),
                    net.minecraft.server.level.ClientInformation.createDefault());
            fake.setHealth(20);
            fake.getAbilities().invulnerable = false;
            check("attackable player accepted", LightningJudgmentSpell.canTarget(player, fake), fake);
            fake.getAbilities().invulnerable = true;
            check("invulnerable player rejected", !LightningJudgmentSpell.canTarget(player, fake), fake);
            fake.getAbilities().invulnerable = false;
            var team = level.getScoreboard().addPlayerTeam("judgment_allies");
            team.setAllowFriendlyFire(false);
            level.getScoreboard().addPlayerToTeam(player.getScoreboardName(), team);
            level.getScoreboard().addPlayerToTeam(victim.getScoreboardName(), team);
            check("allied monster protected", !LightningJudgmentSpell.canTarget(player, victim), victim);
            check("allied cast rejected", !cast(1).succeeded(), "");
            level.getScoreboard().removePlayerTeam(team);
            victim.setPos(0.5, -60, 17.5);
            check("initial target beyond sixteen rejected", !cast(1).succeeded(), "");
            check("locked target beyond sixteen rejected", TargetSelector.validate(player, targeting,
                    SpellTarget.EntityTarget.of(victim), true).isPresent(), "");
            victim.setPos(0.5, -60, 6.5);
            for (int y = -60; y <= -56; y++) for (int x = -1; x <= 1; x++)
                level.setBlockAndUpdate(new BlockPos(x, y, 3), Blocks.STONE.defaultBlockState());
            check("obstructed target rejected", cast(1).failureReason().filter(f -> f == CastFailure.NO_LINE_OF_SIGHT).isPresent(), "");
            for (int y = -60; y <= -56; y++) for (int x = -1; x <= 1; x++)
                level.removeBlock(new BlockPos(x, y, 3), false);
            close("open sky cloud sixteen above head", LightningJudgmentSpell.cloudPosition(victim).y
                    - victim.getY() - victim.getBbHeight() - 0.05, 16);
            for (int x = -1; x <= 1; x++) for (int z = 5; z <= 7; z++)
                level.setBlockAndUpdate(new BlockPos(x, -54, z), Blocks.STONE.defaultBlockState());
            check("cloud moves below roof", LightningJudgmentSpell.cloudPosition(victim).y < -54,
                    LightningJudgmentSpell.cloudPosition(victim));
            for (int x = -1; x <= 1; x++) for (int z = 5; z <= 7; z++)
                level.removeBlock(new BlockPos(x, -54, z), false);
            spawn(50);
            player.setHealth(50);
            player.getAttribute(ModAttributes.get("crit_chance")).setBaseValue(1);
            player.getAttribute(ModAttributes.get("crit_damage_multiplier")).setBaseValue(2);
            player.getAttribute(ModAttributes.get("life_steal")).setBaseValue(5);
            var primary = DamageHelper.source(level, ModDamageTypes.LIGHTNING, null, player, player, null);
            var secondary = DamageHelper.source(level, ModDamageTypes.TRUE, null, player, player, null);
            check("two-component critical hit survives", !LightningJudgmentDamage.hurt(victim, primary, 18, secondary,
                    LightningJudgmentSpell.executionDamage(victim.getMaxHealth(), victim.getHealth())), "");
            close("only primary component receives critical multiplier", victim.getHealth(), 4);
            close("secondary component does not repeat life steal", player.getHealth(), 55);
            close("critical bundle still uses two standard components", hits.size(), 2);
            reset(); spawn(100);
            check("damage interruption fixture starts", cast(1).succeeded(), "");
            close("chant does not pay early", Mana.get(player), 1000);
        });
        waitTicks(3);
        once("attack interrupts chant", () -> {
            player.hurt(player.damageSources().mobAttack(victim), 2);
            check("attack ends chant", !SpellCaster.isCasting(player), endings);
            close("interruption spends no mana", Mana.get(player), 1000);
            close("interruption gives no cooldown", SpellCaster.cooldown(player, ContentSpells.LIGHTNING_JUDGMENT), 0);
            reset(); check("manual cancel fixture starts", cast(1).succeeded(), "");
        });
        waitTicks(3);
        once("manual cancel before resolve", () -> {
            check("manual cancel succeeds", SpellCaster.cancel(player), "");
            close("manual cancel spends no mana", Mana.get(player), 1000);
            close("manual cancel gives no cooldown", SpellCaster.cooldown(player, ContentSpells.LIGHTNING_JUDGMENT), 0);
        });
        waitTicks(32);
        once("no delayed cancelled effect", () -> {
            close("cancelled chants never resolve", resolves, 0);
            close("cancelled chants leave target untouched", victim.getHealth(), 100);
            reset(); check("full health actual cast starts", cast(1).succeeded(), "");
        });
        waitFor("full health resolve", () -> resolves >= 1);
        once("full health result", () -> {
            close("full health takes eighteen lightning damage", victim.getHealth(), 82);
            close("no zero true component hurt event", hits.size(), 1);
            close("level one pays one hundred once", Mana.get(player), 900);
            check("completion starts five hundred tick cooldown", SpellCaster.cooldown(player, ContentSpells.LIGHTNING_JUDGMENT) >= 498
                    && SpellCaster.cooldown(player, ContentSpells.LIGHTNING_JUDGMENT) <= 500,
                    SpellCaster.cooldown(player, ContentSpells.LIGHTNING_JUDGMENT));
            check("cooldown rejects retry", cast(1).failureReason().filter(f -> f == CastFailure.ON_COOLDOWN).isPresent(), "");
            close("surviving hit does not confirm death", deathConfirmed, 0);
            reset(); spawn(50); check("half health actual cast starts", cast(1).succeeded(), "");
        });
        waitFor("half health resolve", () -> resolves >= 2);
        once("half health components", () -> {
            close("half health receives eighteen plus prehit ten true damage", victim.getHealth(), 22);
            close("primary and true component traverse standard hurt events", hits.size(), 2);
            close("two component total", hits.stream().mapToDouble(Float::doubleValue).sum(), 28);
            reset(); spawn(1); victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1);
            victim.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            check("totem actual cast starts", cast(1).succeeded(), "");
        });
        waitFor("totem resolve", () -> resolves >= 3);
        once("totem survival is not a kill", () -> {
            check("target survives and consumes actual totem", victim.isAlive() && victim.getOffhandItem().isEmpty(), victim.getHealth());
            close("totem does not confirm a death", deathConfirmed, 0);
            reset(); spawn(1); cancelDeath = true; check("cancelled death cast starts", cast(1).succeeded(), "");
        });
        waitFor("cancelled death resolve", () -> resolves >= 4);
        once("cancelled death is not a kill", () -> {
            check("death event actually cancelled and target lives", deathCancelled > 0 && victim.isAlive(), victim.getHealth());
            close("cancelled death not confirmed", deathConfirmed, 0);
            cancelDeath = false; reset(); spawn(1);
            victim.getAttribute(ModAttributes.get("critical_health")).setBaseValue(100);
            check("critical reserve actual cast starts", cast(1).succeeded(), "");
        });
        waitFor("critical resolve", () -> resolves >= 5);
        once("critical life is not a kill", () -> {
            check("zero visible health retains critical life", victim.isAlive() && Vitality.isCritical(victim)
                    && Vitality.getLogicalHealth(victim) < 0, Vitality.getLogicalHealth(victim));
            close("critical reserve does not confirm death", deathConfirmed, 0);
            reset(); spawn(1); check("actual kill starts", cast(1).succeeded(), "");
        });
        waitFor("kill resolve", () -> resolves >= 6);
        once("confirmed kill and learning", () -> {
            check("ordinary target really dies", !victim.isAlive(), victim);
            close("only accepted kill confirms death", deathConfirmed, 1);
            JudgmentLearningChecks.run(player, this::check);
            reset(); spawn(1);
            victim.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            check("increased true damage after totem cast starts", cast(1).succeeded(), "");
        });
        waitFor("increased true damage after totem resolve", () -> resolves >= 7);
        once("increased true damage can finish after primary totem", () -> {
            check("primary consumes totem but increased true component kills", !victim.isAlive()
                    && victim.getOffhandItem().isEmpty(), victim.getHealth());
            close("post-totem lethal true damage confirms one more kill", deathConfirmed, 2);
            reset();
            dummy = ContentEntities.TRAINING_DUMMY.get().create(player.serverLevel());
            dummy.moveTo(0.5, -60, 6.5, 180, 0); dummy.applyConfig();
            player.serverLevel().addFreshEntity(dummy);
            check("training dummy accepted for targeting", LightningJudgmentSpell.canTarget(player, dummy), dummy);
            var team = player.serverLevel().getScoreboard().addPlayerTeam("judgment_dummy_allies");
            team.setAllowFriendlyFire(false);
            player.serverLevel().getScoreboard().addPlayerToTeam(player.getScoreboardName(), team);
            player.serverLevel().getScoreboard().addPlayerToTeam(dummy.getScoreboardName(), team);
            check("allied dummy still protected", !LightningJudgmentSpell.canTarget(player, dummy), dummy);
            player.serverLevel().getScoreboard().removePlayerTeam(team);
            dummy.setPos(0.5, -60, 17.5);
            check("dummy outside sixteen blocks rejected", !castDummy().succeeded(), "");
            dummy.setPos(0.5, -60, 6.5);
            for (int y = -60; y <= -56; y++) for (int x = -1; x <= 1; x++)
                player.serverLevel().setBlockAndUpdate(new BlockPos(x, y, 3), Blocks.STONE.defaultBlockState());
            check("dummy behind wall rejected", castDummy().failureReason().filter(f -> f == CastFailure.NO_LINE_OF_SIGHT).isPresent(), "");
            for (int y = -60; y <= -56; y++) for (int x = -1; x <= 1; x++)
                player.serverLevel().removeBlock(new BlockPos(x, y, 3), false);
            check("sustained dummy real locked cast starts", castDummy().succeeded(), "");
        });
        waitFor("sustained dummy resolve", () -> resolves >= 8);
        once("sustained dummy records judgment damage", () -> {
            close("sustained dummy keeps configured full health", dummy.getHealth(), 200);
            close("sustained dummy receives full-health lightning component", dummyHits.stream().mapToDouble(Float::doubleValue).sum(), 18);
            close("sustained dummy report records real hit", dummy.report().entryCount(), 1);
            reset(); dummyHits.clear(); dummy.report().clear();
            dummy.config().sustained = false; dummy.applyConfig(); dummy.setHealth(100);
            check("finite half-health dummy cast starts", castDummy().succeeded(), "");
        });
        waitFor("finite dummy resolve", () -> resolves >= 9);
        once("finite dummy receives lightning and increased true damage", () -> {
            close("finite dummy loses eighteen lightning plus twenty true", dummy.getHealth(), 62);
            close("finite dummy actual components total thirty-eight", dummyHits.stream().mapToDouble(Float::doubleValue).sum(), 38);
            close("finite dummy report records both components", dummy.report().entryCount(), 2);
            dummy.discard();
            reset(); spawn(100); victim.setPos(0.5, -60, 12.5);
            player.setYRot(0); player.setXRot(-30);
            player.serverLevel().setDayTime(18000);
        });
        waitTicks(55);
        once("request visual verification", () -> visualRequested = true);
        waitFor("client visual verification", () -> visualDone);
        once("complete", () -> {});
    }

    private CastResult castDummy() {
        return SpellCaster.cast(player, ContentSpells.LIGHTNING_JUDGMENT, CastSource.API,
                SpellTarget.EntityTarget.of(dummy), 1);
    }

    private void reset() {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player);
        player.removeAllEffects(); player.setHealth(100); player.setAbsorptionAmount(0);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("lightning_power")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("critical_health")).setBaseValue(0);
        player.getAttribute(ModAttributes.get("crit_chance")).setBaseValue(0);
        player.getAttribute(ModAttributes.get("crit_damage_multiplier")).setBaseValue(1.5);
        player.getAttribute(ModAttributes.get("life_steal")).setBaseValue(0);
        Mana.set(player, 1000);
        hits.clear();
    }

    private void spawn(float health) {
        if (victim != null) victim.discard();
        victim = EntityType.HUSK.create(player.serverLevel());
        victim.setNoAi(true); victim.setNoGravity(true); victim.setPersistenceRequired();
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        victim.getAttribute(Attributes.ARMOR).setBaseValue(0);
        victim.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        victim.getAttribute(ModAttributes.get("critical_health")).setBaseValue(0);
        victim.setHealth(health); victim.moveTo(0.5, -60, 6.5, 180, 0);
        player.serverLevel().addFreshEntity(victim);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; if (index == steps.size()) done = true; }
            else if (++ticks > 240) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error); LogUtils.getLogger().error("Judgment smoke server", error); done = true;
        }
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
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.EASY, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(43L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true;
            if (visualRequested && !visualDone) visual(mc);
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error); LogUtils.getLogger().error("Judgment smoke client", error); finish(mc);
        }
    }

    private void visual(Minecraft mc) throws Exception {
        visualTicks++;
        maxAsh = Math.max(maxAsh, EntityAshRenderer.activeCount());
        maxPrepared = Math.max(maxPrepared, EntityAshRenderer.preparedCount());
        if (visualPhase == 0) {
            savedLightningFlashOption = mc.options.hideLightningFlash().get();
            mc.options.hideLightningFlash().set(false);
            SmokeSheetChecks.run(mc, this::check);
            ScreenFlashRenderer.clear();
            smokeCreatedBaseline = SmokeSheetParticle.createdCount();
            smokeRenderedBaseline = SmokeSheetParticle.renderedCount();
            cloudBaseline = LightningJudgmentEffects.cloudCount(); strikeBaseline = LightningJudgmentEffects.receivedCount();
            renderBaseline = LightningJudgmentEffects.renderedCount(); flashBaseline = ScreenFlashRenderer.addedCount();
            captureBaseline = ScreenFlashRenderer.captureCount();
            mc.player.setYRot(0); mc.player.setXRot(-30);
            mc.getSingleplayerServer().execute(() -> check("visual surviving cast accepted", cast(1).succeeded(), ""));
            visualPhase = 1;
        }
        if (visualPhase == 1) {
            if (LightningJudgmentEffects.cloudCount() > cloudBaseline + 30 && !screenshots.contains("judgment-chant-cloud.png"))
                shot(mc, "judgment-chant-cloud.png");
            if (LightningJudgmentEffects.receivedCount() > strikeBaseline && LightningJudgmentEffects.renderedCount() > renderBaseline
                    && !screenshots.contains("judgment-strike.png")) {
                shot(mc, "judgment-strike.png");
                check("judgment activates vanilla world lightning flash", mc.level.getSkyFlashTime() > 0, mc.level.getSkyFlashTime());
                var camera = mc.gameRenderer.getMainCamera().getPosition();
                var flashedSky = mc.level.getSkyColor(camera, 0);
                mc.options.hideLightningFlash().set(true);
                close("hide-lightning setting suppresses judgment world flash", mc.level.getSkyFlashTime(), 0);
                var darkSky = mc.level.getSkyColor(camera, 0);
                check("world flash brightens actual night sky", flashedSky.x + flashedSky.y + flashedSky.z
                        > darkSky.x + darkSky.y + darkSky.z + 0.1, flashedSky + " compared to " + darkSky);
                mc.options.hideLightningFlash().set(false);
                check("restoring lightning option exposes still-active flash", mc.level.getSkyFlashTime() > 0, mc.level.getSkyFlashTime());
            }
            if (visualTicks >= 55) {
                check("real chant emits gray cloud particles", LightningJudgmentEffects.cloudCount() > cloudBaseline, "");
                check("chant creates original smoke-sheet particles", SmokeSheetParticle.createdCount() > smokeCreatedBaseline, "");
                check("original smoke sheets reach actual world renderer", SmokeSheetParticle.renderedCount() > smokeRenderedBaseline, "");
                check("first strike reaches actual world renderer", LightningJudgmentEffects.renderedCount() > renderBaseline, "");
                close("surviving nonplayer does not flash caster", ScreenFlashRenderer.addedCount() - flashBaseline, 0);
                close("vanilla world lightning flash naturally expires", mc.level.getSkyFlashTime(), 0);
                mc.getSingleplayerServer().execute(() -> {
                    reset(); spawn(1); victim.setPos(0.5, -60, 12.5);
                    check("visual killing cast accepted", cast(1).succeeded(), "");
                });
                visualPhase = 2;
            }
        } else if (visualPhase == 2) {
            var state = ScreenFlashRenderer.state(0);
            if (ScreenFlashRenderer.addedCount() > flashBaseline && state.captured() && state.flashOpacity() > 0.95f
                    && !screenshots.contains("judgment-white.png")) shot(mc, "judgment-white.png");
            if (ScreenFlashRenderer.addedCount() > flashBaseline && state.ageTicks() >= 20 && state.ageTicks() < 36) {
                check("kill flashes caster even twelve blocks away", ScreenFlashRenderer.addedCount() > flashBaseline, "");
                check("GUI-hidden flash captures actual GPU view", mc.options.hideGui && state.captured()
                        && state.width() > 0 && state.height() > 0, state);
                close("one server flash captures one frame", ScreenFlashRenderer.captureCount() - captureBaseline, 1);
                mc.player.setYRot(12);
                visualPhase = 3; phaseTick = visualTicks;
            }
        } else if (visualPhase == 3 && visualTicks > phaseTick + 2) {
            check("white layer ends while frozen visual remains", ScreenFlashRenderer.state(0).flashOpacity() == 0
                    && ScreenFlashRenderer.state(0).afterimageOpacity() > 0, ScreenFlashRenderer.state(0));
            shot(mc, "judgment-afterimage.png");
            ScreenFlashRenderer.clear(); mc.player.setYRot(0); mc.player.setXRot(0); mc.player.xRotO = 0;
            visualPhase = 4; phaseTick = visualTicks;
        } else if (visualPhase == 4 && visualTicks > phaseTick + 2) {
            shot(mc, "judgment-ash.png");
            check("confirmed kill creates an independent ash model", maxAsh > 0, maxAsh);
            duplicateBaseline = ScreenFlashRenderer.captureCount();
            ScreenFlashRenderer.add(ScreenFlash.DEFAULT); ScreenFlashRenderer.add(ScreenFlash.DEFAULT);
            close("repeated flashes retain only one effect", ScreenFlashRenderer.activeCount(), 1);
            visualPhase = 5; phaseTick = visualTicks;
        } else if (visualPhase == 5 && visualTicks >= phaseTick + 45) {
            close("two same-frame triggers allocate and capture only once", ScreenFlashRenderer.captureCount() - duplicateBaseline, 1);
            check("expired flash frees its framebuffer", ScreenFlashRenderer.activeCount() == 0
                    && !ScreenFlashRenderer.hasSnapshot() && ScreenFlashRenderer.state(0).width() == 0, ScreenFlashRenderer.state(0));
            close("both strikes received", LightningJudgmentEffects.receivedCount() - strikeBaseline, 2);
            close("lightning expires", LightningJudgmentEffects.activeCount(), 0);
            close("ash expires", EntityAshRenderer.activeCount(), 0);
            close("ash preparation state expires", EntityAshRenderer.preparedCount(), 0);
            for (String file : List.of("judgment-chant-cloud.png", "judgment-strike.png", "judgment-white.png",
                    "judgment-afterimage.png", "judgment-ash.png"))
                check("saved current-run " + file, screenshots.contains(file)
                        && Files.isRegularFile(mc.gameDirectory.toPath().resolve(file)), "");
            visualDone = true;
        }
    }

    private void shot(Minecraft mc, String file) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file)); screenshots.add(file);
        }
    }

    private void close(String name, double actual, double expected) {
        check(name, Math.abs(actual - expected) < 0.001, actual + " expected " + expected);
    }

    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Judgment {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        if (savedLightningFlashOption != null) mc.options.hideLightningFlash().set(savedLightningFlashOption);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && index == steps.size() && !checks.isEmpty()
                && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        report.put("stepsCompleted", index); report.put("stepsTotal", steps.size());
        report.put("maximumAshModels", maxAsh); report.put("maximumPreparedEntities", maxPrepared);
        report.put("screenshots", screenshots);
        report.put("notCovered", List.of("remote multiplayer eight-block flash recipient boundary", "dedicated-server integration",
                "GPU cleanup after actual window resize or disconnect", "other spells"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("lightning-judgment-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Judgment smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
