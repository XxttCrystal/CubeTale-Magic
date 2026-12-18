package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.HealingSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ShockwaveRenderer;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Healing-only real-client fixture. No other spell is cast and no integration suite is started. */
public final class HealingSpellSmokeClient {
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Float> healing = new ArrayList<>();
    private final List<CastEndReason> endings = new ArrayList<>();
    private final String world = "healing-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done, visualRequested, visualDone;
    private volatile boolean holdingUse;
    private volatile int useHoldRequest, appliedUseHold;
    private boolean requested, finished, screenshotCaptured;
    private int index, ticks, resolved, visualTicks, waveBaseline, maximumHearts;
    private int healMode, useFinishes, useBaseline;
    private ServerPlayer player;
    private Pig other, mob;
    private record Step(String name, BooleanSupplier body) {}

    public HealingSpellSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LivingEntityUseItemEvent.Finish event) -> {
            if (event.getEntity() == player) useFinishes++;
        });
        NeoForge.EVENT_BUS.addListener((LivingHealEvent event) -> {
            if (event.getEntity() != player && event.getEntity() != mob) return;
            healing.add(event.getAmount());
            if (healMode == 1) event.setAmount(3);
            if (healMode == 2) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.Resolved event) -> {
            if (event.context().spell() != ContentSpells.HEALING.get()) return;
            resolved++;
            var context = event.context();
            check("resolve " + resolved + " uses self target", context.target().kind() == SpellTarget.Kind.SELF,
                    context.target());
            close("resolve " + resolved + " occurs after 16 game ticks", context.level().getGameTime() - context.startTick(), 16);
            close("resolve " + resolved + " has 16 chant progress", context.progress(), 16);
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.HEALING.get()) endings.add(event.reason());
        });
        buildSteps();
    }

    private void once(String name, Runnable action) { steps.add(new Step(name, () -> { action.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier ready) { steps.add(new Step(name, ready)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }

    private void buildSteps() {
        once("contract and learning", () -> {
            player.teleportTo(0.5, -60, 0.5);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            var spell = ContentSpells.HEALING.get();
            var p = spell.properties();
            check("registered content id", ContentSpells.HEALING.getId().equals(ResourceLocation.parse("cube_magic_content:healing")), ContentSpells.HEALING.getId());
            check("chant 0.8 seconds, cooldown 30 seconds", p.mode() == CastMode.CHANT_RELEASE
                    && p.chantTicks() == 16 && p.cooldownTicks() == 600, p);
            check("wood, D rarity, level 1 to 4", p.primaryElement().equals(ElementTypes.WOOD.getKey())
                    && p.rarity() == SpellRarity.D && p.level() == 1 && p.maxLevel() == 4, p);
            check("damage and movement do not interrupt", !p.interrupt().interruptOnDamage() && !p.interrupt().interruptOnMove(), p.interrupt());
            check("self target and book enabled", spell.targetRule().targeting().kind() == SpellTarget.Kind.SELF && !p.noBook(), spell.targetRule());
            for (int n = 1; n <= 4; n++) {
                close("level " + n + " mana", p.manaCost(n), 35 + 13.5 * (n - 1));
                close("level " + n + " default healing formula", HealingSpell.HEAL.evaluate(SpellFormula.Env.registered(spell, n)), 4 + Math.sqrt(n));
            }
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(2.5);
            player.getAttribute(ModAttributes.get("wood_power")).setBaseValue(3);
            for (int n = 1; n <= 4; n++) close("level " + n + " custom healing formula",
                    HealingSpell.HEAL.evaluate(SpellFormula.Env.of(player, spell, n)), 2.5 * (1 + Math.sqrt(4.5)) + Math.sqrt(n) - 1);
            var entry = SpellStudy.server().entry(ContentSpells.HEALING.getId()).orElseThrow();
            check("independent natural affinity node", entry.parents().isEmpty()
                    && entry.page().equals(ResourceLocation.parse("cube_magic_content:natural_affinity")), entry);
            check("not eating blocks study", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
            beginUse(new ItemStack(Items.BREAD));
            check("starting food does not unlock study", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
        });
        waitTicks(3);
        once("cancel incomplete eating", () -> {
            player.stopUsingItem();
            check("cancelling food does not unlock study", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
        });
        useCase("water bottle", () -> potion(Potions.WATER), false, Items.GLASS_BOTTLE);
        useCase("milk bucket", () -> new ItemStack(Items.MILK_BUCKET), false, Items.BUCKET);
        useCase("fire resistance potion", () -> potion(Potions.FIRE_RESISTANCE), false, Items.GLASS_BOTTLE);
        useCase("native FOOD-bearing ominous bottle", () -> new ItemStack(Items.OMINOUS_BOTTLE), true, Items.AIR);
        useCase("ominous bottle with FOOD removed", () -> {
            var stack = new ItemStack(Items.OMINOUS_BOTTLE);
            stack.remove(DataComponents.FOOD);
            return stack;
        }, false, Items.AIR);
        useCase("last bread", () -> new ItemStack(Items.BREAD), true, Items.AIR);
        useCase("mushroom stew with bowl remainder", () -> new ItemStack(Items.MUSHROOM_STEW), true, Items.BOWL);
        useCase("custom FOOD component", () -> {
            var stack = new ItemStack(Items.STICK);
            stack.set(DataComponents.FOOD, new FoodProperties.Builder().nutrition(1).saturationModifier(0).build());
            return stack;
        }, true, Items.AIR);
        once("placed cake learning", () -> {
            var advancement = player.server.getAdvancements().get(ResourceLocation.parse("cube_magic_content:study/healing"));
            var level = player.serverLevel();
            var pos = new BlockPos(3, -60, 0);
            var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            for (var block : List.of(Blocks.CAKE, Blocks.CANDLE_CAKE)) {
                player.getAdvancements().revoke(advancement, "eat_food");
                level.setBlockAndUpdate(pos, block.defaultBlockState());
                player.getFoodData().setFoodLevel(20);
                level.getBlockState(pos).useWithoutItem(level, player, hit);
                check(block + " rejected full-hunger bite stays locked", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
                player.getFoodData().setFoodLevel(10);
                var result = level.getBlockState(pos).useWithoutItem(level, player, hit);
                check(block + " real bite consumes action", result.consumesAction(), result);
                check(block + " real bite advances cake", level.getBlockState(pos).is(Blocks.CAKE)
                        && level.getBlockState(pos).getValue(CakeBlock.BITES) == 1, level.getBlockState(pos));
                check(block + " real bite unlocks study", SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
            }
            player.getAdvancements().revoke(advancement, "eat_food");
            check("old positive cake statistic fixture", player.getStats().getValue(Stats.CUSTOM.get(Stats.EAT_CAKE_SLICE)) > 0, "");
            player.awardStat(Stats.CUSTOM.get(Stats.EAT_CAKE_SLICE), 0);
            check("zero cake statistic increment does not unlock", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
            player.awardStat(Stats.CUSTOM.get(Stats.EAT_CAKE_SLICE), -1);
            check("decreasing positive cake statistic does not unlock", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
            level.removeBlock(pos, false);
        });
        once("self cast fixture", () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            player.removeAllEffects();
            reset();
            other = pig(2.5, 0.5);
            check("level 1 cast accepted", cast(player, 1).succeeded(), "");
            close("chant starts without mana payment", Mana.get(player), 1000);
            close("chant starts without cooldown", SpellCaster.cooldown(player, ContentSpells.HEALING), 0);
        });
        waitTicks(3);
        once("damage and move while chanting", () -> {
            check("chant active before hit", SpellCaster.isCasting(player), "");
            player.hurt(player.damageSources().magic(), 2);
            player.teleportTo(2.5, -60, 0.5);
            check("hit and two block move retain chant", SpellCaster.isCasting(player), endings);
            close("unfinished chant still costs no mana", Mana.get(player), 1000);
        });
        waitFor("first resolve", () -> resolved == 1);
        once("first actual result", () -> {
            close("level 1 self heals five after damage", player.getHealth(), 13);
            close("nearby other entity receives no heal", other.getHealth(), 10);
            close("level 1 costs 35 once", Mana.get(player), 965);
            check("successful cast ends and starts 600 tick cooldown", !SpellCaster.isCasting(player)
                    && SpellCaster.cooldown(player, ContentSpells.HEALING) >= 598
                    && SpellCaster.cooldown(player, ContentSpells.HEALING) <= 600, SpellCaster.cooldown(player, ContentSpells.HEALING));
            check("cooldown rejects immediate retry", cast(player, 1).failureReason().filter(f -> f == CastFailure.ON_COOLDOWN).isPresent(), "");
            check("successful completion reason", endings.getLast() == CastEndReason.COMPLETED, endings);
            reset();
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(2.5);
            player.getAttribute(ModAttributes.get("wood_power")).setBaseValue(3);
            player.getAttribute(ModAttributes.get("healing_efficiency")).setBaseValue(2);
            check("custom level 4 cast accepted", cast(player, 4).succeeded(), "");
        });
        waitFor("custom resolve", () -> resolved == 2);
        once("custom formula and standard healing", () -> {
            close("level 4 raw heal uses combined root strength", healing.getLast(), 2.5 * (1 + Math.sqrt(4.5)) + 1);
            close("healing efficiency applied once", player.getHealth(), 12 + 5 * (1 + Math.sqrt(4.5)));
            close("level 4 costs 75.5 once", Mana.get(player), 924.5);
            reset(); healMode = 1;
            check("event modification cast starts", cast(player, 1).succeeded(), "");
        });
        waitFor("modified resolve", () -> resolved == 3);
        once("modifiable heal event", () -> {
            close("native heal event changes result", player.getHealth(), 13);
            reset(); healMode = 2;
            check("event cancellation cast starts", cast(player, 1).succeeded(), "");
        });
        waitFor("cancelled heal resolve", () -> resolved == 4);
        once("cancellable heal event", () -> {
            close("native heal event can prevent health gain", player.getHealth(), 10);
            close("completed spell still pays despite cancelled health event", Mana.get(player), 965);
            reset();
            check("manual cancellation cast starts", cast(player, 1).succeeded(), "");
        });
        waitTicks(3);
        once("cancel before effect", () -> {
            check("explicit cancellation succeeds", SpellCaster.cancel(player), "");
            check("cancelled end reason", endings.getLast() == CastEndReason.CANCELLED, endings);
            close("cancel spends no mana", Mana.get(player), 1000);
            close("cancel starts no cooldown", SpellCaster.cooldown(player, ContentSpells.HEALING), 0);
        });
        waitTicks(18);
        once("cancel has no late effect and missing mana", () -> {
            close("cancel never resolves later", resolved, 4);
            close("cancel does not heal", player.getHealth(), 10);
            Mana.set(player, 34);
            check("below cost rejects cast", cast(player, 1).failureReason().filter(f -> f == CastFailure.NOT_ENOUGH_MANA).isPresent(), "");
            close("rejected cast keeps mana", Mana.get(player), 34);
            close("rejected cast starts no cooldown", SpellCaster.cooldown(player, ContentSpells.HEALING), 0);
            Mana.set(player, 1000);
            check("mana drain fixture starts", cast(player, 1).succeeded(), "");
            Mana.set(player, 0);
        });
        waitTicks(18);
        once("mana missing at effect", () -> {
            check("mana loss interrupts unpaid chant", !SpellCaster.isCasting(player)
                    && endings.getLast() == CastEndReason.INTERRUPTED_MANA && resolved == 4, endings);
            close("mana loss starts no cooldown", SpellCaster.cooldown(player, ContentSpells.HEALING), 0);
            close("mana loss has no heal", player.getHealth(), 10);
            mob = pig(-2.5, 0.5);
            Mana.setEnabled(mob, true);
            mob.getAttribute(ModAttributes.get("max_mana")).setBaseValue(100);
            mob.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            Mana.set(mob, 100);
            check("non-player self cast starts", cast(mob, 2).succeeded(), "");
        });
        waitFor("non-player resolve", () -> resolved == 5);
        once("non-player self healing", () -> {
            close("non-player heals its own health", mob.getHealth(), 14 + Math.sqrt(2));
            close("non-player spends level 2 mana", Mana.get(mob), 51.5);
            close("non-player cannot heal player", player.getHealth(), 10);
            check("non-player receives normal cooldown", SpellCaster.cooldown(mob, ContentSpells.HEALING) >= 598, SpellCaster.cooldown(mob, ContentSpells.HEALING));
            other.discard(); mob.discard(); reset();
            player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    player.getBoundingBox().inflate(12)).forEach(net.minecraft.world.entity.Entity::discard);
            player.teleportTo(0.5, -60, 0.5);
            player.setYRot(0); player.setXRot(20);
        });
        waitTicks(25);
        once("request visual self cast", () -> visualRequested = true);
        waitFor("client effects", () -> visualDone);
        once("complete", () -> {});
    }

    private static ItemStack potion(net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion> potion) {
        var stack = new ItemStack(Items.POTION);
        stack.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
        return stack;
    }

    private void beginUse(ItemStack stack) {
        player.getFoodData().setFoodLevel(10);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        player.startUsingItem(InteractionHand.MAIN_HAND);
    }

    private void useCase(String name, Supplier<ItemStack> stack, boolean food, net.minecraft.world.item.Item remainder) {
        once("prepare " + name, () -> {
            var advancement = player.server.getAdvancements().get(ResourceLocation.parse("cube_magic_content:study/healing"));
            player.getAdvancements().revoke(advancement, "eat_food");
            check(name + " begins with locked study", !SpellStudy.canLearn(player, ContentSpells.HEALING.getId()), "");
            useBaseline = useFinishes;
            holdingUse = true; useHoldRequest++;
        });
        waitFor("client holds use for " + name, () -> appliedUseHold == useHoldRequest);
        once("start " + name, () -> {
            beginUse(stack.get());
            check(name + " begins real item use", player.isUsingItem(), player.getMainHandItem());
        });
        waitFor("finish " + name, () -> !player.isUsingItem() && useFinishes > useBaseline);
        once("verify " + name, () -> {
            check(name + " completed through Finish event exactly once", useFinishes == useBaseline + 1, useFinishes);
            check(name + (food ? " unlocks study" : " does not unlock study"), SpellStudy.canLearn(player, ContentSpells.HEALING.getId()) == food, "");
            check(name + " has expected consumption remainder", remainder == Items.AIR ? player.getMainHandItem().isEmpty()
                    : player.getMainHandItem().is(remainder), player.getMainHandItem());
            holdingUse = false; useHoldRequest++;
        });
    }

    private CastResult cast(LivingEntity caster, int level) { return SpellCaster.cast(caster, ContentSpells.HEALING, CastSource.API, level); }

    private void reset() {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); healMode = 0;
        player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("wood_power")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("healing_efficiency")).setBaseValue(1);
        player.setAbsorptionAmount(0); player.setHealth(10); Mana.set(player, 1000);
    }

    private Pig pig(double x, double z) {
        var p = EntityType.PIG.create(player.serverLevel());
        p.setNoAi(true); p.setNoGravity(true); p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        p.setHealth(10); p.moveTo(x, -60, z, 0, 0); player.serverLevel().addFreshEntity(p); return p;
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; if (index == steps.size()) done = true; }
            else if (++ticks > 200) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error); LogUtils.getLogger().error("Healing smoke server", error); done = true;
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
                mc.options.hideGui = true; mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(41L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            mc.options.keyUse.setDown(holdingUse);
            appliedUseHold = useHoldRequest;
            connected = true;
            if (visualRequested && !visualDone) visual(mc);
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error); LogUtils.getLogger().error("Healing smoke client", error); finish(mc);
        }
    }

    private void visual(Minecraft mc) throws Exception {
        mc.player.setYRot(0); mc.player.setXRot(20);
        if (visualTicks++ == 0) {
            ShockwaveRenderer.clear(); waveBaseline = ShockwaveRenderer.addedCount();
            Files.deleteIfExists(mc.gameDirectory.toPath().resolve("healing-red-ring-hearts.png"));
            screenshotCaptured = false;
            mc.getSingleplayerServer().execute(() -> check("visual self cast starts", cast(player, 1).succeeded(), ""));
        }
        maximumHearts = Math.max(maximumHearts, hearts(mc));
        if (ShockwaveRenderer.addedCount() > waveBaseline && visualTicks < 24) {
            if (hearts(mc) > 0) {
                try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    image.writeToFile(mc.gameDirectory.toPath().resolve("healing-red-ring-hearts.png"));
                    screenshotCaptured = true;
                }
            }
        }
        if (visualTicks >= 42) {
            close("server effect adds exactly one client shockwave", ShockwaveRenderer.addedCount() - waveBaseline, 1);
            close("red shockwave colour", HealingSpell.WAVE.argb(0) & 0xFFFFFF, 0xD32A2A);
            check("client receives native hearts", maximumHearts == 10, maximumHearts);
            close("single ring expires after its lifetime", ShockwaveRenderer.activeCount(), 0);
            check("this run saves visual screenshot", screenshotCaptured
                    && Files.isRegularFile(mc.gameDirectory.toPath().resolve("healing-red-ring-hearts.png")), "");
            visualDone = true;
        }
    }

    private static int hearts(Minecraft mc) throws Exception {
        var field = mc.particleEngine.getClass().getDeclaredField("particles"); field.setAccessible(true);
        var particles = (Map<?, ?>)field.get(mc.particleEngine);
        int count = 0;
        for (Object value : particles.values()) if (value instanceof Iterable<?> queue)
            for (Object particle : queue) if (particle.getClass().getName().equals("net.minecraft.client.particle.HeartParticle")) count++;
        return count;
    }

    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.001, actual + " expected " + expected); }

    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Healing {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        mc.options.keyUse.setDown(false);
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && index == steps.size() && !checks.isEmpty()
                && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        report.put("stepsCompleted", index); report.put("stepsTotal", steps.size());
        report.put("maximumNativeHeartParticles", maximumHearts);
        report.put("notCovered", List.of("other spells", "dedicated-server integration"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("healing-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Healing smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
