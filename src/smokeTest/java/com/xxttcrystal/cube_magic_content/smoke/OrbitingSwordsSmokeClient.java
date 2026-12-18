package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.effect.OrbitingSwordMotion;
import com.xxttcrystal.cube_magic_content.entity.OrbitingSwords;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.OrbitingSwordsSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellClientConfig;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellPreviewClient;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.*;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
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
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;

/** Real-client test of 环绕飞剑 only; never casts unrelated content spells. */
public final class OrbitingSwordsSmokeClient {
    private static final ResourceLocation ID = ResourceLocation.parse("cube_magic_content:orbiting_swords");
    private static final ResourceLocation LEARNING = ResourceLocation.parse("cube_magic_content:study/orbiting_swords");
    private static final Vec3 START = new Vec3(0.5, -60, 0.5);
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Hit> hits = new CopyOnWriteArrayList<>();
    private final List<CastEndReason> endings = new CopyOnWriteArrayList<>();
    private final String world = "orbiting-swords-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done;
    private volatile String probe;
    private boolean requested, finished, enchantmentProbe;
    private int index, ticks, probeTicks, savedHitCount;
    private ServerPlayer player;
    private Pig enemy, edge, ally, outside, high, corner, mortalOwner;
    private OrbitingSwords swords, orphan;
    private Vec3 oldOwnerPosition;
    private float enchantedDamage;
    private boolean enchantmentWeaponObserved;
    private DamageSource latestSwordSource;
    private record Step(String name, BooleanSupplier body) {}
    private record Hit(UUID target, int sword, int age, float damage) {}

