package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.DomainSuppressionSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellClientConfig;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellDomainAmbience;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellDomainRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellPreviewClient;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainSavedData;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;

/** Domain Suppression and its shared geometry/ground selection only; never casts missile/fireball. */
public final class DomainSuppressionSmokeClient {
    private static final Vec3 POINT = new Vec3(0.5, -60, 4.5);
    private static final Vec3 REMOTE = new Vec3(1024.5, -60, 4.5);
    private static final ResourceLocation LEARNING = ResourceLocation.parse("cube_magic_content:study/domain_suppression");
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<CastEndReason> endings = new CopyOnWriteArrayList<>();
    private final String world = "domain-smoke-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done;
    private boolean requested, finished, respawnRequested, reopening, reopenRequested;
    private int index, ticks, probeTicks;
    private ServerPlayer player;
    private Pig enemy;
    private double baseSpeed, baseGravity, stageInitialHealth;
    private long fieldStarted, castStarted;
    private UUID lifetimeId, orphanId, pausedId, persistentId;
    private int pausedRemaining, previousServer;
    private volatile String probe;
    private record Step(String name, BooleanSupplier body) {}

    public DomainSuppressionSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.DOMAIN_SUPPRESSION.get()) endings.add(event.reason());
        });
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) { waitFor("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }); }
    private long now() { return player.serverLevel().getGameTime(); }

    private void buildSteps() {
        once("setup, definitions and geometry", () -> {
            player.teleportTo(0.5, -60, -4);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            Mana.set(player, 1000);
            var properties = ContentSpells.DOMAIN_SUPPRESSION.get().properties();
            check("60 tick damage-interruptible ordinary chant", properties.mode() == CastMode.CHANT_RELEASE
                    && properties.chantTicks() == 60 && properties.interrupt().interruptOnDamage(), properties);
            check("wind A grade and levels 1 to 3", properties.primaryElement().equals(ElementTypes.WIND.getKey())
                    && properties.rarity() == SpellRarity.A && properties.level() == 1 && properties.maxLevel() == 3, properties);
            check("18 second cooldown without charges", properties.cooldownTicks() == 360 && properties.maxCharges() == 0, properties);
            for (int tier = 1; tier <= 3; tier++) close("level " + tier + " mana", properties.manaCost(tier), 48 + 21.6 * (tier - 1));
            var rule = ContentSpells.DOMAIN_SUPPRESSION.get().targetRule();
            check("12 block ground projection and two indicators", rule.targeting().range() == 12
                    && rule.targeting().ground() && rule.targeting().dropFromAir() && rule.indicators().size() == 2, rule);
            check("indicator shares exact effect volume", rule.indicators().getFirst().shape() == SpellIndicator.Shape.VOLUME
                    && DomainSuppressionSpell.VOLUME.equals(rule.indicators().getFirst().volume())
                    && rule.indicators().get(1).anchor() == SpellIndicator.Anchor.CASTER, rule);
            geometry();
            ground();
            var entry = SpellStudy.server().entry(ContentSpells.DOMAIN_SUPPRESSION.getId()).orElseThrow();
            check("wind study page and no spell prerequisites", entry.parents().isEmpty()
                    && entry.page().equals(ResourceLocation.parse("cube_magic_content:wind")), entry);
            check("fresh player cannot learn before falling to death", !SpellStudy.canLearn(player, ContentSpells.DOMAIN_SUPPRESSION.getId()), "");
            SpellKnowledge.learn(player, ContentSpells.DOMAIN_SUPPRESSION.getId(), SpellKnowledge.LearnSource.API);
            SpellSlots.set(player, 0, Optional.of(ContentSpells.DOMAIN_SUPPRESSION.getId()));
            SpellSlots.select(player, 0);
            var handler = CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow();
            handler.getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            player.setYRot(0); player.setXRot(20);
            enemy = pig(POINT);
            baseSpeed = enemy.getAttributeValue(Attributes.MOVEMENT_SPEED);
            baseGravity = enemy.getAttributeValue(Attributes.GRAVITY);
        });
        waitTicks(12);
        probe("preview");
        once("interrupted chant", () -> {
            check("interrupt test starts", cast(POINT, 1).succeeded() && SpellCaster.isCasting(player), "");
            player.hurt(player.damageSources().magic(), 1);
            check("actual hurt interrupts chant", !SpellCaster.isCasting(player) && endings.contains(CastEndReason.INTERRUPTED_DAMAGE), endings);
            close("interrupt does not spend mana", Mana.get(player), 1000);
            check("interrupt does not start cooldown", SpellCaster.cooldown(player, ContentSpells.DOMAIN_SUPPRESSION) == 0, "");
            check("out of range ground is refused", cast(POINT.add(0, 0, 20), 1).failureReason()
                    .filter(f -> f == CastFailure.TARGET_OUT_OF_RANGE).isPresent(), "");
            check("explicit unsupported air point is refused", cast(POINT.add(0, 3, 0), 1).failureReason()
                    .filter(f -> f == CastFailure.NO_GROUND).isPresent(), "");
            close("invalid targets do not spend mana", Mana.get(player), 1000);
            castStarted = now();
            check("real level two chant accepted", cast(POINT, 2).succeeded(), "");
        });
        probe("chant");
        waitFor("chant before completion", () -> now() >= castStarted + 58);
        once("59 tick chant is still pending", () -> {
            check("not resolved before 60 ticks", SpellCaster.isCasting(player), now() - castStarted);
            close("mana retained before resolve", Mana.get(player), 1000);
        });
        waitFor("automatic 60 tick release", () -> {
            if (SpellCaster.isCasting(player)) return false;
            check("ordinary chant resolves at 60 ticks", now() - castStarted == 60 && endings.contains(CastEndReason.COMPLETED), now() - castStarted);
            close("level two resolve spends 69.6 mana", Mana.get(player), 930.4);
            check("resolve starts ordinary 18 s cooldown", SpellCaster.cooldown(player, ContentSpells.DOMAIN_SUPPRESSION) >= 359, SpellCaster.cooldown(player, ContentSpells.DOMAIN_SUPPRESSION));
            fieldStarted = now();
            return true;
        });
        waitTicks(2);
        once("real cast native effects", () -> effect("real level two field", 1, 0.5));
        once("camera for whole field", () -> {
            player.getAbilities().mayfly = true; player.getAbilities().flying = true; player.onUpdateAbilities();
            player.teleportTo(-10, -52, -10);
        });
        probe("active");
        once("camera for boundary", () -> player.teleportTo(-4.5, -57, -1.5));
        probe("boundary");
        once("camera inside field", () -> player.teleportTo(POINT.x, POINT.y + 2, POINT.z));
        probe("inside");
        once("restore gameplay camera", () -> {
            player.teleportTo(0.5, -60, -4);
            player.getAbilities().flying = false; player.getAbilities().mayfly = false; player.onUpdateAbilities();
        });
        waitFor("real field expiration", () -> now() >= fieldStarted + 161);
        once("real field cleanup", () -> clearEffect("real cast expires after eight seconds"));
        // The client keeps fading the loops for 15 ticks after removal.
        waitTicks(20);
        probe("cleared");

        for (int tier = 1; tier <= 3; tier++) {
            final int value = tier;
            once("spawn level " + tier, () -> {
                stageInitialHealth = enemy.getHealth();
                spawn(value, 25); fieldStarted = now();
            });
            waitTicks(2);
            once("verify level " + tier, () -> {
                effect("level " + value, value - 1, 0.5);
                close("level " + value + " leaves caster speed alone", player.getAttributeValue(Attributes.MOVEMENT_SPEED), 0.1);
                close("level " + value + " does not damage before expiry", enemy.getHealth(), stageInitialHealth);
            });
            once("continuous tier " + tier + " next tick", () -> effect("level " + value + " continues next tick", value - 1, 0.5));
            waitFor("expire level " + tier, () -> now() >= fieldStarted + 26);
            once("clear level " + tier, () -> {
                clearEffect("level " + value + " expiry");
                close("level " + value + " expires with one wind hit", enemy.getHealth(), stageInitialHealth - (12 + 8 * Math.sqrt(value)));
            });
        }

        once("overlapping domains", () -> {
            spawn(1, 90); spawn(3, 25); fieldStarted = now();
        });
        waitTicks(2);
        once("strongest overlap", () -> effect("strong overlapping field", 2, 0.5));
        waitFor("strong field expires", () -> now() >= fieldStarted + 26);
        once("downgrade to surviving weak field", () -> {
            effect("remaining weak field after strong expiry", 0, 0.5);
            var board = player.serverLevel().getScoreboard();
            var team = board.addPlayerTeam("domain_allies");
            team.setAllowFriendlyFire(true);
            board.addPlayerToTeam(player.getScoreboardName(), team);
            board.addPlayerToTeam(enemy.getScoreboardName(), team);
        });
        once("live alliances exclude allies", () -> {
            clearEffect("new ally removed even with friendly fire enabled");
            player.serverLevel().getScoreboard().removePlayerFromTeam(enemy.getScoreboardName(), player.getTeam());
        });
        once("hostile again", () -> {
            effect("hostility restored inside active field", 0, 0.5);
            enemy.removeEffect(ContentEffects.WIND_PRESSURE);
        });
        once("dispel cannot suppress continuing field", () -> {
            effect("dispel reapplied next tick", 0, 0.5);
            enemy.teleportTo(POINT.x + 5, POINT.y, POINT.z);
        });
        once("exit clears immediately", () -> {
            clearEffect("leaving field clears speed and gravity");
            enemy.teleportTo(POINT.x, POINT.y, POINT.z);
        });
        once("reentry", () -> effect("reentry restores weak field", 0, 0.5));
        waitFor("last overlap expires", () -> now() >= fieldStarted + 91);
        once("all contributions gone", () -> clearEffect("last overlap expiry cleans attributes"));

        once("precise lifetime", () -> {
            stageInitialHealth = enemy.getHealth();
            lifetimeId = spawn(1, 160); fieldStarted = now();
        });
        waitFor("last active tick", () -> {
            if (now() < fieldStarted + 159) return false;
            effect("field alive at tick 159", 0, 0.5);
            close("no ending hit before tick 160", enemy.getHealth(), stageInitialHealth);
            check("authoritative age is 159", view(lifetimeId).age() == 159, view(lifetimeId));
            return true;
        });
        waitFor("lifetime boundary", () -> {
            if (now() < fieldStarted + 160) return false;
            clearEffect("field ended at tick 160");
            close("one ending wind hit at tick 160", enemy.getHealth(), stageInitialHealth - 20);
            check("exact duration removes authoritative UUID", SpellDomains.views(player.serverLevel()).stream()
                    .noneMatch(v -> v.id().equals(lifetimeId)), lifetimeId);
            return true;
        });

        once("unloaded remote domain", () -> {
            check("remote centre chunk starts unloaded", player.serverLevel().getChunkSource().getChunkNow(64, 0) == null, "");
            pausedId = spawnAt(REMOTE, 1, 600); fieldStarted = now();
        });
        waitTicks(12);
        once("unloaded domain stays paused", () -> {
            var area = view(pausedId);
            check("unloaded domain consumes no active ticks", area.paused() && area.age() == 0 && area.remaining() == 600, area);
            player.teleportTo(REMOTE.x, REMOTE.y, REMOTE.z - 4);
        });
        waitFor("remote player loads centre", () -> {
            if (ticks % 100 == 0) LogUtils.getLogger().info("Domain remote wait: player={} centreLoaded={} area={}",
                    player.position(), player.serverLevel().getChunkSource().getChunkNow(64, 0) != null, view(pausedId));
            return !view(pausedId).paused() && view(pausedId).age() >= 3;
        });
        probe("late-watch");
        once("return from remote", () -> player.teleportTo(0.5, -60, -4));
        waitFor("natural remote chunk unload", () -> view(pausedId).paused());
        once("record paused clock", () -> pausedRemaining = view(pausedId).remaining());
        waitTicks(12);
        once("pause freezes remaining lifetime", () -> {
            check("natural unload freezes active lifetime", view(pausedId).remaining() == pausedRemaining, view(pausedId));
            player.teleportTo(REMOTE.x, REMOTE.y, REMOTE.z - 4);
        });
        waitFor("remote resumes after reload", () -> !view(pausedId).paused() && view(pausedId).remaining() < pausedRemaining);
        once("resume and cancel", () -> {
            check("same UUID resumes remaining ticks", view(pausedId).remaining() > 0 && view(pausedId).remaining() < pausedRemaining, view(pausedId));
            check("explicit cancel removes domain", SpellDomains.cancel(player.serverLevel(), pausedId), "");
            player.teleportTo(0.5, -60, -4);
        });

        once("totem saved fall", () -> {
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            player.setHealth(20); player.invulnerableTime = 0;
            player.hurt(player.damageSources().fall(), 1000);
            check("lethal fall consumed totem without death", player.isAlive() && player.getOffhandItem().isEmpty(), player.getHealth());
            check("totem saved fall does not unlock learning", !SpellStudy.canLearn(player, ContentSpells.DOMAIN_SUPPRESSION.getId()), "");
            orphanId = spawn(2, 160); fieldStarted = now();
        });
        waitTicks(2);
        once("owner death", () -> {
            effect("owner field before actual fall death", 1, 0.5);
            player.invulnerableTime = 0;
            player.hurt(player.damageSources().fall(), 1000);
            check("actual fall reaches death", !player.isAlive(), player.getHealth());
        });
        waitFor("real player respawn", () -> player.isAlive() && player.tickCount > 10);
        once("learning and owner independence", () -> {
            check("fall death advancement survives respawn", player.getAdvancements().getOrStartProgress(
                    player.server.getAdvancements().get(LEARNING)).isDone(), "");
            SpellKnowledge.forget(player, ContentSpells.MAGIC_MISSILE.getId());
            check("fall death allows learning without any spell prerequisite", SpellStudy.canLearn(player, ContentSpells.DOMAIN_SUPPRESSION.getId()), "");
            effect("field continues after owner death and respawn", 1, 0.5);
        });
        waitFor("orphan domain expires", () -> now() >= fieldStarted + 161);
        once("orphan cleanup", () -> clearEffect("owner death does not change fixed field duration"));

        once("SavedData roundtrip", () -> {
            persistentId = spawn(3, 600);
            var level = player.serverLevel();
            var saved = DomainSavedData.get(level).save(new CompoundTag(), level.registryAccess());
            var loaded = DomainSavedData.load(saved, level.registryAccess());
            var copy = loaded.views().stream().filter(v -> v.id().equals(persistentId)).findFirst().orElseThrow();
            check("SavedData retains UUID geometry anchor and lifetime", copy.anchor().equals(POINT)
                    && copy.volume().equals(DomainSuppressionSpell.VOLUME) && copy.age() == 0 && copy.remaining() == 600, copy);
            var entry = saved.getList("Areas", 10).stream().map(t -> (CompoundTag)t)
                    .filter(t -> t.getUUID("Id").equals(persistentId)).findFirst().orElseThrow();
            check("SavedData retains captured caster and spell level", entry.getCompound("Origin").getUUID("Caster").equals(player.getUUID())
                    && entry.getCompound("Data").getInt("SpellLevel") == 3, entry);
            check("SavedData decode and encode preserves payload", loaded.save(new CompoundTag(), level.registryAccess()).equals(saved), saved);
            previousServer = System.identityHashCode(player.server);
            player.server.saveEverything(false, true, true);
        });
        probe("reopen");
        once("world reopened in same JVM", () -> {
            check("world reopen created another integrated server", previousServer != System.identityHashCode(player.server), previousServer);
            var persisted = view(persistentId);
            check("reopen retains exact UUID and remaining active lifetime", persisted.age() + persisted.remaining() == 600
                    && persisted.remaining() > 400 && persisted.remaining() < 600, persisted);
            check("fall study advancement persisted through world reopen", player.getAdvancements().getOrStartProgress(
                    player.server.getAdvancements().get(LEARNING)).isDone(), "");
        });
        probe("reloaded");
        once("clean reopened domain", () -> check("reopened domain can end normally", SpellDomains.cancel(player.serverLevel(), persistentId), ""));
        once("complete", () -> done = true);
    }

    private void geometry() {
        var box = DomainSuppressionSpell.VOLUME;
        check("fixed box 5 by 5 by 16", box.shape() == SpellVolume.Shape.BOX && box.width() == 5
                && box.depth() == 5 && box.height() == 16, box);
        check("volume NBT roundtrip", SpellVolume.load(box.save()).equals(box), box.save());
        check("box includes lower and upper corners", box.intersects(Vec3.ZERO, at(-2.5, 0, -2.5))
                && box.intersects(Vec3.ZERO, at(2.5, 16, 2.5)), box);
        check("box excludes below bottom", !box.intersects(Vec3.ZERO, at(0, -0.01, 0)), "");
        check("box excludes above top", !box.intersects(Vec3.ZERO, at(0, 16.01, 0)), "");
        check("box excludes just beyond side", !box.intersects(Vec3.ZERO, at(2.501, 8, 0)), "");
        close("square boundary perimeter", box.perimeter(), 20);
        check("square boundary wraps", box.boundary(0).offset().distanceTo(box.boundary(box.perimeter()).offset()) < 1e-9, box);
        check("square corner sampling", box.boundary(5).offset().equals(new Vec3(2.5, 0, -2.5)), box.boundary(5));
        var cylinder = SpellVolume.cylinder(2, 4);
        check("cylinder rejects bounding box diagonal corner", !cylinder.intersects(Vec3.ZERO, at(1.8, 2, 1.8)), cylinder);
        check("cylinder includes exact radius", cylinder.intersects(Vec3.ZERO, at(2, 2, 0)), cylinder);
        check("cylinder excludes outside radius", !cylinder.intersects(Vec3.ZERO, at(2.01, 2, 0)), cylinder);
        check("cylinder tests nearest entity box point", cylinder.intersects(Vec3.ZERO, new AABB(1.9, 0, -0.1, 2.4, 1, 0.1)), cylinder);
        check("cylinder NBT roundtrip", SpellVolume.load(cylinder.save()).equals(cylinder), cylinder.save());
        close("cylinder circular perimeter", cylinder.perimeter(), 4 * Math.PI);
        close("cylinder sampled boundary radius", cylinder.boundary(2.3).offset().length(), 2);
    }

    private static AABB at(double x, double y, double z) { return new AABB(x, y, z, x, y, z); }

    private void ground() {
        var level = player.serverLevel();
        var projected = TargetSelector.fallingGroundPoint(level, POINT.add(0, 5, 0), 24);
        check("air point projects vertically to ground", projected != null && projected.distanceTo(POINT) < 1e-6, projected);
        check("insufficient drop returns no ground", TargetSelector.fallingGroundPoint(level, POINT.add(0, 5, 0), 2) == null, "");
        player.setYRot(0); player.setXRot(-45);
        var selected = TargetSelector.acquire(player, ContentSpells.DOMAIN_SUPPRESSION.get().targetRule().targeting());
        check("real upward look acquires grounded point", selected.position(level).filter(p -> Math.abs(p.y + 60) < 1e-6).isPresent(), selected);
        check("upward look landing respects final eye range", TargetSelector.validate(player,
                ContentSpells.DOMAIN_SUPPRESSION.get().targetRule().targeting(), selected, false).isEmpty(), selected);
        var far = new SpellTarget.PositionTarget(new Vec3(0.5, -60, 20));
        check("final projected ground outside 12 blocks rejected", TargetSelector.validate(player,
                ContentSpells.DOMAIN_SUPPRESSION.get().targetRule().targeting(), far, false)
                .equals(Optional.of(CastFailure.TARGET_OUT_OF_RANGE)), far);
        player.setXRot(20);
    }

    private UUID spawn(int tier, int duration) {
        return spawnAt(POINT, tier, duration);
    }

    private UUID spawnAt(Vec3 anchor, int tier, int duration) {
        CompoundTag data = new CompoundTag(); data.putInt("SpellLevel", tier);
        data.putDouble("EndDamage", DomainSuppressionSpell.END_DAMAGE.evaluate(
                SpellFormula.Env.of(player, ContentSpells.DOMAIN_SUPPRESSION.get(), tier)));
        data.put("Offense", OffensiveSnapshot.capture(player).save());
        return SpellDomains.spawn(player.serverLevel(), ContentDomains.DOMAIN_SUPPRESSION, anchor,
                DomainSuppressionSpell.VOLUME, duration, SpellRelations.DamageOrigin.capture(player), data,
                new DomainVisual(DomainSuppressionSpell.WIND_TEXTURE, DomainSuppressionSpell.COLOR, 765, true));
    }

    private SpellDomains.View view(UUID id) {
        return SpellDomains.views(player.serverLevel()).stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow();
    }

    private CastResult cast(Vec3 point, int tier) {
        return SpellCaster.cast(player, ContentSpells.DOMAIN_SUPPRESSION, CastSource.API,
                new SpellTarget.PositionTarget(point), tier);
    }

    private Pig pig(Vec3 point) {
        var pig = EntityType.PIG.create(player.serverLevel());
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); pig.setHealth(1000);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.setNoAi(true); pig.setNoGravity(true); pig.moveTo(point.x, point.y, point.z, 0, 0);
        player.serverLevel().addFreshEntity(pig);
        return pig;
    }

    private void effect(String prefix, int amplifier, double speedFactor) {
        var effect = enemy.getEffect(ContentEffects.WIND_PRESSURE);
        check(prefix + " effect tier", effect != null && effect.getAmplifier() == amplifier, effect);
        close(prefix + " speed", enemy.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed * speedFactor);
        close(prefix + " gravity fixed +25%", enemy.getAttributeValue(Attributes.GRAVITY), baseGravity * 1.25);
    }

    private void clearEffect(String name) {
        check(name + " no effect", !enemy.hasEffect(ContentEffects.WIND_PRESSURE), enemy.getEffect(ContentEffects.WIND_PRESSURE));
        close(name + " native speed restored", enemy.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed);
        close(name + " native gravity restored", enemy.getAttributeValue(Attributes.GRAVITY), baseGravity);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        // Resolve the current instance every tick: a respawn replaces ServerPlayer.
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error);
            LogUtils.getLogger().error("Domain smoke server", error); done = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (reopening && !reopenRequested && mc.getSingleplayerServer() == null && mc.getOverlay() == null) {
                reopenRequested = true;
                mc.createWorldOpenFlows().openWorld(world, () -> {
                    check("world reopen callback", false, "World open flow failed"); done = true;
                });
                return;
            }
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(17L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.screen instanceof DeathScreen && mc.player != null && !respawnRequested) {
                respawnRequested = true; mc.player.respawn(); mc.setScreen(null); return;
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true;
            if (reopening) reopening = false;
            if (probe != null) clientProbe(mc);
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error);
            LogUtils.getLogger().error("Domain smoke client", error); finish(mc);
        }
    }

    private void clientProbe(Minecraft mc) throws Exception {
        if (probe.equals("reopen")) {
            connected = false; reopening = true; probe = null; probeTicks = 0;
            mc.level.disconnect(); mc.disconnect(); mc.setScreen(new TitleScreen());
            return;
        }
        if (probeTicks == 0) {
            SpellClientConfig.setShowDefaultIndicators(probe.equals("preview") || probe.equals("chant"));
            mc.options.setCameraType(CameraType.FIRST_PERSON);
            mc.options.hideGui = probe.equals("active") || probe.equals("boundary");
        }
        mc.player.setYRot(probe.equals("active") ? -36 : probe.equals("boundary") ? -40 : 0);
        mc.player.setXRot(probe.equals("active") ? 4 : probe.equals("boundary") ? 30 : probe.equals("preview") ? 20 : -18);
        if (++probeTicks < 8) return;
        switch (probe) {
            case "preview" -> {
                check("local backslash preference enables full default volume", SpellClientConfig.showDefaultIndicators()
                        && SpellPreviewClient.current().filter(p -> p.spell() == ContentSpells.DOMAIN_SUPPRESSION.get()).isPresent(), SpellPreviewClient.current());
                var icon = SpellIcons.texture(ContentSpells.DOMAIN_SUPPRESSION.get());
                check("dedicated domain icon resource", mc.getResourceManager().getResource(icon).isPresent()
                        && icon.toString().equals("cube_magic_content:textures/gui/spell/domain_suppression.png"), icon);
                check("wind pressure icon resource", mc.getResourceManager().getResource(ResourceLocation.parse(
                        "cube_magic_content:textures/mob_effect/wind_pressure.png")).isPresent(), "");
                check("wind arc texture resource", mc.getResourceManager().getResource(ResourceLocation.parse(
                        "cube_magic_content:textures/effect/wind_arc.png")).isPresent(), "");
                for (String sound : List.of("chant", "inside", "outside")) {
                    var event = ResourceLocation.parse("cube_magic_content:spell.domain_suppression." + sound);
                    check("domain " + sound + " sound event and ogg resolve", mc.getSoundManager().getSoundEvent(event) != null
                            && mc.getResourceManager().getResource(ResourceLocation.parse(
                            "cube_magic_content:sounds/spell/domain_suppression_" + sound + ".ogg")).isPresent(), event);
                }
                String description = SpellText.description(ContentSpells.DOMAIN_SUPPRESSION.get(), SpellText.Values.REGISTERED,
                        mc.player).orElseThrow().getString();
                check("domain description substitutes speed and ending damage formulas",
                        ContentSpells.DOMAIN_SUPPRESSION.get().descriptionValues().size() == 2
                        && !description.contains("%s") && description.contains("50")
                        && description.contains("25") && description.contains("20"), description);
            }
            case "chant" -> check("full personal chant has locked target marker", SpellClientConfig.showDefaultIndicators()
                    && ClientSpellState.markers().stream().anyMatch(m -> m.entityId() == mc.player.getId()
                    && m.spell() == ContentSpells.DOMAIN_SUPPRESSION.get()), ClientSpellState.markers());
            case "active", "boundary", "inside", "late-watch", "reloaded" -> {
                check("active domain snapshot reaches client", SpellDomainRenderer.activeCount() >= 1, SpellDomainRenderer.activeCount());
                check("active wind and rune domain rendered", SpellDomainRenderer.renderedCount() >= 1, SpellDomainRenderer.renderedCount());
                if (probe.equals("active") || probe.equals("boundary"))
                    check(probe + " outside listener hears only the boundary loop", SpellDomainAmbience.playingCount(false) >= 1
                            && SpellDomainAmbience.playingCount(true) == 0, SpellDomainAmbience.playingCount(true) + "/" + SpellDomainAmbience.playingCount(false));
                if (probe.equals("inside"))
                    check("inside listener hears the inside loop", SpellDomainAmbience.playingCount(true) == 1,
                            SpellDomainAmbience.playingCount(true) + "/" + SpellDomainAmbience.playingCount(false));
                if (probe.equals("active")) check("shared bracelet glyphs retain a worn bracelet", ManaBraceletItem.wearing(mc.player), "");
            }
            case "cleared" -> {
                check("ended domain removed from client", SpellDomainRenderer.activeCount() == 0, SpellDomainRenderer.activeCount());
                check("ended domain ambience faded and released", SpellDomainAmbience.playingCount(true) == 0
                        && SpellDomainAmbience.playingCount(false) == 0, SpellDomainAmbience.playingCount(true) + "/" + SpellDomainAmbience.playingCount(false));
            }
            default -> throw new AssertionError("Unknown probe " + probe);
        }
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve("domain-" + probe + ".png"));
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.hideGui = false; probe = null; probeTicks = 0;
    }

    private void close(String name, double actual, double expected) {
        check(name, Math.abs(actual - expected) < 0.0002, actual + " expected " + expected);
    }

    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail));
        checks.add(result); LogUtils.getLogger().info("Domain {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("completedSteps", index); report.put("totalSteps", steps.size());
        report.put("checks", checks);
        report.put("notCovered", List.of("cross-process restart", "remote dedicated-server integration", "unrelated spell regression"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("domain-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Domain smoke report", error); }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(); mc.stop();
    }
}
