package com.xxttcrystal.cube_magic_content.smoke;

import com.xxttcrystal.cube_magic_content.spell.EarthRiftSpell;
import com.xxttcrystal.cube_magic_content.spell.EarthquakeSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.GroundRipple;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.GroundRippleRenderer;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.GroundFracture;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.effect.ExtremeSlowness;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellDomainRenderer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.level.block.Blocks;
import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.entity.FireballShot;
import com.xxttcrystal.cube_magic_content.entity.MagicMissile;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.ThunderRushFistsSpell;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastFailure;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastSource;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCaster;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.SpellProjectile;
import com.xxttcrystal.cube_tale_magic_lib.client.animation.ClientAnimations;
import com.xxttcrystal.cube_tale_magic_lib.client.codex.SpellCodexScreen;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellEffectRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.registry.Spells;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellPipeline;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Integrated-client check of the first content spells: registration and properties, starter / study learning,
 * real projectile flights hitting a dummy, damage values, ignition, the spell invulnerability rule, cast-phase
 * sounds, the cast animation, block hits without fire, flight range, codex text in its three views and screenshots
 * of projectiles, animation and codex. Report: {@code runs/content-smoke/content-smoke-report.json}.
 */
public final class ContentSmokeClient {
    private static final ResourceLocation MAGIC_DAMAGE = ResourceLocation.fromNamespaceAndPath("cube_tale_magic_lib", "magic");
    private static final ResourceLocation FIRE_DAMAGE = ResourceLocation.fromNamespaceAndPath("cube_tale_magic_lib", "fire");
    private static final ResourceLocation LIGHTNING_DAMAGE = ResourceLocation.fromNamespaceAndPath("cube_tale_magic_lib", "lightning");
    private static final ResourceLocation FISTS = ResourceLocation.parse("cube_magic_content:thunder_rush_fists");
    private static final Vec3 DUMMY = new Vec3(0.5, -60, 6.5);

    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private final String worldName = "content-smoke-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private final List<Step> steps = new ArrayList<>();
    private final List<Hit> hits = new CopyOnWriteArrayList<>();
    private final List<String> sounds = new CopyOnWriteArrayList<>();
    private final List<Spawn> spawns = new CopyOnWriteArrayList<>();
    private boolean requested, languageSet;
    private volatile boolean connected, finished, serverDone;
    private volatile float aimYaw, aimPitch;
    private int stepIndex, stepTicks;
    private ServerPlayer player;
    private Pig dummy;
    private volatile String clientProbe;
    private int probeTicks;
    private double manaBefore;
    private Pig sidePig, farPig;
    private long lastPunchTick;

    private record Step(String name, BooleanSupplier body) {}

    private record Hit(ResourceLocation type, boolean elementBranch, float amount, int invulnerableAfter) {}

    private record Spawn(String kind, Vec3 pos, Vec3 velocity) {}

