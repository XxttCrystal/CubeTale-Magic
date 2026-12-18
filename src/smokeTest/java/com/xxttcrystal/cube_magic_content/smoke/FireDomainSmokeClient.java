package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.client.fire.FireDomainEffects;
import com.xxttcrystal.cube_magic_content.client.fire.FireDomainParticles;
import com.xxttcrystal.cube_magic_content.registry.*;
import com.xxttcrystal.cube_magic_content.spell.FireDomainSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainSavedData;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import top.theillusivec4.curios.api.CuriosApi;

/** Only Fire Domain, its two-form transport and its authored resources. Never casts the prerequisite fireball. */
public final class FireDomainSmokeClient {
    private static final boolean VISUAL_ONLY = Boolean.getBoolean("cmc.fireDomainVisualOnly");
    private static final Vec3 HOME = new Vec3(0.5, -60, 0.5);
    private static final Vec3 POINT = HOME.add(0, 0, 7);
    private static final ResourceLocation ID = FireDomainResourceIds.SPELL;
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Hit> hits = new CopyOnWriteArrayList<>();
    private final List<CastEndReason> endings = new CopyOnWriteArrayList<>();
    private final List<Entity> fixtures = new ArrayList<>();
    private final Set<String> screenshots = new LinkedHashSet<>();
    private final String world = "fire-domain-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 360_000_000_000L;
    private volatile boolean connected, done;
    private volatile String probe;
    private boolean requested, finished, reopening, reopenRequested;
    private int index, ticks, probeTicks, resolves, previousServer, originalGuiScale;
    private int emittedBaseline, createdBaseline, formAtStart;
    private long fieldStarted;
    private ServerPlayer player;
    private Pig enemy, ally, outside, pushed;
    private Vec3 pinnedEnemy, pushStart;
    private Husk approaching;
    private UUID domain, persisted;
    private int savedRemaining;
    private record Step(String name, BooleanSupplier body) {}
    private record Hit(UUID target, long tick, boolean fire, float amount, boolean hasDirectEntity) {}