    public OrbitingSwordsSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener(this::damage);
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.ORBITING_SWORDS.get()) endings.add(event.reason());
        });
        buildSteps();
    }

    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) { waitFor("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }); }
    private CastResult cast(int tier) { return SpellCaster.cast(player, ContentSpells.ORBITING_SWORDS, CastSource.API, null, tier); }

    private void buildSteps() {
        once("registration and learning prerequisite", () -> {
            player.teleportTo(START.x, START.y, START.z); player.setNoGravity(true);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0); Mana.set(player, 1000);
            var spell = ContentSpells.ORBITING_SWORDS.get(); var props = spell.properties();
            check("one second automatic chant can be interrupted by damage", props.mode() == CastMode.CHANT_RELEASE
                    && props.chantTicks() == 20 && props.interrupt().interruptOnDamage(), props);
            check("metal C grade levels one to nine", props.primaryElement().equals(ElementTypes.METAL.getKey())
                    && props.rarity() == SpellRarity.C && props.level() == 1 && props.maxLevel() == 9, props);
            check("eighteen second cooldown without stored charges", props.cooldownTicks() == 360 && props.maxCharges() == 0, props);
            var rule = spell.targetRule();
            check("self target with a four block caster circle", rule.targeting().kind() == SpellTarget.Kind.SELF
                    && rule.indicators().size() == 1 && rule.indicators().getFirst().shape() == SpellIndicator.Shape.CIRCLE
                    && rule.indicators().getFirst().anchor() == SpellIndicator.Anchor.CASTER
                    && rule.indicators().getFirst().radius() == 4, rule);
            check("three swords, two block attack radius, ten tick interval and two hundred tick duration",
                    OrbitingSwordMotion.COUNT == 3 && OrbitingSwordsSpell.RADIUS == 2
                    && OrbitingSwordsSpell.HIT_INTERVAL == 10 && OrbitingSwordsSpell.LIFE_TICKS == 200, "");
            for (int tier = 1; tier <= 9; tier++) {
                close("level " + tier + " linear mana", props.manaCost(tier), 36 + 10.8 * (tier - 1));
                powers(2, 3, 1);
                close("level " + tier + " damage is 7 plus level times both powers",
                        spell.descriptionValues().getFirst().evaluate(SpellFormula.Env.of(player, spell, tier)), 10 + Math.sqrt(tier) - 1);
            }
            powers(1, 1, 1); motionChecks(); enchantmentChecks();
            var entry = SpellStudy.server().entry(ID).orElseThrow();
            check("iron sword learning achievement with no parent spell", entry.parents().isEmpty()
                    && entry.requirement().equals(Optional.of(LEARNING)), entry);
            check("study entry is placed on a metal page", entry.page().getNamespace().equals("cube_magic_content")
                    && entry.page().getPath().contains("metal"), entry);
            check("fresh player cannot learn before obtaining iron sword", !SpellStudy.canLearn(player, ID), entry);
            player.getInventory().add(new ItemStack(Items.IRON_SWORD));
        });
        waitTicks(5);
        once("learning and interrupted chant", () -> {
            check("obtaining a real iron sword unlocks study", SpellStudy.canLearn(player, ID), "");
            player.getInventory().clearContent();
            check("learning remains unlocked after sword is removed", SpellStudy.canLearn(player, ID), "");
            SpellKnowledge.learn(player, ID, 9, SpellKnowledge.LearnSource.API); SpellKnowledge.setLevel(player, ID, 1);
            SpellSlots.set(player, 0, Optional.of(ID)); SpellSlots.select(player, 0);
            CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow()
                    .getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            check("chant accepted before settlement", cast(1).succeeded() && SpellCaster.isCasting(player), "");
            close("chant does not spend mana before resolve", Mana.get(player), 1000);
            player.invulnerableTime = 0; player.hurt(player.damageSources().magic(), 1);
            check("damage cancels chant", !SpellCaster.isCasting(player) && endings.contains(CastEndReason.INTERRUPTED_DAMAGE), endings);
            close("interrupted chant keeps all mana", Mana.get(player), 1000);
            check("interruption has no cooldown or summoned swords", SpellCaster.cooldown(player, ContentSpells.ORBITING_SWORDS) == 0
                    && player.serverLevel().getEntitiesOfClass(OrbitingSwords.class, player.getBoundingBox().inflate(30)).isEmpty(), "");
            player.setHealth(20); player.invulnerableTime = 0;
        });
        probe("availability");
        once("start real level one cast", () -> {
            powers(1, 1, 2); check("real one second chant starts", cast(1).succeeded(), "");
        });
        waitTicks(16);
        once("chant has not resolved early", () -> {
            check("still chanting before twenty ticks", SpellCaster.isCasting(player), "");
            close("mana remains unspent during real chant", Mana.get(player), 1000);
        });
        waitFor("twenty tick resolve", () -> !SpellCaster.isCasting(player));
        once("settlement and controlled hit targets", () -> {
            swords = findSwords(); clearEnchantments(swords);
            close("level one resolve spends thirty six mana", Mana.get(player), 964);
            int cooldown = SpellCaster.cooldown(player, ContentSpells.ORBITING_SWORDS);
            check("resolve starts eighteen second cooldown", cooldown >= 357 && cooldown <= 360, cooldown);
            check("cooldown prevents recast", !cast(1).succeeded(), "");
            check("summon records owner, level and ten second life", swords.owner() == player && swords.spellLevel() == 1
                    && swords.lifetimeTicks() == 200, swords);
            close("physical output captured at summon", swords.offensiveSnapshot().value("physical_damage_multiplier"), 2);
            // Clear random enchantments before introducing targets, so exact damage and rate checks are deterministic.
            var board = player.serverLevel().getScoreboard(); var team = board.addPlayerTeam("orbiting_allies");
            team.setAllowFriendlyFire(false); board.addPlayerToTeam(player.getScoreboardName(), team);
            enemy = pig(START); edge = pig(START.add(3.6, 0, 0)); ally = pig(START);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            outside = pig(START.add(4.8, 0, 0)); high = pig(START.add(0, 5, 0)); corner = pig(START.add(3.9, 0, 3.9));
            powers(9, 9, 6);
        });
        waitFor("multiple complete revolutions", () -> swords.age() >= 65);
        once("range snapshot and per sword frequency", () -> {
            hitChecks();
            check("orbit reaches targets beyond two blocks from owner", edge.getHealth() < 1000, edge.getHealth());
            close("friendly team is protected", ally.getHealth(), 1000);
            close("caster is protected", player.getHealth(), 20);
            close("beyond total four block reach is protected", outside.getHealth(), 1000);
            close("high target outside each sphere is protected", high.getHealth(), 1000);
            close("query box corner outside orbital envelope is protected", corner.getHealth(), 1000);
            var saved = swords.saveWithoutId(new CompoundTag()); var copy = ContentEntities.ORBITING_SWORDS.get().create(player.serverLevel());
            copy.load(saved);
            check("save retains exact age, level and owner", copy.age() == swords.age() && copy.spellLevel() == 1 && copy.owner() == player, saved);
            close("save retains attack snapshot despite owner changes", copy.offensiveSnapshot().value("physical_damage_multiplier"), 2);
            for (int i = 0; i < 3; i++) check("save retains sword " + i + " components",
                    ItemStack.isSameItemSameComponents(swords.sword(i), copy.sword(i)), saved);
            swords.discard(); swords = copy; player.serverLevel().addFreshEntity(copy);
        });
        waitFor("restored orbit has further hits", () -> swords.age() >= 87);
        once("no replay after restore and movement", () -> {
            hitChecks(); savedHitCount = hits.size(); oldOwnerPosition = player.position();
            player.teleportTo(START.x + 10, START.y, START.z); player.setDeltaMovement(Vec3.ZERO);
        });
        waitTicks(8);
        once("following a moving owner", () -> {
            check("summon follows current owner feet", swords.position().distanceTo(player.position()) < 0.001,
                    swords.position() + " / " + player.position());
            check("leaving old centre immediately stops hits there", hits.size() == savedHitCount, hits);
            check("orbit centre moved with owner", swords.position().distanceTo(oldOwnerPosition) > 9.9, swords.position());
        });
        waitFor("ten second expiration", () -> swords.isRemoved());
        once("exact lifetime", () -> {
            check("summon expires exactly at age two hundred", swords.age() == 200, swords.age());
            check("no attacks after owner left range", hits.size() == savedHitCount, hits.size());
            discardTargets();
            mortalOwner = pig(START.add(-10, 0, 0));
            orphan = ContentEntities.ORBITING_SWORDS.get().create(player.serverLevel());
            var context = new SpellCastContext(mortalOwner, ContentSpells.ORBITING_SWORDS, CastSource.API, 9021, null, null);
            context.pipelineSetLevel(1); orphan.activate(context); orphan.setPos(mortalOwner.position());
            player.serverLevel().addFreshEntity(orphan); mortalOwner.setHealth(0);
        });
        waitTicks(22);
        once("dead owner cleanup and real enchantments", () -> {
            check("dead owner cannot retain orbit beyond load grace", orphan.isRemoved() && orphan.owner() == null, orphan.age());
            mortalOwner.discard(); reset();
            check("enchantment demonstration cast starts", cast(1).succeeded(), "");
        });
        waitFor("enchantment demonstration resolves", () -> !SpellCaster.isCasting(player));
        once("controlled compatible enchantments", () -> {
            swords = findSwords(); clearEnchantments(swords);
            var registry = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
            var weapon = swords.sword(0);
            weapon.enchant(registry.getHolderOrThrow(Enchantments.SHARPNESS), 5);
            weapon.enchant(registry.getHolderOrThrow(Enchantments.FIRE_ASPECT), 2);
            weapon.enchant(registry.getHolderOrThrow(Enchantments.KNOCKBACK), 2);
            weapon.enchant(registry.getHolderOrThrow(Enchantments.LOOTING), 3);
            // Put the target at sword zero's outer edge so the other two blades cannot cancel its knockback.
            var radial = OrbitingSwordMotion.center(0, swords.age() + 1).multiply(1.85, 0, 1.85);
            enemy = pig(player.position().add(radial)); enemy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0);
            enchantmentProbe = true;
        });
        waitFor("actual enchanted sword hit", () -> enchantedDamage > 0);
        once("enchantment effects and weapon context", () -> {
            close("sharpness five contributes three physical damage", enchantedDamage, 11);
            check("fire aspect ignites the actual target", enemy.getRemainingFireTicks() > 0, enemy.getRemainingFireTicks());
            check("enchanted sword applies real knockback", enemy.getDeltaMovement().horizontalDistance() > 0.4, enemy.getDeltaMovement());
            check("damage source exposes the attacking sword and looting three", enchantmentWeaponObserved, "");
            enchantmentProbe = false; lootingChecks(); enemy.discard(); swords.discard(); reset();
            player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(10);
            check("visual range chant starts", cast(9).succeeded(), "");
        });
        probe("chant-third");
        probe("chant-first");
        once("end range probe without cost", () -> {
            SpellCaster.cancel(player); player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
            close("cancelled visual chant retains mana", Mana.get(player), 1000);
            check("visual level nine orbit starts", cast(9).succeeded(), "");
        });
        waitFor("visual orbit resolves", () -> !SpellCaster.isCasting(player));
        once("level nine fee", () -> { swords = findSwords(); close("level nine costs 122.4 mana", Mana.get(player), 877.6); });
        probe("orbit-third");
        probe("orbit-spin-third");
        probe("orbit-first");
        once("visual cleanup", () -> swords.discard());
        waitTicks(5);
        probe("cleared");
        once("complete", () -> done = true);
    }

    private void motionChecks() {
        for (int sword = 0; sword < 3; sword++) {
            double radiusError = 0, heightError = 0, speedError = 0, repeatError = 0, separationError = 0;
            double spinError = 0, basisError = 0, endpointError = 0;
            // Include sub-ticks to catch jumps hidden by whole-tick sampling.
            for (double age = 0; age < 80; age += 0.25) {
                var centre = OrbitingSwordMotion.center(sword, age);
                radiusError = Math.max(radiusError, Math.abs(centre.horizontalDistance() - 2));
                heightError = Math.max(heightError, Math.abs(centre.y - 1.05));
                speedError = Math.max(speedError, Math.abs(centre.distanceTo(OrbitingSwordMotion.center(sword, age + 1)) - 4 * Math.sin(1.5 * Math.PI / 40)));
                repeatError = Math.max(repeatError, centre.distanceTo(OrbitingSwordMotion.center(sword, age + 40.0 / 1.5)));
                separationError = Math.max(separationError, Math.abs(centre.distanceTo(OrbitingSwordMotion.center((sword + 1) % 3, age)) - Math.sqrt(12)));
                var frame = OrbitingSwordMotion.frame(sword, age);
                var tangent = new Vec3(-centre.z, 0, centre.x).normalize();
                var radial = frame.normal().cross(tangent);
                // Compare in the moving orbital plane: world direction also changes with orbit and pitch.
                spinError = Math.max(spinError, Math.abs(frame.direction().dot(radial) - Math.cos(-age * 3 * Math.PI / 10)));
                spinError = Math.max(spinError, Math.abs(frame.direction().dot(tangent) - Math.sin(-age * 3 * Math.PI / 10)));
                basisError = Math.max(basisError, Math.abs(frame.direction().length() - 1));
                basisError = Math.max(basisError, Math.abs(frame.normal().length() - 1));
                basisError = Math.max(basisError, Math.abs(frame.direction().dot(frame.normal())));
                endpointError = Math.max(endpointError, frame.center().distanceTo(centre));
                endpointError = Math.max(endpointError, frame.bladeRoot().distanceTo(centre));
                endpointError = Math.max(endpointError, frame.bladeTip().distanceTo(centre.add(frame.direction()
                        .scale(15 / 16.0 * Math.sqrt(0.5) * 1.35))));
            }
            close("sword " + sword + " radius stays two over three orbits", radiusError, 0);
            close("sword " + sword + " height stays at one point zero five", heightError, 0);
            close("sword " + sword + " orbits exactly fifty percent faster at continuous speed", speedError, 0);
            close("sword " + sword + " completes each orbit in twenty six and two thirds ticks", repeatError, 0);
            close("sword " + sword + " keeps a third of a revolution from its neighbour", separationError, 0);
            close("sword " + sword + " continuously self spins opposite its orbit three times per second", spinError, 0);
            close("sword " + sword + " keeps a normalized orthogonal rendering basis while spinning", basisError, 0);
            close("sword " + sword + " trail endpoints follow the spinning blade without changing its length", endpointError, 0);
        }
    }

    private void enchantmentChecks() {
        int lowTotal = 0, highTotal = 0;
        for (int tier = 1; tier <= 9; tier++) for (int sample = 0; sample < 3; sample++) {
            var weapon = OrbitingSwordsSpell.createSword(player.serverLevel(), tier); var enchantments = weapon.getEnchantments();
            check("level " + tier + " sample " + sample + " is an iron sword with growing enchantment count",
                    weapon.is(Items.IRON_SWORD) && enchantments.size() == 1 + (tier - 1) / 3, enchantments);
            var holders = new ArrayList<>(enchantments.keySet());
            for (int i = 0; i < holders.size(); i++) {
                var holder = holders.get(i); int value = enchantments.getLevel(holder);
                check("level " + tier + " sample " + sample + " legal enchantment level " + i,
                        value >= holder.value().getMinLevel() && value <= holder.value().getMaxLevel(), enchantments);
                if (tier == 1) { lowTotal += value; close("level one enchantment starts at minimum", value, holder.value().getMinLevel()); }
                if (tier == 9) { highTotal += value; close("level nine enchantment reaches maximum", value, holder.value().getMaxLevel()); }
                for (int j = i + 1; j < holders.size(); j++) check("level " + tier + " sample " + sample + " no incompatible pair " + i + "/" + j,
                        Enchantment.areCompatible(holder, holders.get(j)), enchantments);
            }
        }
        check("higher level creates more and stronger enchantments", highTotal > lowTotal, lowTotal + " / " + highTotal);
    }

    private void damage(LivingDamageEvent.Post event) {
        if (player == null || event.getSource().getEntity() != player || swords == null || swords.isRemoved()) return;
        if (event.getEntity() != enemy && event.getEntity() != edge) return;
        var source = event.getSource(); var position = source.sourcePositionRaw();
        latestSwordSource = source;
        if (position == null) { check("sword hit has an explicit centre", false, source); return; }
        int swordIndex = -1; double nearest = Double.MAX_VALUE;
        for (int i = 0; i < 3; i++) {
            double distance = player.position().add(OrbitingSwordMotion.center(i, swords.age())).distanceTo(position);
            if (distance < nearest) { nearest = distance; swordIndex = i; }
        }
        check("hit uses actual orbiting sword centre", nearest < 0.001, position);
        check("sword standard hurt uses physical damage branch", DamageClassification.isInBranch(source, DamageBranches.PHYSICAL.getKey()), source);
        hits.add(new Hit(event.getEntity().getUUID(), swordIndex, swords.age(), event.getNewDamage()));
        // Test-only removal of vanilla invulnerability makes all three independent sword timers observable.
        event.getEntity().invulnerableTime = 0;
        if (enchantmentProbe && swordIndex == 0) {
            enchantedDamage = event.getNewDamage(); var weapon = source.getWeaponItem();
            var looting = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LOOTING);
            enchantmentWeaponObserved = weapon != null && weapon.getEnchantments().getLevel(looting) == 3;
        }
    }

    private void hitChecks() {
        for (int i = 0; i < 3; i++) {
            final int swordIndex = i;
            var own = hits.stream().filter(h -> h.target().equals(enemy.getUUID()) && h.sword() == swordIndex).toList();
            check("sword " + i + " repeatedly hits during continuous orbit", own.size() >= 5, own);
            for (int j = 1; j < own.size(); j++) close("sword " + i + " hit " + j + " waits ten ticks",
                    own.get(j).age() - own.get(j - 1).age(), 10);
            for (var hit : own) close("sword " + i + " frozen physical damage at age " + hit.age(), hit.damage(), 16);
        }
    }

    /** Exercise the two vanilla loot-enchantment consumers using actual damage sources, without random drops. */
    private void lootingChecks() {
        var looting = player.registryAccess().registryOrThrow(Registries.ENCHANTMENT).getHolderOrThrow(Enchantments.LOOTING);
        var originalHand = player.getMainHandItem();
        try {
            for (int[] levels : List.of(new int[]{1, 3}, new int[]{3, 1}, new int[]{3, 0})) {
                var main = new ItemStack(Items.IRON_SWORD); main.enchant(looting, levels[0]);
                player.setItemSlot(EquipmentSlot.MAINHAND, main); var mainBefore = main.copy();
                var weapon = new ItemStack(Items.IRON_SWORD); if (levels[1] > 0) weapon.enchant(looting, levels[1]);
                latestSwordSource = null; enemy.invulnerableTime = 0;
                var centre = player.position().add(OrbitingSwordMotion.center(0, swords.age()));
                check("looting " + levels[0] + "/" + levels[1] + " real weapon hit succeeds",
                        SpellWeaponHits.hurt(player.serverLevel(), player, enemy, weapon, centre, 1, OffensiveSnapshot.capture(player)), "");
                var captured = Objects.requireNonNull(latestSwordSource, "weapon hit source");
                var params = new LootParams.Builder(player.serverLevel())
                        .withParameter(LootContextParams.THIS_ENTITY, enemy)
                        .withParameter(LootContextParams.ORIGIN, enemy.position())
                        .withParameter(LootContextParams.DAMAGE_SOURCE, captured)
                        .withParameter(LootContextParams.ATTACKING_ENTITY, player)
                        .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, player).create(LootContextParamSets.ENTITY);
                int ordinary = EnchantmentHelper.getEnchantmentLevel(looting, player);
                int actual = EventHooks.getEntityLootEnchantmentLevel(looting, ordinary, new LootContext.Builder(params).create(Optional.empty()));
                close("loot table uses sword " + levels[1] + " instead of main hand " + levels[0], actual, levels[1]);
                close("equipment loot chance uses sword " + levels[1] + " instead of main hand " + levels[0],
                        EnchantmentHelper.processEquipmentDropChance(player.serverLevel(), enemy, captured, 0.085f, EquipmentSlot.MAINHAND),
                        0.085 + levels[1] * 0.01);
                var ordinarySource = player.damageSources().playerAttack(player);
                close("ordinary attack keeps main hand looting " + levels[0],
                        EnchantmentHelper.processEquipmentDropChance(player.serverLevel(), enemy, ordinarySource, 0.085f, EquipmentSlot.MAINHAND),
                        0.085 + levels[0] * 0.01);
                check("weapon bridge leaves main hand identity and components intact " + levels[0] + "/" + levels[1],
                        player.getMainHandItem() == main && ItemStack.isSameItemSameComponents(main, mainBefore), player.getMainHandItem());
            }
        } finally { player.setItemSlot(EquipmentSlot.MAINHAND, originalHand); }
    }

    private OrbitingSwords findSwords() {
        return player.serverLevel().getEntitiesOfClass(OrbitingSwords.class, player.getBoundingBox().inflate(30)).stream()
                .filter(e -> !e.isRemoved() && e.owner() == player).findFirst().orElseThrow();
    }
    private void clearEnchantments(OrbitingSwords entity) {
        for (int i = 0; i < 3; i++) entity.sword(i).set(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
    }
    private void powers(double metal, double spellPower, double physical) {
        player.getAttribute(ModAttributes.get("metal_power")).setBaseValue(metal);
        player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(spellPower);
        player.getAttribute(ModAttributes.get("physical_damage_multiplier")).setBaseValue(physical);
    }
    private void reset() {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); powers(1, 1, 1); Mana.set(player, 1000);
        player.teleportTo(START.x, START.y, START.z); player.setDeltaMovement(Vec3.ZERO); player.setYRot(0); player.setXRot(0);
    }
    private Pig pig(Vec3 position) {
        var pig = EntityType.PIG.create(player.serverLevel()); pig.setNoAi(true); pig.setNoGravity(true); pig.noPhysics = true;
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); pig.setHealth(1000);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.moveTo(position.x, position.y, position.z, 0, 0); player.serverLevel().addFreshEntity(pig); return pig;
    }
    private void discardTargets() { for (var target : List.of(enemy, edge, ally, outside, high, corner)) target.discard(); }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst(); if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error); LogUtils.getLogger().error("Orbiting swords smoke server", error); done = true;
        }
    }
    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return; var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true; mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(29L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true; if (probe != null) clientProbe(mc); if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error); LogUtils.getLogger().error("Orbiting swords smoke client", error); finish(mc);
        }
    }

    private void clientProbe(Minecraft mc) throws Exception {
        if (probeTicks == 0) {
            mc.options.setCameraType(probe.endsWith("third") ? CameraType.THIRD_PERSON_BACK : CameraType.FIRST_PERSON);
            mc.options.fov().set(90); mc.options.hideGui = false; SpellClientConfig.setShowDefaultIndicators(true);
        }
        mc.player.setYRot(probe.endsWith("third") ? -35 : 0); mc.player.setXRot(probe.equals("availability") || probe.endsWith("third") ? 45 : 32);
        if (++probeTicks < 8) return;
        var clientSwords = mc.level.getEntitiesOfClass(OrbitingSwords.class, mc.player.getBoundingBox().inflate(20));
        if (probe.equals("availability")) {
            var preview = SpellPreviewClient.current().orElseThrow();
            check("selected spell preview resolves self", preview.spell() == ContentSpells.ORBITING_SWORDS.get()
                    && preview.target().kind() == SpellTarget.Kind.SELF, preview);
            check("dedicated orbiting sword icon resolves", SpellIcons.texture(ContentSpells.ORBITING_SWORDS.get()).getNamespace().equals("cube_magic_content")
                    && mc.getResourceManager().getResource(SpellIcons.texture(ContentSpells.ORBITING_SWORDS.get())).isPresent(), "");
            var text = SpellText.description(ContentSpells.ORBITING_SWORDS.get(), SpellText.Values.REGISTERED, mc.player).orElseThrow().getString();
            check("description fills damage formula", !text.contains("%s") && !text.contains("{0}"), text);
            CreativeModeTabs.tryRebuildTabContents(mc.player.connection.enabledFeatures(), true, mc.level.registryAccess());
            var items = ModItems.SPELL_TAB.get().getDisplayItems().stream().filter(s -> ModItems.spellOf(s)
                    .filter(h -> h.value() == ContentSpells.ORBITING_SWORDS.get()).isPresent()).toList();
            check("creative tab exposes codex and both maximum level cores", items.size() == 3
                    && items.stream().allMatch(s -> ModItems.spellLevel(s) == 9), items);
            check("client study entry is synchronized", SpellStudy.client().entry(ID).isPresent(), "");
        } else if (probe.startsWith("chant")) {
            check(probe + " actual marker carries four block range", ClientSpellState.marker(mc.player)
                    .filter(m -> m.spell() == ContentSpells.ORBITING_SWORDS.get()
                            && m.spell().targetRule().indicators().getFirst().radius() == 4).isPresent(), ClientSpellState.markers());
        } else if (probe.startsWith("orbit")) {
            check(probe + " real summon and owner reach client", clientSwords.size() == 1 && clientSwords.getFirst().owner() == mc.player, clientSwords);
            if (!clientSwords.isEmpty()) {
                var entity = clientSwords.getFirst();
                for (int i = 0; i < 3; i++) check(probe + " sword " + i + " and its three enchantments synchronize",
                        entity.sword(i).is(Items.IRON_SWORD) && entity.sword(i).getEnchantments().size() == 3, entity.sword(i));
                check(probe + " uses dedicated three sword renderer", mc.getEntityRenderDispatcher().getRenderer(entity).getClass()
                        .getSimpleName().equals("OrbitingSwordsRenderer"), mc.getEntityRenderDispatcher().getRenderer(entity));
                check(probe + " centre follows local owner", entity.position().distanceTo(mc.player.position()) < 0.01, entity.position());
            }
        } else if (probe.equals("cleared")) {
            check("discarded swords leave the client", clientSwords.isEmpty(), clientSwords);
            check("chant marker clears after completion", ClientSpellState.marker(mc.player).isEmpty(), ClientSpellState.markers());
        }
        try (var screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            screenshot.writeToFile(mc.gameDirectory.toPath().resolve("orbiting-swords-" + probe + ".png"));
        }
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.hideGui = false;
        probe = null; probeTicks = 0;
    }
    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.001,
            actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Orbiting swords {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }
    private void finish(Minecraft mc) {
        finished = true; var report = new LinkedHashMap<String, Object>();
        report.put("status", done && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("completedSteps", index); report.put("totalSteps", steps.size());
        report.put("checks", checks); report.put("hits", hits);
        report.put("notCovered", List.of("dedicated-server integration", "unrelated spells", "cross-process persistence", "statistical loot drop distribution"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("orbiting-swords-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Orbiting swords smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