    public ContentSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (dummy != null && event.getEntity() == dummy && !event.getEntity().level().isClientSide)
                event.getSource().typeHolder().unwrapKey().ifPresent(key -> hits.add(new Hit(key.location(),
                        DamageClassification.isInBranch(event.getSource(), DamageBranches.ELEMENT.getKey()),
                        event.getNewDamage(), event.getEntity().invulnerableTime)));
        });
        NeoForge.EVENT_BUS.addListener((PlayLevelSoundEvent.AtPosition event) -> {
            if (!event.getLevel().isClientSide && event.getSound() != null)
                sounds.add(event.getSound().value().getLocation().toString());
        });
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (event.getLevel().isClientSide || !(event.getEntity() instanceof SpellProjectile shot)) return;
            spawns.add(new Spawn(shot instanceof FireballShot ? "fireball" : shot instanceof MagicMissile ? "missile" : "other",
                    shot.position(), shot.getDeltaMovement()));
        });
        buildSteps();
    }

    private void step(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }

    private void once(String name, Runnable body) { step(name, () -> { body.run(); return true; }); }

    private void waitTicks(int ticks) { step("wait " + ticks, () -> stepTicks >= ticks); }

    private void probe(String name) {
        step("probe " + name, () -> {
            if (stepTicks == 0) clientProbe = name;
            return clientProbe == null;
        });
    }

    private Holder<Spell> missile() { return ContentSpells.MAGIC_MISSILE; }

    private Holder<Spell> fireball() { return ContentSpells.FIREBALL; }

    // ------------------------------------------------------------------ steps

    private volatile long fractureStart;
    private boolean openingShot, pulseShot, recoveredShot;
    private double baselineFov;
    private Pig occupant, entrant;
    private final List<Float> riftEarthHits = new ArrayList<>(), riftPhysicalHits = new ArrayList<>();

    private Pig riftTarget(double x, double height, double z) {
        var target = EntityType.PIG.create(player.serverLevel());
        target.setNoAi(true); target.setNoGravity(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
        target.setHealth(100); target.moveTo(x, height, z, 0, 0);
        player.serverLevel().addFreshEntity(target); return target;
    }

    private static final Vec3 RIFT_EXISTING_MOTION = new Vec3(0.18, 0.075, -0.12);

    private volatile int quakeAge = -1;
    private boolean shakeSeen, sideShot, topShot, offShot;
    private Pig immune, ally, bridge;
    private BlockPos lockedBlock;
    private void earthquakeSteps() {
        var spell = ContentSpells.EARTHQUAKE;
        com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions.registerControlImmunity(entity -> entity == immune);
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() != occupant) return;
            if (event.getSource().is(com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes.TRUE)) riftEarthHits.add(event.getNewDamage());
            if (event.getSource().is(com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes.PHYSICAL)) riftPhysicalHits.add(event.getNewDamage());
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
                (net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) -> {
                    if (quakeAge == 9 && occupant != null && event.getLevel() == occupant.level())
                        occupant.setDeltaMovement(0.18, occupant.getDeltaMovement().y, -0.12);
                });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,
                (net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) -> {
                    if (hostileStart == 0 || hostileMotionChecked || player == null || event.getLevel() != player.level()) return;
                    if (SpellDomains.views(player.serverLevel()).stream().noneMatch(view -> view.age() == 10)) return;
                    hostileMotionChecked = true;
                    close("hostile player launch at pulse settlement",player.getDeltaMovement().y,0.20,1e-5);
                    close("hostile player horizontal momentum reset",player.getDeltaMovement().horizontalDistance(),0,1e-5);
                });
        once("fixtures and study", () -> {
            var level = player.serverLevel();
            for (int blockX = -13; blockX <= 13; blockX++) for (int blockZ = -7; blockZ <= 19; blockZ++)
                level.setBlockAndUpdate(new BlockPos(blockX, -61, blockZ), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(3,-60,6), Blocks.ANDESITE.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(5,-58,6), Blocks.OAK_PLANKS.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(6,-62,6), Blocks.AIR.defaultBlockState());
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dz != 0)
                for (int dy = -63; dy <= -61; dy++) level.setBlockAndUpdate(new BlockPos(-5+dx,dy,6+dz), Blocks.AIR.defaultBlockState());
            var ground = GroundRipple.trace(level, new Vec3(0.5,-60,6.5),12,10);
            check("step connected", ground.columnAt(3.5,6.5).stream().anyMatch(cell -> cell.top() == -59), "");
            check("bridge and basement excluded", ground.columnAt(5.5,6.5).stream().allMatch(cell -> cell.top() == -60)
                    && ground.columnAt(6.5,6.5).stream().allMatch(cell -> cell.top() == -60), "");
            check("cannot cross gap to island", ground.columnAt(-4.5,6.5).isEmpty(), "");
            check("geometry survives serialization", GroundRipple.load(ground.save()).cells().equals(ground.cells()), ground.cells().size());
            player.teleportTo(0.5,-60,0.5); player.setOnGround(true); aim(0,15);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(160);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0); Mana.set(player,160);
            var props = spell.get().properties();
            check("A earth single level, 40 tick chant and 720 tick cooldown", props.rarity()==SpellRarity.A && props.maxLevel()==1
                    && props.chantTicks()==40 && props.cooldownTicks()==720 && ElementTypes.EARTH.getKey().equals(props.primaryElement()), props);
            close("cost",props.manaCost(),120,0);
            close("default root scaled physical",EarthquakeSpell.PHYSICAL.evaluate(SpellFormula.Env.registered(spell.get(),1)),0.5,1e-6);
            player.getAttribute(ModAttributes.get("earth_power")).setBaseValue(100);
            close("high earth power grows by square root",EarthquakeSpell.PHYSICAL.evaluate(SpellFormula.Env.of(player,spell.get(),1)),1.625,1e-6);
            player.getAttribute(ModAttributes.get("earth_power")).setBaseValue(1);
            player.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
        });
        waitTicks(6);
        once("learning and invalid aim", () -> {
            check("diamond alone insufficient", !SpellStudy.canLearn(player,spell.getId()), "");
            SpellKnowledge.learn(player,ContentSpells.EARTH_RIFT.getId(),SpellKnowledge.LearnSource.API);
            check("parent plus diamond unlock", SpellStudy.canLearn(player,spell.getId()), "");
            aim(0,-70); check("aim at sky rejected", !SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
            aim(0,15); player.setOnGround(false); check("airborne cast rejected", !SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
            player.setOnGround(true); check("begin interruptible chant", SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
            player.teleportTo(0.5,-56,0.5); player.setOnGround(false);
        });
        waitTicks(5);
        once("lost ground", () -> {
            check("leaving ground cancels free", !SpellCaster.isCasting(player) && Mana.get(player)==160 && SpellCaster.cooldown(player,spell)==0, "");
            player.teleportTo(0.5,-60,0.5); player.setOnGround(true); aim(0,15);
        });
        waitTicks(5);
        once("damage interruption", () -> {
            check("chant before hurt",SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
            player.hurt(player.damageSources().generic(),1);
        });
        waitTicks(4);
        once("remove locked surface", () -> {
            check("hurt cancels free", !SpellCaster.isCasting(player) && Mana.get(player)==160 && SpellCaster.cooldown(player,spell)==0, "");
            aim(0,15); var spec = spell.get().targetRule().targeting();
            var point = com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetSelector.acquire(player,spec).position(player.level()).orElseThrow();
            lockedBlock = BlockPos.containing(point.add(0,-0.025,0));
            check("chant before target removed",SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
            player.serverLevel().setBlockAndUpdate(lockedBlock,Blocks.AIR.defaultBlockState());
        });
        waitTicks(4);
        once("release setup", () -> {
            check("target loss cancels free", !SpellCaster.isCasting(player) && Mana.get(player)==160 && SpellCaster.cooldown(player,spell)==0, "");
            player.serverLevel().setBlockAndUpdate(lockedBlock, Blocks.STONE.defaultBlockState());
            occupant = riftTarget(0.5,-60,6.5); immune = riftTarget(2.5,-60,6.5); ally = riftTarget(-2.5,-60,6.5);
            bridge = riftTarget(5.5,-57,6.5); entrant = riftTarget(18.5,-60,6.5);
            for (var pig : List.of(occupant,immune,ally,bridge,entrant)) {
                pig.setNoGravity(false); pig.setNoAi(false); pig.removeAllGoals(goal -> true);
            }
            var board = player.getScoreboard(); var team = board.addPlayerTeam("quake-allies");
            board.addPlayerToTeam(player.getScoreboardName(),team); board.addPlayerToTeam(ally.getScoreboardName(),team);
            aim(0,15); check("real ground cast",SpellCaster.cast(player,spell,CastSource.API).succeeded(), "");
        });
        step("active quake", () -> {
            var level = player.serverLevel(); var views = SpellDomains.views(level);
            if (views.isEmpty() && quakeAge < 0) { if(stepTicks>49) throw new AssertionError("missing earthquake"); return false; }
            if (views.isEmpty()) { quakeAge = 200; return true; }
            var view = views.getFirst(); int age = view.age(); quakeAge = age;
            if (age == 0) {
                close("release spends 120",Mana.get(player),40,0); close("release starts cooldown",SpellCaster.cooldown(player,spell),720,1);
                close("no instant hit",occupant.getHealth(),100,0);
                check("ground snapshot on field", view.visual().ripple()!=null, "");
            }
            if (age == 9) close("no hit on tick nine",occupant.getHealth(),100,0);
            if (age == 10) {
                close("first half-second mixed hit",occupant.getHealth(),99.25,0.001);
                var velocity = occupant.getDeltaMovement(); close("reset horizontal speed",Math.hypot(velocity.x,velocity.z),0,1e-5);
                close("slight vertical launch",velocity.y,0.20,1e-5);
                check("slowness II 30 ticks",occupant.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN)!=null
                        && occupant.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN).getAmplifier()==1
                        && occupant.getEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN).getDuration()==30, "");
                check("immune remains on ground without slow",immune.getDeltaMovement().y<=0 && !immune.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), immune.getDeltaMovement());
            }
            if (age == 18) entrant.teleportTo(1.5,-60,9.5);
            if (age == 20) close("late entry hit on next pulse",entrant.getHealth(),99.25,0.001);
            if (age == 28) { entrant.teleportTo(1.5,-57,9.5); entrant.setOnGround(false); }
            if (age == 30) close("jump evades one pulse",entrant.getHealth(),99.25,0.001);
            if (age == 48) { player.teleportTo(0.5,-60,-5.5); aim(0,4); }
            if (age == 78) { player.setNoGravity(true); player.getAbilities().mayfly=true; player.getAbilities().flying=true; player.onUpdateAbilities();
                player.teleportTo(0.5,-42,6.5); aim(0,90); }
            if (age == 113) { player.getAbilities().flying=false; player.onUpdateAbilities(); player.setNoGravity(false);
                player.teleportTo(0.5,-60,0.5); aim(0,15); }
            if (age == 145 && !view.paused() && !quakePauseTested) {
                var manager = com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainSavedData.get(level);
                var copy = com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainSavedData.load(manager.save(new net.minecraft.nbt.CompoundTag(),level.registryAccess()),level.registryAccess());
                var saved = copy.views().getFirst(); check("saved age and surfaces match",saved.age()==145 && saved.remaining()==55 && saved.visual().ripple().cells().equals(view.visual().ripple().cells()), "");
                manager.chunkUnloaded(level,new net.minecraft.world.level.ChunkPos(BlockPos.containing(view.anchor()))); quakePauseTested=true;
            }
            if (view.paused() && ++quakePausedTicks==13) {
                check("pause freezes pulses",view.age()==145 && view.remaining()==55 && riftPhysicalHits.size()==14, "");
                com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainSavedData.get(level).chunkLoaded(new net.minecraft.world.level.ChunkPos(BlockPos.containing(view.anchor())));
            }
            return false;
        });
        waitTicks(8);
        once("earthquake results", () -> {
            close("20 physical components",riftPhysicalHits.size(),20,0); close("20 true components",riftEarthHits.size(),20,0);
            check("individual component amounts",riftPhysicalHits.stream().allMatch(amount->Math.abs(amount-0.5)<0.001)
                    && riftEarthHits.stream().allMatch(amount->Math.abs(amount-0.25)<0.001),riftEarthHits);
            close("full exposure total",occupant.getHealth(),85,0.001); close("immune still takes damage",immune.getHealth(),85,0.001);
            close("bridge untouched",bridge.getHealth(),100,0); close("ally untouched",ally.getHealth(),100,0);
            check("caster and ally never slowed",!player.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN) && !ally.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "");
            check("terrain unchanged",player.serverLevel().getBlockState(lockedBlock).is(Blocks.STONE) && player.serverLevel().getBlockState(new BlockPos(5,-58,6)).is(Blocks.OAK_PLANKS), "");
            check("client got shake and four camera views",shakeSeen && openingShot && sideShot && topShot && offShot, "");
        });
        once("hostile player pulse", () -> {
            var level = player.serverLevel();
            player.teleportTo(0.5,-60,0.5); player.setOnGround(true); aim(0,15);
            var surface = GroundRipple.trace(level, player.position(),12,10);
            var data = new net.minecraft.nbt.CompoundTag(); data.putFloat("Physical",0.5f);
            data.put("Offense",com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot.capture(immune).save());
            SpellDomains.spawn(level,com.xxttcrystal.cube_magic_content.registry.ContentDomains.EARTHQUAKE,
                    new Vec3(player.getX(),surface.bottom(),player.getZ()),com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume.cylinder(12,surface.height()),
                    18,com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations.DamageOrigin.capture(immune),data,
                    new com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainVisual(ResourceLocation.parse("cube_magic_content:earthquake"),0xffad8055,914,false).withRipple(surface));
            hostileStart = level.getGameTime();
        });
        step("enemy player receives control", () -> {
            long elapsed = player.serverLevel().getGameTime()-hostileStart;
            if (elapsed == 10) {
                check("hostile player receives slow",player.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN), "");
                check("hostile player moving upward after velocity sync",player.getDeltaMovement().y > 0,player.getDeltaMovement());
            }
            if (elapsed < 23) return false;
            check("first-person hostile tremor observed",hostileShot && hostileMotionChecked, "");
            return true;
        });
        once("done", () -> serverDone = true);
    }
    private volatile long hostileStart;
    private boolean hostileShot, hostileMotionChecked;
    private boolean quakePauseTested;
    private int quakePausedTicks;

    private void earthRiftSteps() {
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST,
                (net.neoforged.neoforge.event.tick.LevelTickEvent.Post event) -> {
                    if (fractureStart == 0 || occupant == null || event.getLevel() != occupant.level()) return;
                    long elapsed = event.getLevel().getGameTime() - fractureStart;
                    if (elapsed != 10 && elapsed != 20) return;
                    boolean moving = elapsed == 20;
                    occupant.setDeltaMovement(moving ? RIFT_EXISTING_MOTION : Vec3.ZERO);
                    occupant.hasImpulse = moving;
                    occupant.hurtMarked = moving;
                });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() != occupant) return;
            if (event.getSource().is(com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes.EARTH)) riftEarthHits.add(event.getNewDamage());
            if (event.getSource().is(com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes.PHYSICAL)) riftPhysicalHits.add(event.getNewDamage());
        });
        once("terrain and contract", () -> {
            var level = player.serverLevel();
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 14; z++)
                level.setBlockAndUpdate(new BlockPos(x, -61, z), Blocks.STONE.defaultBlockState());
            player.teleportTo(0.5, -60, 0.5); player.setOnGround(true); aim(0, 23);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0); Mana.set(player, 100);
            var spell = ContentSpells.EARTH_RIFT.get();
            for (int tier = 1; tier <= 3; tier++) {
                var env = SpellFormula.Env.registered(spell, tier);
                close("range tier " + tier, EarthRiftSpell.LENGTH.evaluate(env), 7.5 + 1.5 * tier, 0.00001);
                close("pulse count tier " + tier, EarthRiftSpell.SECONDS.evaluate(env) * 2, 7 + 3 * tier, 0.00001);
                close("cost tier " + tier, spell.properties().manaCost(tier), tier * 20, 0.00001);
                close("damage tier " + tier, EarthRiftSpell.DAMAGE.evaluate(env), 3 + 0.5 * (Math.sqrt(tier) - 1), 0.00001);
            }
            var forward = new Vec3(0, 0, 1);
            var flat = GroundFracture.trace(player, forward, 9, 1.5);
            check("three continuous lanes cover nine blocks", flat != null && flat.tiles().size() == 54, flat);
            check("path survives NBT", GroundFracture.load(flat.save()).equals(flat), "");
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(0);
            player.getAttribute(ModAttributes.get("earth_power")).setBaseValue(0);
            close("negative radicand clamps to zero", EarthRiftSpell.DAMAGE.evaluate(SpellFormula.Env.of(player, spell, 1)), 2.25, 1e-6);
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(50);
            player.getAttribute(ModAttributes.get("earth_power")).setBaseValue(51);
            close("high earth strength remains sublinear", EarthRiftSpell.DAMAGE.evaluate(SpellFormula.Env.of(player, spell, 1)), 9.75, 1e-6);
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(1);
            player.getAttribute(ModAttributes.get("earth_power")).setBaseValue(1);
            for (int x = -1; x <= 1; x++) level.setBlockAndUpdate(new BlockPos(x, -60, 4), Blocks.STONE.defaultBlockState());
            var stepPath = GroundFracture.trace(player, forward, 9, 1.5);
            check("one block step rises and descends", stepPath.tiles().stream().anyMatch(tile -> tile.center().y == -59)
                    && Math.abs(stepPath.tiles().getLast().center().y + 60) < 0.001, stepPath.bounds());
            for (int x = -1; x <= 1; x++) level.setBlockAndUpdate(new BlockPos(x, -59, 4), Blocks.STONE.defaultBlockState());
            check("two block wall stops rift", GroundFracture.trace(player, forward, 9, 1.5).bounds().maxZ <= 4.01, "");
            for (int x = -1; x <= 1; x++) for (int y = -63; y <= -59; y++) level.setBlockAndUpdate(new BlockPos(x, y, 4), Blocks.AIR.defaultBlockState());
            check("deep gap stops rift", GroundFracture.trace(player, forward, 9, 1.5).bounds().maxZ <= 4.01, "");
            for (int x = -1; x <= 1; x++) level.setBlockAndUpdate(new BlockPos(x, -61, 4), Blocks.STONE.defaultBlockState());
            check("not learned before pickaxe", !SpellStudy.canLearn(player, ContentSpells.EARTH_RIFT.getId()), "");
            player.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
            player.setOnGround(false);
            check("airborne start refused", SpellCaster.cast(player, ContentSpells.EARTH_RIFT, CastSource.API).failure() == CastFailure.NO_GROUND, "");
            close("refusal costs nothing", Mana.get(player), 100, 0);
            player.setOnGround(true);
            check("grounded windup starts", SpellCaster.cast(player, ContentSpells.EARTH_RIFT, CastSource.API).succeeded(), "");
            player.teleportTo(0.5, -56, 0.5); player.setOnGround(false);
        });
        waitTicks(4);
        once("airborne interruption", () -> {
            check("no rift after losing ground", !SpellCaster.isCasting(player) && SpellDomains.views(player.serverLevel()).isEmpty(), "");
            close("interruption is free", Mana.get(player), 100, 0);
            check("iron pickaxe unlocks earth page", SpellStudy.canLearn(player, ContentSpells.EARTH_RIFT.getId()), "");
            player.teleportTo(0.5, -60, 0.5); player.setOnGround(true); aim(0, 23);
            occupant = riftTarget(0.5, -60, 6.5); entrant = riftTarget(4.5, -60, 4.5);
        });
        waitTicks(12);
        once("stable ground", () -> {
            check("real ground cast starts", SpellCaster.cast(player, ContentSpells.EARTH_RIFT, CastSource.API, 1).succeeded(), "");
        });
        step("field and timed hits", () -> {
            var level = player.serverLevel();
            if (fractureStart == 0) {
                if (SpellDomains.views(level).isEmpty()) {
                    if (stepTicks > 35) throw new AssertionError("No ground field: " + player.position() + " ground=" + player.onGround() + " mana=" + Mana.get(player));
                    return false;
                }
                fractureStart = level.getGameTime();
                check("initial victim slowed", occupant.hasEffect(ExtremeSlowness.EFFECT), "");
                close("no initial hit", occupant.getHealth(), 100, 0);
                close("pay at release", Mana.get(player), 80, 1e-6);
            }
            int age = (int)(level.getGameTime() - fractureStart);
            if (age == 9) { close("no hit at tick nine", occupant.getHealth(), 100, 0); entrant.teleportTo(0.5, -60, 4.5); }
            if (age == 10) {
                check("stationary target receives no horizontal or vertical impulse", occupant.getDeltaMovement().equals(Vec3.ZERO), occupant.getDeltaMovement());
                check("stationary pulse does not request a motion packet", !occupant.hasImpulse && !occupant.hurtMarked, "");
                close("first combined hit", occupant.getHealth(), 97, 0.001);
                close("late entrant hit without dwell", entrant.getHealth(), 97, 0.001);
                check("late entrant not slowed", !entrant.hasEffect(ExtremeSlowness.EFFECT), "");
            }
            if (age == 19) entrant.teleportTo(3.5, -60, 4.5);
            if (age == 20) {
                check("moving target retains full incoming velocity", occupant.getDeltaMovement().equals(RIFT_EXISTING_MOTION), occupant.getDeltaMovement());
                check("already pending motion sync survives pulse", occupant.hasImpulse && occupant.hurtMarked, "");
                occupant.setDeltaMovement(Vec3.ZERO);
                close("outside at second pulse", entrant.getHealth(), 97, 0.001); entrant.teleportTo(0.5, -60, 4.5);
            }
            if (age == 30) { close("returning entrant hit", entrant.getHealth(), 94, 0.001); entrant.teleportTo(0.5, -58, 4.5); }
            if (age == 40) close("airborne above fissure unharmed", entrant.getHealth(), 94, 0.001);
            if (age < 101) return false;
            close("ten pulses including final tick", occupant.getHealth(), 70, 0.001);
            check("one earth component per pulse", riftEarthHits.size() == 10 && riftEarthHits.stream().allMatch(amount -> Math.abs(amount - 1.5) < 1e-5), riftEarthHits);
            check("one physical component per pulse", riftPhysicalHits.size() == 10 && riftPhysicalHits.stream().allMatch(amount -> Math.abs(amount - 1.5) < 1e-5), riftPhysicalHits);
            check("no field or lingering slow", SpellDomains.views(level).isEmpty() && !occupant.hasEffect(ExtremeSlowness.EFFECT), "");
            check("original surface unchanged", level.getBlockState(new BlockPos(0, -61, 4)).is(Blocks.STONE), "");
            return true;
        });
        probe("rift_fov_baseline");
        once("strong amplifier", () -> {
            player.addEffect(new MobEffectInstance(ExtremeSlowness.EFFECT, 80, 6));
            close("amplifier does not deepen initial slow", player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(ExtremeSlowness.ID).amount(), -0.9, 1e-6);
        });
        probe("rift_fov_slow");
        once("refresh", () -> {
            player.addEffect(new MobEffectInstance(ExtremeSlowness.EFFECT, 100, 0));
            close("lower amplifier refresh is not hidden behind old tier", player.getEffect(ExtremeSlowness.EFFECT).getDuration(), 100, 0);
            close("refresh returns to ninety percent", player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(ExtremeSlowness.ID).amount(), -0.9, 1e-6);
            player.removeEffect(ExtremeSlowness.EFFECT);
            check("removal clears speed modifier", player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(ExtremeSlowness.ID) == null, "");
        });
        once("serialized status", () -> {
            occupant.addEffect(new MobEffectInstance(ExtremeSlowness.EFFECT, 40, 3));
        });
        step("half duration", () -> {
            var instance = occupant.getEffect(ExtremeSlowness.EFFECT);
            if (instance.getDuration() > 20) return false;
            var speed = occupant.getAttribute(Attributes.MOVEMENT_SPEED);
            close("half duration halves the slow", speed.getModifier(ExtremeSlowness.ID).amount(), -0.45, 0.00001);
            var tag = new net.minecraft.nbt.CompoundTag(); occupant.saveWithoutId(tag);
            var copy = EntityType.PIG.create(player.serverLevel()); copy.load(tag);
            copy.setUUID(UUID.randomUUID()); copy.moveTo(4.5, -60, 8.5); player.serverLevel().addFreshEntity(copy);
            entrant = copy;
            close("load retains remaining duration", copy.getEffect(ExtremeSlowness.EFFECT).getDuration(), 20, 0);
            return true;
        });
        waitTicks(3);
        once("loaded curve", () -> {
            var active = entrant.getEffect(ExtremeSlowness.EFFECT);
            close("loaded curve uses original duration", entrant.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(ExtremeSlowness.ID).amount(),
                    -0.9 * active.getDuration() / 40.0, 0.00001);
        });
        once("done", () -> serverDone = true);
    }

    private void buildSteps() {
        if (Boolean.getBoolean("cmc.earthquakeOnly")) { earthquakeSteps(); return; }
        if (Boolean.getBoolean("cmc.earthRiftOnly")) { earthRiftSteps(); return; }
        if (Boolean.getBoolean("cmc.spellBalanceOnly")) {
            once("spell balance", () -> SpellBalanceChecks.verify((label, actual, expected) -> close(label, actual, expected, 1e-6)));
            once("done", () -> serverDone = true);
            return;
        }
        once("setup", () -> {
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            player.serverLevel().setDayTime(6000);
            aim(0, pitchTo(DUMMY.add(0, 0.45, 0)));
            player.teleportTo(0.5, -60, 0.5);
            dummy = EntityType.PIG.create(player.serverLevel());
            dummy.setNoAi(true);
            dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
            dummy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            dummy.setHealth(400);
            dummy.moveTo(DUMMY.x, DUMMY.y, DUMMY.z, 180, 0);
            player.serverLevel().addFreshEntity(dummy);
            Mana.set(player, Mana.max(player));
            // No regeneration, so mana differences measure only what casts spend.
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);

            var mm = missile().value().properties();
            check("missile registered", ContentSpells.MAGIC_MISSILE.getId().toString().equals("cube_magic_content:magic_missile"), ContentSpells.MAGIC_MISSILE.getId());
            check("missile instant, 2 mana, 2 s cooldown", mm.mode() == CastMode.INSTANT && mm.manaCost() == 2 && mm.cooldownTicks() == 40,
                    mm.mode() + " " + mm.manaCost() + " " + mm.cooldownTicks());
            check("missile no primary element, E, levels 1..64", mm.primaryElement() == null && mm.rarity() == SpellRarity.E
                    && mm.level() == 1 && mm.maxLevel() == 64, mm);
            check("missile empty interrupt rules", mm.interrupt().equals(SpellInterruptRules.NONE), mm.interrupt());
            var fb = fireball().value().properties();
            check("fireball 0.2 s chant, 2 mana, 2 s cooldown", fb.mode() == CastMode.CHANT_RELEASE && fb.chantTicks() == 4
                    && fb.manaCost() == 2 && fb.cooldownTicks() == 40, fb.mode() + " " + fb.chantTicks());
            check("fireball fire element, E, levels 1..16", ElementTypes.FIRE.getKey().equals(fb.primaryElement())
                    && fb.rarity() == SpellRarity.E && fb.maxLevel() == 16, fb);
            check("fireball empty interrupt rules, no chant slow", fb.interrupt().equals(SpellInterruptRules.NONE)
                    && fb.interrupt().movementSlow() == 0, fb.interrupt());

            check("missile learned as starter", SpellKnowledge.knows(player, ContentSpells.MAGIC_MISSILE.getId()), SpellKnowledge.get(player).learned());
            check("fireball not learned yet", !SpellKnowledge.knows(player, ContentSpells.FIREBALL.getId()), SpellKnowledge.get(player).learned());
            var novice = SpellStudy.server().onPage(ResourceLocation.parse("cube_magic_content:novice"));
            var sea = SpellStudy.server().onPage(ResourceLocation.parse("cube_magic_content:sea_of_fire"));
            check("novice page holds both spells", novice.size() == 2, novice);
            check("sea of fire page holds fireball", sea.size() == 1 && sea.getFirst().entry().spell().equals(ContentSpells.FIREBALL.getId()), sea);
            var entry = SpellStudy.server().entry(ContentSpells.FIREBALL.getId()).orElseThrow();
            check("fireball requires magic missile", entry.parents().equals(List.of(ContentSpells.MAGIC_MISSILE.getId())), entry.parents());
            check("fireball cannot be learned before flint and steel", !SpellStudy.canLearn(player, ContentSpells.FIREBALL.getId()), "");
            var result = SpellCaster.cast(player, fireball(), CastSource.PLAYER);
            check("unlearned fireball cast rejected", result.failure() == CastFailure.NOT_LEARNED, result);
            player.getInventory().add(new ItemStack(Items.FLINT_AND_STEEL));
        });
        waitTicks(5);
        once("learn fireball", () -> {
            check("flint and steel completes the study requirement", SpellStudy.canLearn(player, ContentSpells.FIREBALL.getId()), "");
            check("fireball learned", SpellKnowledge.learn(player, ContentSpells.FIREBALL.getId(), SpellKnowledge.LearnSource.LECTERN), "");
        });

        // ---- magic missile at level 1
        once("cast missile", () -> {
            resetDummy();
            manaBefore = Mana.get(player);
            var result = SpellCaster.cast(player, missile(), CastSource.PLAYER);
            check("missile cast", result.succeeded(), result);
            close("missile spends 2 mana", manaBefore - Mana.get(player), 2, 1e-6);
            check("missile cooldown 2 s", SpellCaster.cooldown(player, missile()) == 40, SpellCaster.cooldown(player, missile()));
            check("enchanting sound at resolve", sounds.contains("minecraft:block.enchantment_table.use"), sounds);
            var shot = spawnsOf("missile");
            check("one missile spawned", shot.size() == 1, shot);
            if (!shot.isEmpty()) close("missile speed 1 block/tick", shot.getFirst().velocity().length(), 1.0, 0.01);
        });
        probe("animation");
        step("missile hits", () -> !hits.isEmpty() || stepTicks > 40);
        once("missile damage", () -> {
            check("missile hit the dummy", hits.size() == 1, hits);
            if (!hits.isEmpty()) {
                Hit hit = hits.getFirst();
                check("missile deals magic type damage", hit.type().equals(MAGIC_DAMAGE), hit.type());
                check("missile damage in element branch", hit.elementBranch(), hit);
                close("level one missile damage", hit.amount(), 12, 0.01);
                check("spell hit grants hurt frames", hit.invulnerableAfter() > 0, hit.invulnerableAfter());
            }
        });

        // ---- levels and spell power scale the missile
        once("missile level 8 power 2", () -> {
            SpellKnowledge.learn(player, ContentSpells.MAGIC_MISSILE.getId(), 64, SpellKnowledge.LearnSource.API);
            resetDummy();
            check("set missile level 8", SpellKnowledge.setLevel(player, ContentSpells.MAGIC_MISSILE.getId(), 8) == 8, "");
            check("level clamps to 64", SpellKnowledge.setLevel(player, ContentSpells.MAGIC_MISSILE.getId(), 999) == 64, "");
            SpellKnowledge.setLevel(player, ContentSpells.MAGIC_MISSILE.getId(), 8);
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(2);
            SpellCaster.clearCooldowns(player);
            check("missile cast at level 8", SpellCaster.cast(player, missile(), CastSource.PLAYER).succeeded(), "");
        });
        step("scaled missile hits", () -> !hits.isEmpty() || stepTicks > 40);
        once("scaled missile damage", () -> {
            check("scaled missile hit", hits.size() == 1, hits);
            if (!hits.isEmpty()) close("level eight powered missile", hits.getFirst().amount(), 8 * (1 + 0.5 * Math.sqrt(2)) + 0.25 * (Math.sqrt(8) - 1), 0.01);
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(1);
        });
        probe("codex_text_missile");
        probe("pose");
        probe("camera_back");
        once("missile for the camera", () -> {
            SpellCaster.clearCooldowns(player);
            aim(0, pitchTo(DUMMY.add(0, 0.45, 0)) - 4);
            check("missile cast for flight shot", SpellCaster.cast(player, missile(), CastSource.PLAYER).succeeded(), "");
        });
        probe("missile_flight");

        // ---- fireball at level 3: three shots in succession
        once("cast fireball", () -> {
            resetDummy();
            SpellKnowledge.learn(player, ContentSpells.FIREBALL.getId(), 3, SpellKnowledge.LearnSource.API);
            SpellKnowledge.setLevel(player, ContentSpells.FIREBALL.getId(), 3);
            SpellCaster.clearCooldowns(player);
            manaBefore = Mana.get(player);
            var result = SpellCaster.cast(player, fireball(), CastSource.PLAYER);
            check("fireball chant started", result.succeeded() && SpellCaster.isCasting(player), result);
            check("blaze ambient at chant start", sounds.contains("minecraft:entity.blaze.ambient"), sounds);
        });
        waitTicks(1);
        once("during chant", () -> {
            var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
            check("no chant slow modifier", speed.getModifier(SpellPipeline.CHANT_SLOW_ID) == null, speed.getModifiers());
            check("no shots during chant", spawnsOf("fireball").isEmpty(), spawns);
        });
        step("fireballs launched", () -> spawnsOf("fireball").size() >= 4 || stepTicks > 20);
        once("fireball launch", () -> {
            check("cast ended after release", !SpellCaster.isCasting(player), "");
            close("level 3 fireball spends 7.4 mana", manaBefore - Mana.get(player), 7.4, 1e-6);
            check("blaze shoot at resolve", sounds.contains("minecraft:entity.blaze.shoot"), sounds);
            var shots = spawnsOf("fireball");
            check("level 3 fires four fireballs", shots.size() == 4, shots.size());
            Vec3 eye = player.getEyePosition(), look = player.getViewVector(1);
            if (!shots.isEmpty()) {
                Vec3 first = shots.getFirst().pos().subtract(eye);
                check("first fireball leaves in front", first.normalize().dot(look) > 0.9 && first.length() < 1.2, first);
                evidence.put("fireballSpawns", shots.stream().map(s -> s.pos().subtract(eye).toString()).toList());
            }
            Vec3 target = DUMMY.add(0, 0.45, 0);
            for (int i = 0; i < shots.size(); i++) {
                Spawn s = shots.get(i);
                close("fireball " + i + " speed 1.5 blocks/tick", s.velocity().length(), 1.5, 0.01);
                double angle = Math.toDegrees(Math.acos(Math.min(1, s.velocity().normalize().dot(target.subtract(s.pos()).normalize()))));
                check("fireball " + i + " aims at the view end point", angle < 8, angle);
                if (i > 0) check("fireball " + i + " starts beside the caster", s.pos().distanceTo(shots.getFirst().pos()) > 0.5,
                        s.pos().distanceTo(shots.getFirst().pos()));
            }
        });
        probe("projectiles");
        step("fireballs hit", () -> hits.size() >= 4 || stepTicks > 40);
        once("fireball damage", () -> {
            var fire = hits.stream().filter(h -> h.type().equals(FIRE_DAMAGE)).toList();
            check("all four fireballs hurt the dummy despite hurt frames", fire.size() == 4, hits);
            for (int i = 0; i < fire.size(); i++) close("fireball hit " + i + " divides volley damage by four", fire.get(i).amount(), (31 + Math.sqrt(3)) / 4, 0.01);
            check("dummy ignited about 6 s", dummy.getRemainingFireTicks() > 90, dummy.getRemainingFireTicks());
            List<String> fires = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(-16, -62, -6, 16, -56, 24))
                if (player.serverLevel().getBlockState(pos).getBlock() instanceof BaseFireBlock) fires.add(pos.toShortString());
            check("no fire blocks after fireball hits", fires.isEmpty(), fires);
            evidence.put("dummyFireTicks", dummy.getRemainingFireTicks());
        });
        probe("codex_text_fireball");
        probe("codex_shots");

        once("lower level core", () -> {
            resetDummy();
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ModItems.core(fireball(), false, 2));
            check("player still carries fireball level 3", SpellKnowledge.level(player, fireball().value()) == 3, "");
            player.getMainHandItem().use(player.level(), player, net.minecraft.world.InteractionHand.MAIN_HAND);
            check("core starts at injected level 2", SpellCaster.activeCast(player).map(c -> c.spellLevel() == 2).orElse(false), "");
        });
        step("core fireballs hit", () -> hits.size() >= 4 || stepTicks > 40);
        once("lower core effects", () -> {
            check("level 2 core launches four fireballs", spawnsOf("fireball").size() == 4, spawns);
            check("all four core fireballs hit", hits.size() == 4, hits);
            for (int i = 0; i < hits.size(); i++) close("core fireball " + i + " uses level 2 damage", hits.get(i).amount(), (31 + Math.sqrt(2)) / 4, 0.01);
            check("successful level 2 core consumed", player.getMainHandItem().isEmpty(), player.getMainHandItem());
            check("core did not change carried level", SpellKnowledge.level(player, fireball().value()) == 3, "");
        });

        // ---- block hits never set fire; flights end at their range
        once("fireball at the ground", () -> {
            dummy.discard();
            dummy = null;
            SpellCaster.clearCooldowns(player);
            spawns.clear();
            aim(0, 50);
            check("ground fireball cast", SpellCaster.cast(player, fireball(), CastSource.PLAYER).succeeded(), "");
        });
        waitTicks(30);
        once("no fire placed", () -> {
            check("ground shots launched", spawnsOf("fireball").size() == 4, spawns);
            check("ground shots removed on impact", liveShots().isEmpty(), liveShots());
            int fire = 0;
            for (BlockPos pos : BlockPos.betweenClosed(-12, -62, -2, 12, -56, 20))
                if (player.serverLevel().getBlockState(pos).getBlock() instanceof BaseFireBlock) fire++;
            check("fireballs never set blocks on fire", fire == 0, fire);
            SpellCaster.clearCooldowns(player);
            aim(0, -60);
            check("sky missile cast", SpellCaster.cast(player, missile(), CastSource.PLAYER).succeeded(), "");
        });
        waitTicks(20);
        once("missile in flight", () -> check("missile still flying after 20 blocks", !liveShots().isEmpty(), liveShots()));
        waitTicks(20);
        once("missile range", () -> check("missile removed after its 32 block range", liveShots().isEmpty(), liveShots()));
        buildFistSteps();
        once("done", () -> serverDone = true);
    }

    // ------------------------------------------------------------------ 奔雷连拳

    private void buildFistSteps() {
        once("fists properties", () -> {
            var props = ContentSpells.THUNDER_RUSH_FISTS.value().properties();
            check("fists registered", ContentSpells.THUNDER_RUSH_FISTS.getId().equals(FISTS), ContentSpells.THUNDER_RUSH_FISTS.getId());
            check("fists instant, lightning, B, levels 1..9", props.mode() == CastMode.INSTANT
                    && ElementTypes.LIGHTNING.getKey().equals(props.primaryElement()) && props.rarity() == SpellRarity.B
                    && props.level() == 1 && props.maxLevel() == 9, props);
            check("fists mana grows linearly", props.manaCost(1) == 13 && Math.abs(props.manaCost(9) - 34.6) < 1e-6, props.manaCost(1) + " " + props.manaCost(9));
            check("fists 8 s cooldown, empty interrupt rules", props.cooldownTicks() == 160
                    && props.interrupt().equals(SpellInterruptRules.NONE), props);
            var chain = ContentSpells.THUNDER_RUSH_FISTS_CHAIN.value();
            check("fists chain: same ID, 5 manual segments 1..20 ticks, upfront mana", ContentSpells.THUNDER_RUSH_FISTS_CHAIN.getId().equals(FISTS)
                    && chain.maxSegments() == 5 && chain.upfrontMana() && chain.nodes().size() == 5
                    && chain.nodes().stream().skip(1).allMatch(n -> n.minTicks() == 1 && n.ticks() == 20), chain);
            var page = SpellStudy.server().onPage(ResourceLocation.parse("cube_magic_content:thunder_punishment"));
            check("thunder punishment page holds the fists", page.size() == 1 && page.getFirst().entry().spell().equals(FISTS), page);
            var entry = SpellStudy.server().entry(FISTS).orElseThrow();
            check("fists require magic missile", entry.parents().equals(List.of(ContentSpells.MAGIC_MISSILE.getId())), entry.parents());
            check("fists not learnable before a bare-hand kill", !SpellStudy.canLearn(player, FISTS), "");
            player.server.setDifficulty(Difficulty.EASY, true);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.WOODEN_SWORD));
            player.attack(weakMob(EntityType.ZOMBIE, 1.5));
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.attack(weakMob(EntityType.PIG, 1.5));
        });
        waitTicks(2);
        once("fists armed kill", () -> {
            check("sword kill and bare-hand pig kill do not count", !SpellStudy.canLearn(player, FISTS), "");
            player.attack(weakMob(EntityType.ZOMBIE, 1.5));
        });
        waitTicks(2);
        once("fists bare-hand kill", () -> {
            check("bare-hand monster kill completes the requirement", SpellStudy.canLearn(player, FISTS), "");
            player.server.setDifficulty(Difficulty.PEACEFUL, true);
            check("fists learned", SpellKnowledge.learn(player, FISTS, SpellKnowledge.LearnSource.LECTERN), "");
            dummy = EntityType.PIG.create(player.serverLevel());
            dummy.setNoAi(true);
            dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
            dummy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            player.serverLevel().addFreshEntity(dummy);
            // Pig half-width is 0.45: these boxes miss the new side and far edges by 0.1 blocks.
            sidePig = pig(2.3, 2.0);
            farPig = pig(0.5, 4.8);
            resetDummy();
            // Overlaps the new width AND depth, beyond both limits of the previous 2 x 3 area.
            dummy.teleportTo(2.1, -60, 4.4);
            aim(0, 0);
            Mana.set(player, Mana.max(player));
            manaBefore = Mana.get(player);
            var result = SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.PLAYER);
            lastPunchTick = player.level().getGameTime();
            check("first punch", result.succeeded(), result);
            close("chain pays 13 mana up front", manaBefore - Mana.get(player), 13, 1e-6);
            fail("second punch in the same tick refused", SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.PLAYER),
                    CastFailure.CHAIN_TOO_EARLY);
        });
        probe("fists_punch");
        for (int i = 2; i <= 5; i++) {
            int punch = i;
            once("punch " + punch, () -> {
                long now = player.level().getGameTime();
                // Punches 4 and 5 are consecutive server steps, with no probe or wait in between.
                if (punch >= 4) check("punch " + punch + " after exactly one tick", now - lastPunchTick == 1, now - lastPunchTick);
                var result = SpellCaster.castChain(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN, CastSource.PLAYER);
                check("punch " + punch + " accepted", result.succeeded(), result);
                lastPunchTick = now;
            });
            if (punch == 2) probe("fists_strands");
        }
        waitTicks(2);
        once("fists results", () -> {
            var bolts = hits.stream().filter(h -> h.type().equals(LIGHTNING_DAMAGE)).toList();
            check("five punches hit the newly expanded width and depth", bolts.size() == 5, hits);
            for (int i = 0; i < bolts.size(); i++) close("punch " + i + " damage 1 + 5 + 1*1*1", bolts.get(i).amount(), 7, 0.01);
            check("lightning damage is in the element branch", bolts.stream().allMatch(Hit::elementBranch), bolts);
            check("pig beside the rectangle untouched", sidePig.getHealth() == sidePig.getMaxHealth(), sidePig.getHealth());
            check("pig beyond 3.75 blocks untouched", farPig.getHealth() == farPig.getMaxHealth(), farPig.getHealth());
            close("later punches cost no mana", manaBefore - Mana.get(player), 13, 1e-6);
            check("chain closed after five punches", SpellCaster.chainStatus(player).isEmpty(), SpellCaster.chainStatus(player));
            check("8 s cooldown on chain and spell", SpellCaster.chainCooldown(player, ContentSpells.THUNDER_RUSH_FISTS_CHAIN) > 150
                    && SpellCaster.cooldown(player, ContentSpells.THUNDER_RUSH_FISTS) > 150, SpellCaster.cooldown(player, ContentSpells.THUNDER_RUSH_FISTS));
            sidePig.discard();
            farPig.discard();
        });
        probe("codex_text_fists");
    }

    private net.minecraft.world.entity.LivingEntity weakMob(EntityType<? extends net.minecraft.world.entity.Mob> type, double z) {
        var mob = type.create(player.serverLevel());
        mob.setNoAi(true);
        mob.moveTo(0.5, -60, z, 180, 0);
        player.serverLevel().addFreshEntity(mob);
        mob.setHealth(0.1f);
        return mob;
    }

    private Pig pig(double x, double z) {
        Pig pig = EntityType.PIG.create(player.serverLevel());
        pig.setNoAi(true);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.moveTo(x, -60, z, 180, 0);
        player.serverLevel().addFreshEntity(pig);
        return pig;
    }

    private void fail(String name, com.xxttcrystal.cube_tale_magic_lib.api.spell.CastResult result, CastFailure expected) {
        check(name, result.failureReason().filter(expected::equals).isPresent(), result.failureReason());
    }


    private List<Spawn> spawnsOf(String kind) { return spawns.stream().filter(s -> s.kind().equals(kind)).toList(); }

    private List<SpellProjectile> liveShots() {
        return player.serverLevel().getEntitiesOfClass(SpellProjectile.class, new AABB(player.blockPosition()).inflate(64));
    }

    private void resetDummy() {
        hits.clear();
        sounds.clear();
        spawns.clear();
        dummy.clearFire();
        dummy.setHealth(400);
        dummy.setDeltaMovement(Vec3.ZERO);
        dummy.invulnerableTime = 0;
        dummy.teleportTo(DUMMY.x, DUMMY.y, DUMMY.z);
        aim(0, pitchTo(DUMMY.add(0, 0.45, 0)));
    }

    private float pitchTo(Vec3 point) {
        Vec3 eye = new Vec3(0.5, -60 + 1.62, 0.5);
        Vec3 d = point.subtract(eye);
        return (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
    }

    private void aim(float yaw, float pitch) {
        aimYaw = yaw;
        aimPitch = pitch;
        if (player != null) {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.setYHeadRot(yaw);
        }
    }

    // ------------------------------------------------------------------ client probes

    private boolean runProbe(Minecraft mc, String probe, int tick) throws Exception {
        switch (probe) {
            case "rift_fov_baseline", "rift_fov_slow" -> {
                if (tick < 5) return false;
                if (probe.equals("rift_fov_baseline")) baselineFov = mc.player.getFieldOfViewModifier();
                else {
                    var modifier = mc.player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(ExtremeSlowness.ID);
                    check("slow actually reaches client", modifier != null && modifier.amount() < -0.55, modifier);
                    close("actual player FOV unchanged", mc.player.getFieldOfViewModifier(), baselineFov, 1e-5);
                    check("vanilla slow icon available", !mc.getMobEffectTextures().get(ExtremeSlowness.EFFECT).contents().name().getPath().contains("missing"), "");
                }
                return true;
            }
            case "animation" -> {
                if (tick == 0) {
                    check("cast animation loaded", ClientAnimations.library().containsKey(PlayerAnimations.CAST_FORWARD),
                            ClientAnimations.library().keySet());
                    var playing = ClientAnimations.playing(mc.player.getId());
                    check("cast animation plays on the caster", playing.map(p -> p.id().equals(PlayerAnimations.CAST_FORWARD))
                            .orElse(false), playing);
                    shot(mc, "content-cast-first-person.png");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                }
                if (tick == 2) shot(mc, "content-cast-third-person.png");
                if (tick < 3) return false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                return true;
            }
            case "pose" -> {
                // Plays the cast animation on the client directly and photographs the pose mid-way, front and first person.
                if (tick == 0) mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                if (tick == 2 || tick == 8) ClientAnimations.apply(new PlayerAnimations.AnimationPayload(mc.player.getId(),
                        PlayerAnimations.CAST_FORWARD, false));
                if (tick == 4) shot(mc, "content-pose-front.png");
                if (tick == 6) mc.options.setCameraType(CameraType.FIRST_PERSON);
                if (tick == 10) shot(mc, "content-pose-first-person.png");
                if (tick == 4 || tick == 10) evidence.put("poseRightArmPitch" + tick, rightArmPitch(mc));
                return tick >= 11;
            }
            case "camera_back" -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                return tick >= 2;
            }
            case "missile_flight" -> {
                if (tick == 5) shot(mc, "content-missile-flight.png");
                if (tick < 6) return false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                return true;
            }
            case "projectiles" -> {
                if (tick == 1) {
                    check("trails recorded for flying shots", SpellEffectRenderer.trailCount() >= 3, SpellEffectRenderer.trailCount());
                    shot(mc, "content-fireballs-client.png");
                    return false;
                }
                return tick >= 1;
            }
            case "codex_text_missile" -> {
                if (Math.abs(mc.player.getAttributeValue(ModAttributes.get("spell_power")) - 1) > 1e-6 && tick < 40) return false;
                Spell spell = missile().value();
                text("missile registered text", SpellText.description(spell, SpellText.Values.REGISTERED, mc.player),
                        "发射一发魔法射弹，对敌人造成12点法术伤害。");
                text("missile actual text (level 8, spell power 1)", SpellText.description(spell, SpellText.Values.ACTUAL, mc.player),
                        "发射一发魔法射弹，对敌人造成12.46点法术伤害。");
                text("missile formula text", SpellText.description(spell, SpellText.Values.FORMULA, mc.player),
                        "发射一发魔法射弹，对敌人造成<8 × (1 + √(法术强度) × 0.5) + (√(等级) - 1) × 0.25>点法术伤害。");
                check("level shown as VIII / LXIV", SpellText.level(spell, mc.player).getString().equals("VIII / LXIV"),
                        SpellText.level(spell, mc.player).getString());
                check("missile has its own icon", SpellIcons.texture(spell).getNamespace().equals("cube_magic_content"), SpellIcons.texture(spell));
                return true;
            }
            case "codex_text_fireball" -> {
                Spell spell = fireball().value();
                text("fireball registered text", SpellText.description(spell, SpellText.Values.REGISTERED, mc.player),
                        "依次发射4发火球，每发造成8点火元素伤害，四发全中的基础直接伤害合计32点。命中时点燃敌人2秒。");
                text("fireball actual text (level 3)", SpellText.description(spell, SpellText.Values.ACTUAL, mc.player),
                        "依次发射4发火球，每发造成8.18点火元素伤害，四发全中的基础直接伤害合计32.73点。命中时点燃敌人6秒。");
                text("fireball formula text", SpellText.description(spell, SpellText.Values.FORMULA, mc.player),
                        "依次发射<4>发火球，每发造成<(20 × (1 + √(法术强度 + 火元素强度 - 1) × 0.6) + √(等级) - 1) ÷ 4>点火元素伤害，四发全中的基础直接伤害合计<20 × (1 + √(法术强度 + 火元素强度 - 1) × 0.6) + √(等级) - 1>点。命中时点燃敌人<等级 × 2>秒。");
                check("fireball has its own icon", SpellIcons.texture(spell).getNamespace().equals("cube_magic_content"), SpellIcons.texture(spell));
                var tooltip = ModItems.codex(fireball(), 3).getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level),
                        mc.player, TooltipFlag.NORMAL).stream().map(c -> c.getString()).toList();
                check("codex tooltip shows actual description", tooltip.stream().anyMatch(l -> l.contains("每发造成8.18点")), tooltip);
                var lowTip = ModItems.codex(fireball(), 1).getTooltipLines(net.minecraft.world.item.Item.TooltipContext.of(mc.level),
                        mc.player, TooltipFlag.NORMAL).stream().map(c -> c.getString()).toList();
                check("low book tooltip keeps its own level despite carried level 3", lowTip.stream().anyMatch(l -> l.contains("每发造成8点")), lowTip);
                text("explicit book level uses player attributes", SpellText.description(spell, SpellText.Values.ACTUAL, mc.player, 2),
                        "依次发射4发火球，每发造成8.1点火元素伤害，四发全中的基础直接伤害合计32.41点。命中时点燃敌人4秒。");
                return true;
            }
            case "codex_shots" -> {
                SpellText.Values[] views = {SpellText.Values.REGISTERED, SpellText.Values.ACTUAL, SpellText.Values.FORMULA};
                int view = tick / 4;
                if (view >= views.length) {
                    mc.setScreen(null);
                    return true;
                }
                if (tick % 4 == 0) {
                    var screen = new SpellCodexScreen(fireball(), -1, 3);
                    mc.setScreen(screen);
                    screen.forceView(views[view]);
                }
                if (tick % 4 == 3) shot(mc, "content-codex-fireball-" + views[view].name().toLowerCase() + ".png");
                return false;
            }
            case "fists_punch" -> {
                if (tick == 0) {
                    check("punch animations loaded", ClientAnimations.library().containsKey(ThunderRushFistsSpell.PUNCH_MAIN)
                            && ClientAnimations.library().containsKey(ThunderRushFistsSpell.PUNCH_OFF), ClientAnimations.library().keySet());
                    return false;
                }
                check("first punch plays the main-arm animation", ClientAnimations.playing(mc.player.getId())
                        .map(p -> p.id().equals(ThunderRushFistsSpell.PUNCH_MAIN)).orElse(false), ClientAnimations.playing(mc.player.getId()));
                check("rectangle indicator flashes at the punch", ClientSpellState.flashes().stream()
                        .anyMatch(f -> f.spell() == ContentSpells.THUNDER_RUSH_FISTS.value()), ClientSpellState.flashes());
                shot(mc, "content-fists-first-person.png");
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                return true;
            }
            case "fists_strands" -> {
                if (tick == 0) {
                    check("second punch plays the off-arm animation", ClientAnimations.playing(mc.player.getId())
                            .map(p -> p.id().equals(ThunderRushFistsSpell.PUNCH_OFF)).orElse(false), ClientAnimations.playing(mc.player.getId()));
                    shot(mc, "content-fists-front.png");
                    return false;
                }
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                return true;
            }
            case "codex_text_fists" -> {
                Spell spell = ContentSpells.THUNDER_RUSH_FISTS.value();
                text("fists actual text (attack 1, level 1)", SpellText.description(spell, SpellText.Values.ACTUAL, mc.player),
                        "五段拳击，将雷电附加在拳上，对区域内敌人造成7点雷元素伤害。");
                String formula = SpellText.description(spell, SpellText.Values.FORMULA, mc.player).map(c -> c.getString()).orElse("");
                check("fists formula text", formula.contains("√(法术强度 + 雷元素强度 - 1)") && formula.contains("√(等级)"), formula);
                check("fists has its own icon", SpellIcons.texture(spell).getNamespace().equals("cube_magic_content"), SpellIcons.texture(spell));
                return true;
            }
            default -> throw new IllegalStateException(probe);
        }
    }

    /** Right arm pitch of the local player's model after the last frame's posing, in degrees. */
    private static float rightArmPitch(Minecraft mc) {
        var renderer = (net.minecraft.client.renderer.entity.player.PlayerRenderer) mc.getEntityRenderDispatcher().getRenderer(mc.player);
        return (float) Math.toDegrees(renderer.getModel().rightArm.xRot);
    }

    private void text(String name, java.util.Optional<? extends net.minecraft.network.chat.Component> text, String expected) {
        String actual = text.map(net.minecraft.network.chat.Component::getString).orElse("<missing>");
        check(name, actual.equals(expected), actual);
    }

    // ------------------------------------------------------------------ plumbing

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || serverDone || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            Step current = steps.get(stepIndex);
            if (current.body().getAsBoolean()) {
                stepIndex++;
                stepTicks = 0;
            } else if (++stepTicks > 400) {
                throw new AssertionError("step stuck: " + current.name());
            }
        } catch (Throwable error) {
            record("server step " + stepIndex + " " + steps.get(stepIndex).name(), false, error.toString());
            LogUtils.getLogger().error("Content smoke server failure", error);
            serverDone = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("timeout at step " + stepIndex);
            if (!languageSet && mc.getOverlay() == null && mc.screen != null) {
                languageSet = true;
                if (!mc.options.languageCode.equals("zh_cn")) {
                    mc.options.languageCode = "zh_cn";
                    mc.getLanguageManager().setSelected("zh_cn");
                    mc.reloadResourcePacks();
                    return;
                }
            }
            if (!requested && languageSet && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false;
                mc.options.onboardAccessibility = false;
                mc.options.hideGui = false;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(worldName,
                        new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(13L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
            if (!connected && mc.screen != null) return;
            connected = true;
            mc.player.setYRot(aimYaw);
            mc.player.setXRot(aimPitch);
            mc.player.setYHeadRot(aimYaw);
            if (Boolean.getBoolean("cmc.earthquakeOnly") && quakeAge >= 0 && quakeAge < 200) {
                mc.options.hideGui = true;
                var offset = GroundRippleRenderer.shakeOffset(mc.level.getGameTime(),mc.options.screenEffectScale().get());
                if (!shakeSeen && quakeAge>9 && !offset.equals(com.xxttcrystal.cube_tale_magic_lib.api.effect.CameraShake.Offset.ZERO)) {
                    shakeSeen=true; check("grounded allied player receives camera pulse",true,offset);
                }
                if (!openingShot && shakeSeen && quakeAge>20 && quakeAge<47 && quakeAge%10>=4) { shot(mc,"earthquake-first-person.png"); openingShot=true; }
                if (!sideShot && quakeAge>56 && quakeAge<76 && quakeAge%10>=4) { shot(mc,"earthquake-side.png"); sideShot=true; }
                if (!topShot && quakeAge>86 && quakeAge<111 && quakeAge%10>=5) { shot(mc,"earthquake-top.png"); topShot=true; }
                if (quakeAge>117 && quakeAge<141 && !offShot) {
                    mc.options.screenEffectScale().set(0.0);
                    if (quakeAge>122 && !GroundRippleRenderer.shakeOffset(mc.level.getGameTime(),1).equals(com.xxttcrystal.cube_tale_magic_lib.api.effect.CameraShake.Offset.ZERO)) {
                        check("screen effects off suppress active tremor",GroundRippleRenderer.shakeOffset(mc.level.getGameTime(),mc.options.screenEffectScale().get()).equals(com.xxttcrystal.cube_tale_magic_lib.api.effect.CameraShake.Offset.ZERO), "");
                        shot(mc,"earthquake-camera-off.png"); offShot=true; mc.options.screenEffectScale().set(1.0);
                    }
                }
            }
            if (hostileStart>0 && !hostileShot && mc.player.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN)
                    && !GroundRippleRenderer.shakeOffset(mc.level.getGameTime(),1).equals(com.xxttcrystal.cube_tale_magic_lib.api.effect.CameraShake.Offset.ZERO)) {
                shot(mc,"earthquake-enemy.png"); hostileShot=true;
            }
            if (Boolean.getBoolean("cmc.earthRiftOnly") && fractureStart > 0) {
                var views = SpellDomainRenderer.views();
                long elapsed = mc.level.getGameTime() - fractureStart;
                if (!openingShot && !views.isEmpty() && elapsed >= 3 && elapsed <= 12) {
                    shot(mc, "earth-rift-opening.png"); openingShot = true;
                }
                if (!pulseShot && !views.isEmpty() && elapsed > 20 && elapsed % 10 == 5) {
                    shot(mc, "earth-rift-pulse.png"); pulseShot = true;
                    check("fracture terrain rendered", SpellDomainRenderer.renderedCount() > 0, SpellDomainRenderer.renderedCount());
                }
                if (!recoveredShot && elapsed >= 103 && views.isEmpty()) {
                    shot(mc, "earth-rift-restored.png"); recoveredShot = true;
                    check("opening and pulse screenshots taken", openingShot && pulseShot, "");
                }
            }
            String probe = clientProbe;
            if (probe != null && runProbe(mc, probe, probeTicks++)) {
                probeTicks = 0;
                clientProbe = null;
            }
            if (serverDone) finish(mc);
        } catch (Throwable error) {
            record("client fatal", false, error.toString());
            LogUtils.getLogger().error("Content smoke client failure", error);
            finish(mc);
        }
    }

    private void close(String name, double actual, double expected, double tolerance) {
        check(name, Math.abs(actual - expected) <= tolerance, actual + " expected " + expected);
    }

    private void check(String name, boolean ok, Object detail) { record(name, ok, String.valueOf(detail)); }

    private synchronized void record(String name, boolean ok, String detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name);
        entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", detail);
        checks.add(entry);
        LogUtils.getLogger().info("Content smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private static void shot(Minecraft mc, String file) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file));
        }
    }

    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        synchronized (this) {
            boolean passed = !checks.isEmpty() && checks.stream().allMatch(c -> c.get("status").equals("passed"))
                    && stepIndex >= steps.size();
            report.put("status", passed ? "passed" : "failed");
            report.put("completedAt", Instant.now().toString());
            report.put("stepsCompleted", stepIndex + "/" + steps.size());
            report.put("checks", new ArrayList<>(checks));
        }
        report.put("evidence", evidence);
        try (var w = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("content-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, w);
        } catch (Exception e) {
            LogUtils.getLogger().error("content report", e);
        }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }
}