    public FireDomainSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Pre event) -> {
            // Re-enter every tick to measure the repeat-contact cadence independently of the authored push-out.
            if (pinnedEnemy != null && enemy != null && event.getLevel() == enemy.level() && enemy.isAlive())
                enemy.setPos(pinnedEnemy);
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.Resolved event) -> {
            if (event.context().spell() != ContentSpells.FIRE_DOMAIN.get()) return;
            resolves++;
            close("resolve " + resolves + " automatic 30 tick chant", now() - event.context().startTick(), 30);
            close("resolve " + resolves + " progress", event.context().progress(), 30);
            close("resolve " + resolves + " keeps captured form", event.context().formIndex(), formAtStart);
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.FIRE_DOMAIN.get()) endings.add(event.reason());
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            boolean fire = event.getSource().is(ModDamageTypes.FIRE);
            if (fire || event.getSource().is(ModDamageTypes.TRUE)) hits.add(new Hit(event.getEntity().getUUID(),
                    event.getEntity().level().getGameTime(), fire, event.getNewDamage(), event.getSource().getDirectEntity() != null));
        });
        if (VISUAL_ONLY) buildVisualSteps(); else buildSteps();
    }

    private void once(String name, Runnable action) { steps.add(new Step(name, () -> { action.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier ready) { steps.add(new Step(name, ready)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) { waitFor("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }); }
    private long now() { return player.serverLevel().getGameTime(); }

    private void buildVisualSteps() {
        once("visual fixture", () -> {
            player.teleportTo(HOME.x, HOME.y, HOME.z); player.setNoGravity(true);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            Mana.set(player, 1000);
            SpellKnowledge.learn(player, ID, SpellKnowledge.LearnSource.API);
            SpellSlots.set(player, 0, Optional.of(ID)); SpellSlots.select(player, 0);
            var handler = CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow();
            handler.getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            setForm(0); player.setYRot(0); player.setXRot(18);
        });
        waitTicks(12); probe("resources");
        once("visual first form", () -> domain = spawn(POINT, 0, 1, 160));
        probe("form-one-scale-2"); probe("form-one-scale-3"); probe("form-one-scale-4");
        once("visual second form", () -> {
            SpellDomains.cancel(player.serverLevel(), domain); setForm(1); domain = spawn(HOME, 1, 1, 160);
        });
        probe("form-two-scale-2"); probe("form-two-scale-3"); probe("form-two-scale-4");
        once("remove visual field", () -> SpellDomains.cancel(player.serverLevel(), domain));
        waitTicks(20); probe("cleared"); once("complete", () -> {});
    }

    private void buildSteps() {
        once("contract, geometry and learning", () -> {
            player.teleportTo(HOME.x, HOME.y, HOME.z); player.setNoGravity(true);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            reset();
            var spell = ContentSpells.FIRE_DOMAIN.get(); var p = spell.properties();
            check("content registration", ContentSpells.FIRE_DOMAIN.getId().equals(ID), ContentSpells.FIRE_DOMAIN.getId());
            check("fire A level 1 through 10", p.primaryElement().equals(ElementTypes.FIRE.getKey())
                    && p.rarity() == SpellRarity.A && p.level() == 1 && p.maxLevel() == 10, p);
            check("ordinary 1.5 second damage-interruptible chant", p.mode() == CastMode.CHANT_RELEASE
                    && p.chantTicks() == 30 && p.interrupt().interruptOnDamage(), p);
            check("25 second uncharged cooldown", p.cooldownTicks() == 500 && !p.hasCharges(), p);
            for (int n = 1; n <= 10; n++) {
                close("level " + n + " linear mana", p.manaCost(n), 40 + 18 * (n - 1));
                close("level " + n + " form one fire formula", FireDomainSpell.FORM_ONE_DAMAGE.evaluate(SpellFormula.Env.registered(spell, n)), 2 * Math.sqrt(n));
                close("level " + n + " form two fire formula", FireDomainSpell.FORM_TWO_FIRE_DAMAGE.evaluate(SpellFormula.Env.registered(spell, n)), 2 * Math.sqrt(n));
                close("level " + n + " form two true formula", FireDomainSpell.FORM_TWO_TRUE_DAMAGE.evaluate(SpellFormula.Env.registered(spell, n)), 2);
            }
            var forms = spell.forms();
            check("two stable authored forms", forms.size() == 2 && forms.get(0).id().equals(FireDomainResourceIds.FORM_ONE)
                    && forms.get(1).id().equals(FireDomainResourceIds.FORM_TWO), forms);
            close("both forms last eight seconds", forms.get(0).durationTicks() + forms.get(1).durationTicks(), 320);
            check("both forms stay fixed after release", forms.stream().noneMatch(f -> f.followsCaster()), forms);
            check("radius three height three cylinder", FireDomainSpell.VOLUME.shape() == SpellVolume.Shape.CYLINDER
                    && FireDomainSpell.VOLUME.radius() == 3 && FireDomainSpell.VOLUME.height() == 3, FireDomainSpell.VOLUME);
            check("cylinder excludes square corner", !FireDomainSpell.VOLUME.intersects(Vec3.ZERO, new AABB(2.9, 1, 2.9, 3, 2, 3)), "");
            check("cylinder includes exact radial boundary", FireDomainSpell.VOLUME.intersects(Vec3.ZERO, new AABB(3, 1, 0, 3, 1, 0)), "");
            check("cylinder excludes over height", !FireDomainSpell.VOLUME.intersects(Vec3.ZERO, new AABB(0, 3.01, 0, 0, 3.01, 0)), "");
            check("cylinder NBT roundtrip", SpellVolume.load(FireDomainSpell.VOLUME.save()).equals(FireDomainSpell.VOLUME), "");
            learning();
            SpellKnowledge.learn(player, ID, 10, SpellKnowledge.LearnSource.API);
            SpellKnowledge.setLevel(player, ID, 1);
            SpellSlots.set(player, 0, Optional.of(ID)); SpellSlots.select(player, 0);
            var handler = CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow();
            handler.getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            setForm(0); player.setYRot(0); player.setXRot(18);
        });
        waitTicks(12);
        probe("preview-one");
        probe("zero-request");
        once("zero direction is ignored", () -> close("zero direction changes no form", form(), 0));
        probe("b-burst");
        once("real B request and debounce", () -> close("B and same-tick repeated request advance once", form(), 1));
        probe("preview-two");
        once("empty selected slot", () -> SpellSlots.set(player, 0, Optional.empty()));
        probe("positive-request");
        once("empty slot ignores request", () -> {
            close("empty selected slot preserves fire form", form(), 1);
            SpellSlots.set(player, 0, Optional.of(ContentSpells.FIREBALL.getId()));
        });
        probe("positive-request");
        once("single form request", () -> {
            close("single-form slot cannot change another spell", form(), 1);
            SpellSlots.set(player, 0, Optional.of(ID));
            player.getAttribute(ModAttributes.get("spell_slots")).setBaseValue(0);
        });
        probe("positive-request");
        once("zero usable slots ignore stored entry", () -> {
            close("no unlocked spell slots cannot cycle hidden stored entry", form(), 1);
            player.getAttribute(ModAttributes.get("spell_slots")).setBaseValue(4);
            SpellKnowledge.forget(player, ID);
        });
        probe("positive-request");
        once("unlearned selected entry ignored", () -> {
            close("unlearned selected spell cannot cycle", form(), 1);
            SpellKnowledge.learn(player, ID, 10, SpellKnowledge.LearnSource.API);
            SpellKnowledge.setLevel(player, ID, 1);
            player.setGameMode(GameType.SPECTATOR);
        });
        probe("positive-request");
        once("spectator request ignored", () -> {
            close("spectator cannot cycle", form(), 1);
            player.setGameMode(GameType.SURVIVAL);
            SpellSlots.set(player, 0, Optional.of(ResourceLocation.parse("cube_magic_content:missing_smoke_spell")));
        });
        probe("positive-request");
        once("unknown slot cannot mutate existing spell state", () -> {
            close("unknown selected id preserves fire form", form(), 1);
            SpellSlots.set(player, 0, Optional.of(ID));
            setForm(0); reset();
            check("explicit cancellation chant starts", cast(new SpellTarget.PositionTarget(POINT), 1).succeeded(), "");
            close("chant prepays no mana", Mana.get(player), 1000);
            close("chant starts no cooldown", SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN), 0);
        });
        waitTicks(3);
        once("ordinary release and explicit cancellation", () -> {
            check("ordinary physical release keeps chant", !SpellCaster.release(player) && SpellCaster.isCasting(player), "");
            check("manual cancel succeeds", SpellCaster.cancel(player), "");
            check("manual cancellation reason", endings.getLast() == CastEndReason.CANCELLED, endings);
            close("cancelled chant costs no mana", Mana.get(player), 1000);
            close("cancelled chant has no cooldown", SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN), 0);
            check("damage interruption chant starts", cast(new SpellTarget.PositionTarget(POINT), 1).succeeded(), "");
            player.invulnerableTime = 0; player.hurt(player.damageSources().magic(), 1);
            check("real hurt interrupts ordinary chant", !SpellCaster.isCasting(player)
                    && endings.getLast() == CastEndReason.INTERRUPTED_DAMAGE, endings);
            close("hurt interruption costs no mana", Mana.get(player), 1000);
            close("hurt interruption has no cooldown", SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN), 0);
        });
        waitTicks(32);
        once("no late release and resource failures", () -> {
            close("cancelled and interrupted casts never resolve", resolves, 0);
            check("cancelled casts create no field", SpellDomains.views(player.serverLevel()).isEmpty(), "");
            Mana.set(player, 39);
            check("below level-one cost rejected", cast(new SpellTarget.PositionTarget(POINT), 1).failureReason()
                    .filter(f -> f == CastFailure.NOT_ENOUGH_MANA).isPresent(), "");
            Mana.set(player, 1000);
            check("mana-loss fixture begins", cast(new SpellTarget.PositionTarget(POINT), 1).succeeded(), ""); Mana.set(player, 0);
        });
        waitTicks(32);
        once("mana loss at resolve and targeting", () -> {
            check("mana lost at completion prevents field", resolves == 0 && !SpellCaster.isCasting(player)
                    && endings.getLast() == CastEndReason.INTERRUPTED_MANA, endings);
            close("unpaid resolve starts no cooldown", SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN), 0);
            reset();
            check("point beyond sixteen refused", cast(new SpellTarget.PositionTarget(HOME.add(0, 0, 20)), 1)
                    .failureReason().filter(f -> f == CastFailure.TARGET_OUT_OF_RANGE).isPresent(), "");
            enemy = pig(POINT); ally = pig(POINT.add(1, 0, 0)); outside = pig(POINT.add(4, 0, 0));
            var board = player.serverLevel().getScoreboard(); var team = board.addPlayerTeam("fire_domain_allies");
            team.setAllowFriendlyFire(false); board.addPlayerToTeam(player.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            check("level ten locked-entity chant begins", cast(SpellTarget.EntityTarget.of(enemy), 10).succeeded(), "");
            close("initial context captures level ten", SpellCaster.activeCast(player).orElseThrow().spellLevel(), 10);
            // Selection changes affect the next cast; this chant keeps its level/form and entity lock.
            SpellKnowledge.setLevel(player, ID, 1);
        });
        probe("chant-one-switch");
        once("captured cast unaffected by B", () -> {
            close("B changes the next selected form", form(), 1);
            close("active cast retains form one", SpellCaster.activeCast(player).orElseThrow().formIndex(), 0);
            close("active cast retains level ten", SpellCaster.activeCast(player).orElseThrow().spellLevel(), 10);
            enemy.teleportTo(POINT.x + 1.5, POINT.y, POINT.z);
        });
        waitFor("real first resolution", () -> resolves == 1);
        once("real field and shared cooldown", () -> {
            close("level ten pays 202 once", Mana.get(player), 798);
            check("completed field releases the caster", !SpellCaster.isCasting(player) && endings.getLast() == CastEndReason.COMPLETED, endings);
            check("starts full 500 tick cooldown", SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN) >= 499, SpellCaster.cooldown(player, ContentSpells.FIRE_DOMAIN));
            check("other form shares same cooldown", cast(null, 1).failureReason().filter(f -> f == CastFailure.ON_COOLDOWN).isPresent(), "");
            var areas = SpellDomains.views(player.serverLevel()); close("one authoritative field", areas.size(), 1);
            domain = areas.getFirst().id(); fieldStarted = now();
            var saved = areaTag(domain); var state = DomainState.load(saved.getCompound("State"));
            check("first form fixes the target point at release", view(domain).anchor().distanceTo(POINT.add(1.5, 0, 0)) < 0.01, view(domain));
            check("saved state preserves form radius target and level", state.form() == 0 && state.radius() == 3
                    && state.followingCaster() == null && saved.getCompound("Data").getInt("SpellLevel") == 10, saved);
        });
        once("moving target and caster do not drag first field", () -> {
            enemy.teleportTo(POINT.x + 6, POINT.y, POINT.z);
            player.teleportTo(HOME.x + 1, HOME.y, HOME.z);
        });
        once("fixed anchor remains unchanged", () -> {
            check("first field remains at release point", view(domain).anchor().distanceTo(POINT.add(1.5, 0, 0)) < 0.01, view(domain));
            SpellDomains.cancel(player.serverLevel(), domain); player.teleportTo(HOME.x, HOME.y, HOME.z); clearFixtures(); reset();
            enemy = pig(POINT); ally = pig(POINT.add(1, 0, 0)); outside = pig(POINT.add(4, 0, 0));
            player.serverLevel().getScoreboard().addPlayerToTeam(ally.getScoreboardName(), player.getTeam());
            enemy.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1000));
            enemy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
            enemy.setDeltaMovement(Vec3.ZERO);
            player.getAttribute(ModAttributes.get("fire_damage_multiplier")).setBaseValue(2);
            hits.clear(); domain = spawn(POINT, 0, 3, 31); fieldStarted = now();
            player.getAttribute(ModAttributes.get("fire_damage_multiplier")).setBaseValue(1);
        });
        waitFor("first form cadence field expires", () -> absent(domain));
        once("five-tick cadence and ally filtering", () -> {
            cadence("form one captured double fire output", enemy, true, 5, 7, 4 * Math.sqrt(3));
            close("form one keeps captured offense and bypasses native fire resistance", enemy.getHealth(), 1000 - 28 * Math.sqrt(3));
            close("form one protects allies", ally.getHealth(), 1000); close("form one excludes outside", outside.getHealth(), 1000);
            check("each hit uses no synthetic direct entity", hits.stream().noneMatch(Hit::hasDirectEntity), hits);
            check("fire ticks are applied", enemy.getRemainingFireTicks() > 0, enemy.getRemainingFireTicks());
            check("form one causes no displacement without knockback resistance", enemy.position().distanceTo(POINT) < 0.01,
                    enemy.position());
            check("form one adds no velocity", enemy.getDeltaMovement().lengthSqr() < 1.0E-10, enemy.getDeltaMovement());
            clearFixtures(); enemy = pig(HOME.add(1, 0, 0)); ally = pig(HOME.add(-1, 0, 0)); outside = pig(HOME.add(4, 0, 0));
            player.serverLevel().getScoreboard().addPlayerToTeam(ally.getScoreboardName(), player.getTeam());
            enemy.getAttribute(ModAttributes.get("fire_damage_resistance")).setBaseValue(0.5);
            pinnedEnemy = HOME.add(1, 0, 0);
            hits.clear(); domain = spawn(HOME, 1, 3, 11); fieldStarted = now();
        });
        waitFor("second form cadence field expires", () -> absent(domain));
        once("two-tick combined standard damage", () -> {
            cadence("form two fire", enemy, true, 2, 6, Math.sqrt(3)); cadence("form two true", enemy, false, 2, 6, 2);
            close("form two applies reduced fire plus fixed true", enemy.getHealth(), 1000 - 6 * (2 + Math.sqrt(3)));
            close("form two protects allies", ally.getHealth(), 1000); close("form two excludes outside", outside.getHealth(), 1000);
            var fireTicks = targetHits(enemy, true).stream().map(Hit::tick).toList();
            check("both components settle on the same ticks", fireTicks.equals(targetHits(enemy, false).stream().map(Hit::tick).toList()), hits);
            clearAura("expiry", player); clearAura("expiry", ally);
            enemy.setHealth(1000); hits.clear(); player.setHealth(50);
            player.getAttribute(ModAttributes.get("crit_chance")).setBaseValue(1);
            player.getAttribute(ModAttributes.get("crit_damage_multiplier")).setBaseValue(2);
            player.getAttribute(ModAttributes.get("life_steal")).setBaseValue(5);
            domain = spawn(HOME, 1, 3, 1);
        });
        once("combined hit attack scope", () -> {
            close("critical multiplier affects primary fire component once", enemy.getHealth(), 998 - 2 * Math.sqrt(3));
            close("combined attack grants life steal only once", player.getHealth(), 55);
            cadence("critical fire", enemy, true, 2, 1, 2 * Math.sqrt(3)); cadence("critical true stays fixed", enemy, false, 2, 1, 2);
            reset();
            domain = spawn(HOME, 1, 1, 160); fieldStarted = now();
            wet(player); wet(ally); wet(enemy); wet(outside);
            pushStart = HOME.add(0, 0, 1); pushed = pig(pushStart);
        });
        once("all relations lose wet inside", () -> {
            aura("caster first tick", player); aura("ally first tick", ally);
            check("caster ally and enemy all dry", !player.hasEffect(ContentEffects.WET) && !ally.hasEffect(ContentEffects.WET)
                    && !enemy.hasEffect(ContentEffects.WET), "");
            check("outside stays wet", outside.hasEffect(ContentEffects.WET), "");
            check("enemy gains no defensive aura", !enemy.hasEffect(ContentEffects.FIRE_DOMAIN_AURA), "");
            double pushedDistance = pushed.position().subtract(pushStart).horizontalDistance();
            check("second form moves an unpinned enemy outward one to two blocks", pushedDistance >= 0.99 && pushedDistance <= 2.01
                    && pushed.position().subtract(HOME).horizontalDistance() > 1.99, pushed.position());
            pushed.discard();
            player.removeEffect(ContentEffects.FIRE_DOMAIN_AURA); ally.removeEffect(ContentEffects.FIRE_DOMAIN_AURA);
            wet(player); wet(ally); wet(enemy);
        });
        once("odd tick maintenance", () -> {
            aura("caster every tick", player); aura("ally every tick", ally);
            check("dispel and new wet repaired on non-damage tick", !player.hasEffect(ContentEffects.WET)
                    && !ally.hasEffect(ContentEffects.WET) && !enemy.hasEffect(ContentEffects.WET), "");
            ally.teleportTo(HOME.x - 5, HOME.y, HOME.z);
        });
        once("leaving removes bonuses", () -> {
            clearAura("left domain", ally); aura("caster stays", player);
            ally.teleportTo(HOME.x - 1, HOME.y, HOME.z);
        });
        once("reentry and caster departure", () -> {
            aura("ally reenters", ally);
            player.teleportTo(17.5, HOME.y, HOME.z);
            // Force the destination chunk while the original fixed field stays at HOME.
            player.serverLevel().getChunk(1, 0);
        });
        once("caster crosses chunk boundary", () -> {
            check("second field stays at release point across caster movement", view(domain).anchor().distanceTo(HOME) < 0.01, view(domain));
            clearAura("caster left fixed field", player); aura("ally remains inside fixed field", ally);
            approaching = EntityType.HUSK.create(player.serverLevel()); fixtures.add(approaching);
            approaching.setNoAi(true); approaching.setNoGravity(true); approaching.moveTo(HOME.x + 5, HOME.y, HOME.z, 0, 0);
            player.serverLevel().addFreshEntity(approaching); approaching.setTarget(ally);
            approaching.getNavigation().moveTo(ally.getX(), ally.getY(), ally.getZ(), 1);
        });
        waitTicks(3);
        once("entry blocking", () -> {
            check("outside monster cannot keep target inside", approaching.getTarget() == null, approaching.getTarget());
            check("outside monster navigation stops", approaching.getNavigation().isDone(), approaching.getNavigation().getTargetPos());
            approaching.setTarget(ally);
            check("immediate reacquire of inside target is refused", approaching.getTarget() == null, approaching.getTarget());
            approaching.setTarget(null);
            check("null target remains legal", approaching.getTarget() == null, "");
            SpellDomains.cancel(player.serverLevel(), domain); clearAura("cancel", player);
            player.teleportTo(HOME.x, HOME.y, HOME.z); clearFixtures(); reset(); setForm(1);
            check("second form ignores unrelated out-of-range explicit target", cast(new SpellTarget.PositionTarget(HOME.add(0, 0, 100)), 1).succeeded(), "");
        });
        probe("chant-two");
        waitFor("second real resolution", () -> resolves == 2);
        once("second form self anchor", () -> {
            domain = SpellDomains.views(player.serverLevel()).getFirst().id();
            var state = DomainState.load(areaTag(domain).getCompound("State"));
            check("real second form fixes caster release point", state.form() == 1 && state.followingCaster() == null
                    && state.lockedTarget().equals(new SpellTarget.PositionTarget(HOME))
                    && view(domain).anchor().distanceTo(HOME) < 0.01, state);
            close("second form costs level one forty", Mana.get(player), 960);
            SpellDomains.cancel(player.serverLevel(), domain); reset();
            domain = spawn(HOME, 1, 1, 160); fieldStarted = now();
        });
        waitFor("last active tick", () -> {
            if (now() < fieldStarted + 159) return false;
            check("field alive at tick 159", !absent(domain) && view(domain).age() == 159 && view(domain).remaining() == 1, SpellDomains.views(player.serverLevel()));
            aura("tick 159", player); return true;
        });
        waitFor("exact eight second expiry", () -> {
            if (now() < fieldStarted + 160) return false;
            check("field removed exactly at tick 160", absent(domain), SpellDomains.views(player.serverLevel()));
            clearAura("eight second expiry", player); return true;
        });
        once("persisted domain and form", () -> {
            persisted = spawn(HOME, 1, 4, 600); setForm(1); reset();
            var level = player.serverLevel(); var tag = DomainSavedData.get(level).save(new CompoundTag(), level.registryAccess());
            var loaded = DomainSavedData.load(tag, level.registryAccess());
            check("domain SavedData lossless roundtrip", loaded.save(new CompoundTag(), level.registryAccess()).equals(tag), tag);
            var saved = areaTag(persisted); var state = DomainState.load(saved.getCompound("State"));
            check("domain saves fixed point radius form and spell level", state.form() == 1 && state.radius() == 3
                    && state.followingCaster() == null && state.lockedTarget().equals(new SpellTarget.PositionTarget(HOME))
                    && saved.getCompound("Data").getInt("SpellLevel") == 4, saved);
            CompoundTag legacy = tag.copy();
            for (var entry : legacy.getList("Areas", 10)) {
                CompoundTag area = (CompoundTag) entry;
                if (!area.getUUID("Id").equals(persisted)) continue;
                area.put("State", new DomainState(1, 3, view(persisted).remaining(), player.getUUID(), SpellTarget.NONE).save());
            }
            var migrated = DomainSavedData.load(legacy, level.registryAccess());
            check("legacy following state marks paused save dirty", migrated.isDirty(), legacy);
            var migratedTag = migrated.save(new CompoundTag(), level.registryAccess());
            var migratedArea = migratedTag.getList("Areas", 10).stream().map(entry -> (CompoundTag) entry)
                    .filter(area -> area.getUUID("Id").equals(persisted)).findFirst().orElseThrow();
            var migratedState = DomainState.load(migratedArea.getCompound("State"));
            check("legacy second form freezes saved center", migratedState.followingCaster() == null
                    && migratedState.lockedTarget().equals(new SpellTarget.PositionTarget(HOME))
                    && migratedArea.getDouble("X") == HOME.x && migratedArea.getDouble("Y") == HOME.y
                    && migratedArea.getDouble("Z") == HOME.z, migratedArea);
            check("domain saves offensive snapshot and origin", saved.getCompound("Data").contains("Offense")
                    && saved.getCompound("Origin").getUUID("Caster").equals(player.getUUID()), saved);
            var casterTag = SpellCasterData.SERIALIZER.write(player.getData(SpellAttachments.CASTER), level.registryAccess());
            var casterCopy = SpellCasterData.SERIALIZER.read(player, casterTag, level.registryAccess());
            check("selected form serializes independently of slots", casterTag.getCompound("spell_forms").getInt(ID.toString()) == 1
                    && SpellCasterData.SERIALIZER.write(casterCopy, level.registryAccess()).equals(casterTag), casterTag);
            previousServer = System.identityHashCode(player.server); savedRemaining = view(persisted).remaining();
            player.server.saveEverything(false, true, true);
        });
        probe("reopen");
        once("real world reopen", () -> {
            check("reopen created new integrated server", previousServer != System.identityHashCode(player.server), previousServer);
            var v = view(persisted);
            check("reopen preserves UUID and active remaining ticks", v.remaining() > 350 && v.remaining() < savedRemaining
                    && v.age() + v.remaining() == 600, v);
            close("reopen preserves selected form", form(), 1); aura("reloaded fixed field", player);
            check("study conditions survive reopen", SpellStudy.canLearn(player, ID), "");
            SpellDomains.cancel(player.serverLevel(), persisted); reset(); setForm(0);
            player.teleportTo(HOME.x, HOME.y, HOME.z); player.setYRot(0); player.setXRot(18);
        });
        waitTicks(12);
        probe("resources");
        once("visual first form", () -> { domain = spawn(POINT, 0, 1, 160); fieldStarted = now(); });
        probe("form-one-scale-2"); probe("form-one-scale-3"); probe("form-one-scale-4");
        once("visual second form", () -> { SpellDomains.cancel(player.serverLevel(), domain); setForm(1); domain = spawn(HOME, 1, 1, 160); });
        probe("form-two-scale-2"); probe("form-two-scale-3"); probe("form-two-scale-4");
        once("remove visual field", () -> SpellDomains.cancel(player.serverLevel(), domain));
        waitTicks(20);
        probe("cleared");
        once("complete", () -> {});
    }

    private void learning() {
        var entry = SpellStudy.server().entry(ID).orElseThrow();
        check("sea of fire page and fireball parent", entry.page().equals(FireDomainResourceIds.STUDY_PAGE)
                && entry.parents().equals(List.of(ContentSpells.FIREBALL.getId())), entry);
        check("fresh study locked", !SpellStudy.canLearn(player, ID), "");
        var advancement = player.server.getAdvancements().get(FireDomainResourceIds.STUDY_REQUIREMENT);
        check("effect and kill advancement criteria are both required", advancement != null && advancement.value().criteria().size() == 2
                && advancement.value().requirements().requirements().size() == 2, advancement);
        SpellKnowledge.learn(player, ContentSpells.FIREBALL.getId(), SpellKnowledge.LearnSource.API);
        check("fireball alone insufficient", !SpellStudy.canLearn(player, ID), "");
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 100));
        check("fire resistance actual effects_changed criterion", player.getAdvancements().getOrStartProgress(advancement)
                .getCriterion(FireDomainResourceIds.CRITERION_FIRE_RESISTANCE).isDone(), "");
        player.removeEffect(MobEffects.FIRE_RESISTANCE);
        check("fire resistance history retained after effect removed", player.getAdvancements().getOrStartProgress(advancement)
                .getCriterion(FireDomainResourceIds.CRITERION_FIRE_RESISTANCE).isDone(), "");
        check("two conditions insufficient", !SpellStudy.canLearn(player, ID), "");
        var blaze = EntityType.BLAZE.create(player.serverLevel()); blaze.setNoAi(true);
        blaze.moveTo(3.5, -60, 0.5, 0, 0); player.serverLevel().addFreshEntity(blaze);
        blaze.hurt(player.damageSources().playerAttack(player), 1000);
        check("real player kill advances blaze criterion", !blaze.isAlive() && player.getAdvancements().getOrStartProgress(advancement)
                .getCriterion(FireDomainResourceIds.CRITERION_BLAZE_KILL).isDone(), blaze);
        blaze.discard(); check("three real conditions unlock study", SpellStudy.canLearn(player, ID), "");
        for (String criterion : List.of(FireDomainResourceIds.CRITERION_FIRE_RESISTANCE, FireDomainResourceIds.CRITERION_BLAZE_KILL)) {
            player.getAdvancements().revoke(advancement, criterion);
            check("missing " + criterion + " blocks study", !SpellStudy.canLearn(player, ID), "");
            player.getAdvancements().award(advancement, criterion);
        }
        SpellKnowledge.forget(player, ContentSpells.FIREBALL.getId());
        check("missing learned fireball parent blocks completed advancement", !SpellStudy.canLearn(player, ID), "");
        SpellKnowledge.learn(player, ContentSpells.FIREBALL.getId(), SpellKnowledge.LearnSource.API);
        check("existing learned parent needs no historical learn trigger", SpellStudy.canLearn(player, ID), "");
    }

    private CastResult cast(SpellTarget target, int level) {
        formAtStart = form(); return SpellCaster.cast(player, ContentSpells.FIRE_DOMAIN, CastSource.API, target, level);
    }

    private UUID spawn(Vec3 anchor, int form, int tier, int duration) {
        CompoundTag data = new CompoundTag(); data.putInt("SpellLevel", tier); data.putInt("Form", form);
        data.put("Offense", OffensiveSnapshot.capture(player).save());
        return SpellDomains.spawn(player.serverLevel(), ContentDomains.FIRE_DOMAIN, anchor, FireDomainSpell.VOLUME,
                duration, SpellRelations.DamageOrigin.capture(player), data,
                new DomainVisual(FireDomainResourceIds.DOMAIN_TEXTURE, 0xC0E7471D, 135, true),
                new DomainState(form, 3, duration, null, new SpellTarget.PositionTarget(anchor)));
    }

    private boolean absent(UUID id) { return SpellDomains.views(player.serverLevel()).stream().noneMatch(v -> v.id().equals(id)); }
    private SpellDomains.View view(UUID id) { return SpellDomains.views(player.serverLevel()).stream().filter(v -> v.id().equals(id)).findFirst().orElseThrow(); }
    private CompoundTag areaTag(UUID id) {
        return DomainSavedData.get(player.serverLevel()).save(new CompoundTag(), player.registryAccess()).getList("Areas", 10)
                .stream().map(t -> (CompoundTag)t).filter(t -> t.getUUID("Id").equals(id)).findFirst().orElseThrow();
    }

    private Pig pig(Vec3 position) {
        var pig = EntityType.PIG.create(player.serverLevel()); fixtures.add(pig);
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); pig.setHealth(1000);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.setNoAi(true); pig.setNoGravity(true); pig.moveTo(position.x, position.y, position.z, 0, 0);
        player.serverLevel().addFreshEntity(pig); return pig;
    }
    private void clearFixtures() { pinnedEnemy = null; fixtures.forEach(Entity::discard); fixtures.clear(); }
    private void reset() {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); Mana.set(player, 1000);
        player.setHealth(100); player.setAbsorptionAmount(0); player.invulnerableTime = 0;
        player.getAttribute(ModAttributes.get("crit_chance")).setBaseValue(0);
        player.getAttribute(ModAttributes.get("life_steal")).setBaseValue(0);
    }
    private static void wet(LivingEntity entity) { entity.addEffect(new MobEffectInstance(ContentEffects.WET, 1000)); }
    private void aura(String label, LivingEntity entity) {
        check(label + " has maintained aura", entity.hasEffect(ContentEffects.FIRE_DOMAIN_AURA), entity.getEffect(ContentEffects.FIRE_DOMAIN_AURA));
        close(label + " water resistance", entity.getAttributeValue(ModAttributes.get("water_damage_resistance")), 0.5);
        close(label + " fire resistance", entity.getAttributeValue(ModAttributes.get("fire_damage_resistance")), 0.25);
    }
    private void clearAura(String label, LivingEntity entity) {
        check(label + " has no aura", !entity.hasEffect(ContentEffects.FIRE_DOMAIN_AURA), entity.getEffect(ContentEffects.FIRE_DOMAIN_AURA));
        close(label + " water resistance restored", entity.getAttributeValue(ModAttributes.get("water_damage_resistance")), 0);
        close(label + " fire resistance restored", entity.getAttributeValue(ModAttributes.get("fire_damage_resistance")), 0);
    }
    private List<Hit> targetHits(LivingEntity target, boolean fire) { return hits.stream().filter(h -> h.target().equals(target.getUUID()) && h.fire() == fire).toList(); }
    private void cadence(String label, LivingEntity target, boolean fire, int interval, int count, double amount) {
        var records = targetHits(target, fire); close(label + " hit count", records.size(), count);
        check(label + " all ordinary hurt results have expected amount", records.stream().allMatch(h -> Math.abs(h.amount() - amount) < 0.001), records);
        check(label + " exact repeat interval", records.size() == count && java.util.stream.IntStream.range(1, records.size())
                .allMatch(i -> records.get(i).tick() - records.get(i - 1).tick() == interval), records);
    }

    // Test-only reflection avoids adding public mutation API or a split-package smoke module to production code.
    private int form() {
        try { var method = SpellCasterData.class.getDeclaredMethod("formIndex", ResourceLocation.class); method.setAccessible(true);
            return (int)method.invoke(player.getData(SpellAttachments.CASTER), ID);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }
    private void setForm(int value) {
        try {
            var data = player.getData(SpellAttachments.CASTER);
            var setter = SpellCasterData.class.getDeclaredMethod("setFormIndex", ResourceLocation.class, int.class); setter.setAccessible(true); setter.invoke(data, ID, value);
            var debounce = SpellCasterData.class.getDeclaredField("nextFormSwitch"); debounce.setAccessible(true); debounce.setLong(data, 0);
            var send = SpellNetwork.class.getDeclaredMethod("sendState", ServerPlayer.class); send.setAccessible(true); send.invoke(null, player);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst(); if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; if (index == steps.size()) done = true; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error); LogUtils.getLogger().error("Fire domain smoke server", error); done = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (reopening && !reopenRequested && mc.getSingleplayerServer() == null && mc.getOverlay() == null) {
                reopenRequested = true; mc.createWorldOpenFlows().openWorld(world, () -> { check("world reopen callback", false, "Open failed"); done = true; }); return;
            }
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true; originalGuiScale = mc.options.guiScale().get();
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.particles().set(ParticleStatus.ALL); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.NORMAL, false, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(101L, false, false), a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true; if (reopening) reopening = false;
            if (probe != null) clientProbe(mc);
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error); LogUtils.getLogger().error("Fire domain smoke client", error); finish(mc);
        }
    }

    private void clientProbe(Minecraft mc) throws Exception {
        if (probe.equals("reopen")) {
            connected = false; reopening = true; probe = null; probeTicks = 0;
            mc.level.disconnect(); mc.disconnect(); mc.setScreen(new TitleScreen()); return;
        }
        if (probeTicks == 0) {
            emittedBaseline = FireDomainEffects.emittedCount(); createdBaseline = FireDomainParticles.createdCount();
            SpellClientConfig.setShowDefaultIndicators(probe.startsWith("preview") || probe.startsWith("chant"));
            mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON);
            if (probe.contains("scale-")) { mc.options.guiScale().set(Integer.parseInt(probe.substring(probe.length() - 1))); mc.resizeDisplay(); }
            switch (probe) {
                case "zero-request" -> SpellNetwork.requestFormCycle(0);
                case "positive-request" -> SpellNetwork.requestFormCycle(Integer.MAX_VALUE);
                case "b-burst" -> {
                    // Same public KeyMapping path used by the bound B key, followed by a same-tick packet burst.
                    KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_B));
                    SpellNetwork.requestFormCycle(Integer.MAX_VALUE); SpellNetwork.requestFormCycle(Integer.MIN_VALUE);
                }
                case "chant-one-switch" -> KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(org.lwjgl.glfw.GLFW.GLFW_KEY_B));
            }
        }
        mc.player.setYRot(0); mc.player.setXRot(probe.startsWith("form-two") ? 33 : 18);
        if (++probeTicks < 8) return;
        if (probe.startsWith("preview")) {
            int expected = probe.endsWith("two") ? 1 : 0;
            close(probe + " synchronized selected form", ClientSpellState.currentForm(ContentSpells.FIRE_DOMAIN.get()), expected);
            var preview = SpellPreviewClient.current(); check(probe + " has local preview", preview.isPresent(), preview);
            if (preview.isPresent()) {
                close(probe + " exposes selected form", reflectedForm(preview.get()), expected);
                check(probe + " correct target", expected == 1 ? preview.get().target().kind() == SpellTarget.Kind.SELF
                        : preview.get().target().kind() == SpellTarget.Kind.POSITION || preview.get().target().kind() == SpellTarget.Kind.ENTITY, preview.get());
            }
        } else if (probe.startsWith("chant")) {
            int expected = probe.equals("chant-two") ? 1 : 0;
            var marker = ClientSpellState.marker(mc.player);
            check(probe + " real network chant marker", marker.isPresent(), marker);
            if (marker.isPresent()) close(probe + " marker keeps cast form", reflectedForm(marker.get()), expected);
        } else if (probe.equals("resources")) resources(mc);
        else if (probe.startsWith("form-")) {
            int expected = probe.startsWith("form-two") ? 1 : 0;
            close(probe + " uses requested GUI scale", mc.getWindow().getGuiScale(),
                    Integer.parseInt(probe.substring(probe.length() - 1)));
            close(probe + " synchronized HUD form", ClientSpellState.currentForm(ContentSpells.FIRE_DOMAIN.get()), expected);
            check(probe + " receives domain snapshot", SpellDomainRenderer.views().stream().anyMatch(v ->
                    v.snapshot().visual().texture().equals(FireDomainResourceIds.DOMAIN_TEXTURE) && v.snapshot().state().form() == expected), SpellDomainRenderer.views());
            if (expected == 1) for (var view : SpellDomainRenderer.views()) {
                if (!view.snapshot().visual().texture().equals(FireDomainResourceIds.DOMAIN_TEXTURE)) continue;
                check(probe + " geometry and particles use fixed snapshot center", view.snapshot().state().followingCaster() == null
                        && SpellDomainRenderer.renderAnchor(view.snapshot(), 1).distanceTo(view.snapshot().anchor()) < 0.01,
                        SpellDomainRenderer.renderAnchor(view.snapshot(), 1));
            }
            check(probe + " renders domain", SpellDomainRenderer.renderedCount() > 0, SpellDomainRenderer.renderedCount());
            check(probe + " emits and constructs custom particles", FireDomainEffects.emittedCount() > emittedBaseline
                    && FireDomainParticles.createdCount() > createdBaseline, FireDomainEffects.emittedCount() + "/" + FireDomainParticles.createdCount());
            var selected = (ResourceLocation)SpellIcons.class.getMethod("currentFormTexture", Spell.class).invoke(null, ContentSpells.FIRE_DOMAIN.get());
            check(probe + " form icon resolves", selected.equals(expected == 0 ? FireDomainResourceIds.ICON_FORM_ONE : FireDomainResourceIds.ICON_FORM_TWO)
                    && mc.getResourceManager().getResource(selected).isPresent(), selected);
        } else if (probe.equals("cleared")) {
            check("ended fields removed from client", SpellDomainRenderer.activeCount() == 0, SpellDomainRenderer.activeCount());
            check("ended ambience releases loops", SpellDomainAmbience.playingCount(true) == 0 && SpellDomainAmbience.playingCount(false) == 0, "");
        }
        if (probe.startsWith("preview") || probe.startsWith("chant") || probe.startsWith("form-")) {
            String name = "fire-domain-" + probe + ".png";
            try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) { image.writeToFile(mc.gameDirectory.toPath().resolve(name)); }
            screenshots.add(name); check("saved " + name, Files.isRegularFile(mc.gameDirectory.toPath().resolve(name)), "");
        }
        probe = null; probeTicks = 0;
    }

    private int reflectedForm(Object record) throws Exception { return (int)record.getClass().getMethod("formIndex").invoke(record); }
    private void resources(Minecraft mc) throws Exception {
        var auraIcon = ResourceLocation.parse("cube_magic_content:fire_domain_aura");
        check("aura status icon resource exists", mc.getResourceManager().getResource(
                auraIcon.withPath(p -> "textures/mob_effect/" + p + ".png")).isPresent(), auraIcon);
        check("aura atlas sprite replaces missing texture", mc.getMobEffectTextures().get(ContentEffects.FIRE_DOMAIN_AURA)
                .contents().name().equals(auraIcon), mc.getMobEffectTextures().get(ContentEffects.FIRE_DOMAIN_AURA).contents().name());
        for (var texture : List.of(FireDomainResourceIds.ICON_FORM_ONE, FireDomainResourceIds.ICON_FORM_TWO, FireDomainResourceIds.DOMAIN_TEXTURE))
            check("texture " + texture, mc.getResourceManager().getResource(texture).isPresent(), texture);
        check("static spell icon remains authored default", SpellIcons.texture(ContentSpells.FIRE_DOMAIN.get())
                .equals(ResourceLocation.parse("cube_magic_content:textures/gui/spell/fire_domain.png")), SpellIcons.texture(ContentSpells.FIRE_DOMAIN.get()));
        for (var particle : List.of(FireDomainResourceIds.PARTICLE_LAVA, FireDomainResourceIds.PARTICLE_RED_RUNE,
                FireDomainResourceIds.PARTICLE_ORANGE_RUNE, FireDomainResourceIds.PARTICLE_BOUNDARY_SMOKE))
            check("particle definition " + particle, mc.getResourceManager().getResource(particle.withPath(p -> "particles/" + p + ".json")).isPresent(), particle);
        for (var sound : List.of(FireDomainResourceIds.SOUND_CHANT, FireDomainResourceIds.SOUND_FORM_ONE, FireDomainResourceIds.SOUND_FORM_TWO))
            check("registered sound resolves " + sound, mc.getSoundManager().getSoundEvent(sound) != null, sound);
        for (String name : List.of("chant", "form_one", "form_two")) check("ogg " + name, mc.getResourceManager()
                .getResource(ResourceLocation.parse("cube_magic_content:sounds/spell/fire_domain_" + name + ".ogg")).isPresent(), name);
        String description = SpellText.description(ContentSpells.FIRE_DOMAIN.get(), SpellText.Values.REGISTERED, mc.player).orElseThrow().getString();
        check("description substitutes formulas", !description.contains("%s") && !description.contains("{0}")
                && ContentSpells.FIRE_DOMAIN.get().descriptionValues().size() == 3, description);
        for (String language : List.of("en_us", "zh_cn")) {
            var path = ResourceLocation.parse("cube_magic_content:lang/" + language + ".json");
            try (var reader = mc.getResourceManager().openAsReader(path)) {
                String template = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject()
                        .get("spell.cube_magic_content.fire_domain.desc").getAsString();
                close(language + " description exposes all three damage formulas", template.split("%s", -1).length - 1, 3);
            }
        }
        var payload = new SpellNetwork.StatePayload(List.of(), Optional.empty(), List.of(), List.of(new SpellNetwork.FormView(ID, 1)));
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess());
        try { SpellNetwork.StatePayload.CODEC.encode(buffer, payload); check("form state network codec roundtrip", SpellNetwork.StatePayload.CODEC.decode(buffer).equals(payload), payload); }
        finally { buffer.release(); }
        var marker = new SpellNetwork.MarkerPayload(mc.player.getId(), 123, ID, 8, 1, 30,
                SpellTarget.SELF, Optional.of(HOME), 17, 1);
        buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess());
        try { SpellNetwork.MarkerPayload.CODEC.encode(buffer, marker);
            check("chant marker form network codec roundtrip", SpellNetwork.MarkerPayload.CODEC.decode(buffer).equals(marker), marker);
        } finally { buffer.release(); }
        var flash = new SpellNetwork.IndicatorFlashPayload(mc.player.getId(), ID, HOME.x, HOME.y, HOME.z, 17,
                Optional.of(HOME), SpellTarget.SELF, 1);
        buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess());
        try { SpellNetwork.IndicatorFlashPayload.CODEC.encode(buffer, flash);
            check("flash form network codec roundtrip", SpellNetwork.IndicatorFlashPayload.CODEC.decode(buffer).equals(flash), flash);
        } finally { buffer.release(); }
        close("legacy marker constructor defaults to form zero", new SpellNetwork.MarkerPayload(1, 1, ID, 0, 1, 30, SpellTarget.SELF).formIndex(), 0);
        close("legacy flash constructor defaults to form zero", new SpellNetwork.IndicatorFlashPayload(1, ID, 0, 0, 0, 0).formIndex(), 0);
        close("B is the default cycle key", SpellKeys.CYCLE_FORM.getDefaultKey().getValue(), org.lwjgl.glfw.GLFW.GLFW_KEY_B);
    }

    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.001, actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("FireDomain {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }
    private void finish(Minecraft mc) {
        finished = true; mc.options.guiScale().set(originalGuiScale); SpellClientConfig.setShowDefaultIndicators(false);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && index == steps.size() && !checks.isEmpty()
                && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("stepsCompleted", index); report.put("stepsTotal", steps.size());
        report.put("scope", VISUAL_ONLY ? "resources and GUI only" : "fire domain gameplay and resources");
        report.put("checks", checks); report.put("screenshots", screenshots);
        report.put("notCovered", List.of("dedicated-server integration", "unrelated spells", "cross-process restart", "manual listening assessment"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve(
                VISUAL_ONLY ? "fire-domain-visual-report.json" : "fire-domain-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Fire domain smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
