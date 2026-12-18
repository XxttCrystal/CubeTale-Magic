package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.client.dummy.DummyClient;
import com.xxttcrystal.cube_magic_content.client.dummy.DummyScreen;
import com.xxttcrystal.cube_magic_content.dummy.DummyPresets;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummyItem;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentItems;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageSettlement;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import com.xxttcrystal.cube_tale_magic_lib.combat.display.DamageNumberDisplay;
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
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Training dummy only: settlement, timing, modes, rebuild, persistence, GUI, wobble and the chest readout. */
public final class DummySmokeClient {
    private static final Vec3 SPOT = new Vec3(0.5, -60, 4.5);
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<DamageSettlement> settled = new ArrayList<>();
    private final String world = "dummy-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done;
    private boolean requested, finished;
    private int index, ticks;
    private ServerPlayer player;
    private TrainingDummy dummy;
    private volatile String probe;
    private volatile int probeId = -1;
    private int probeTicks, guiTab;
    private long firstHit;
    private long chestHitTick;
    private volatile float peakTilt;
    private record Step(String name, BooleanSupplier body) {}

    public DummySmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() instanceof TrainingDummy) settled.add(DamageSettlement.of(event));
        });
        buildSteps();
    }

    private void once(String name, Runnable action) { steps.add(new Step(name, () -> { action.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier ready) { steps.add(new Step(name, ready)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) {
        steps.add(new Step("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }));
    }

    private CompoundTag summary() { return dummy.report().summary(player.serverLevel().getGameTime()); }
    private double total() { return summary().getDouble("Health") + summary().getDouble("Absorbed"); }
    private void act(String action, CompoundTag data) { dummy.handleAction(player, action, data); }
    private void act(String action) { act(action, new CompoundTag()); }
    private static CompoundTag tag(String key, Object value) {
        CompoundTag t = new CompoundTag();
        switch (value) {
            case Boolean b -> t.putBoolean(key, b);
            case Integer i -> t.putInt(key, i);
            case Double d -> t.putDouble(key, d);
            case String s -> t.putString(key, s);
            default -> throw new IllegalArgumentException();
        }
        return t;
    }
    private static CompoundTag rule(String key, boolean value) {
        CompoundTag t = tag("Key", key);
        t.putBoolean("Value", value);
        return t;
    }
    private boolean hurt(ResourceKey<DamageType> type, float amount) {
        return dummy.hurt(DamageHelper.source(dummy.level(), type, null, player, player, null), amount);
    }
    private double settledSum(int from) {
        return settled.subList(from, settled.size()).stream().mapToDouble(DamageSettlement::total).sum();
    }

    private TrainingDummy spawn(Vec3 at) {
        var made = ContentEntities.TRAINING_DUMMY.get().create(player.serverLevel());
        made.moveTo(at.x, at.y, at.z, 180, 0);
        made.setYBodyRot(180);
        made.applyConfig();
        player.serverLevel().addFreshEntity(made);
        return made;
    }

    private void equipChestArmor() {
        dummy.equipFromMenu(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        dummy.equipFromMenu(EquipmentSlot.CHEST, new ItemStack(Items.NETHERITE_CHESTPLATE));
        dummy.equipFromMenu(EquipmentSlot.LEGS, new ItemStack(Items.NETHERITE_LEGGINGS));
        dummy.equipFromMenu(EquipmentSlot.FEET, new ItemStack(Items.NETHERITE_BOOTS));
        dummy.equipFromMenu(EquipmentSlot.MAINHAND, new ItemStack(Items.NETHERITE_SWORD));
        dummy.equipFromMenu(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
    }

    private void scaledChestSetup(double scale) {
        // Each scale gets its own real hit and window; earlier screenshot timing cannot expire this sample.
        dummy.discard();
        dummy = spawn(SPOT);
        probeId = dummy.getId();
        act("rule", rule("invulnerability", true));
        act("rule", rule("sustained", false));
        CompoundTag health = tag("Id", "minecraft:generic.max_health");
        health.putDouble("Value", 120);
        act("attr_set", health);
        CompoundTag scaling = tag("Id", "minecraft:generic.scale");
        scaling.putDouble("Value", scale);
        act("attr_set", scaling);
        check("scale " + scale + " real hurt accepted", hurt(ModDamageTypes.MAGIC, 30), "");
        close("scale " + scale + " keeps six rolling DPS", dummy.recentDps(), 6);
        close("scale " + scale + " keeps logical health 90", Vitality.getLogicalHealth(dummy), 90);
        close("scale " + scale + " applies on server", dummy.getScale(), scale);
        equipChestArmor();
        player.teleportTo(SPOT.x, SPOT.y, SPOT.z - 2.5 * scale);
        player.setYRot(0); player.setXRot(scale > 1 ? 0 : 29);
    }

    private void buildSteps() {
        once("setup", () -> {
            player.teleportTo(0.5, -60, 0.5);
            player.setYRot(0); player.setXRot(10);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            player.serverLevel().setDayTime(6000);
            check("recipe armor stand + hay block", player.server.getRecipeManager()
                    .byKey(ResourceLocation.parse("cube_magic_content:training_dummy")).isPresent(), "");
            dummy = spawn(SPOT);
            check("defaults: 200 health, sustained, fixed", dummy.getMaxHealth() == 200 && dummy.getHealth() == 200
                    && dummy.sustained() && dummy.fixed() && !dummy.config().ignoreInvulnerability, dummy.getHealth());
            check("damage numbers include the dummy", DamageNumberDisplay.isDisplayTarget(dummy), "");
            act("rule", rule("invulnerability", true));
        });
        once("settlement", () -> {
            int from = settled.size();
            check("fire hit accepted", hurt(ModDamageTypes.FIRE, 10), "");
            close("fire hit total 10", total(), 10);
            close("report equals final settlement", total(), settledSum(from));
            check("fire branch recorded", summary().getList("Branches", 10).getCompound(0).getString("Id")
                    .equals("cube_tale_magic_lib:fire"), summary());
            close("sustained keeps full health", dummy.getHealth(), 200);
            check("attacker attributed", summary().getList("Attackers", 10).getCompound(0).getString("Name")
                    .equals(player.getName().getString()), summary());
            check("extreme detail page is safe", dummy.report().entries(Integer.MAX_VALUE, 50).isEmpty(), "");
            check("overflowing detail page is safe", dummy.report().entries(42949673, 50).isEmpty(), "");
            act("clear_report");
            act("absorption", tag("Value", 4.0));
            close("configured absorption", dummy.getAbsorptionAmount(), 4);
            hurt(ModDamageTypes.FIRE, 10);
            close("absorbed part", summary().getDouble("Absorbed"), 4);
            close("health part", summary().getDouble("Health"), 6);
            act("absorption", tag("Value", 0.0));
            act("clear_report");
            hurt(ModDamageTypes.TRUE, 1000);
            close("overkill counted", total(), 1000);
            check("sustained survives overkill", dummy.isAlive() && dummy.getHealth() == 200, dummy.getHealth());
            act("clear_report");
            CompoundTag armor = tag("Id", "minecraft:generic.armor");
            armor.putDouble("Value", 20);
            act("attr_set", armor);
            close("armor attribute set", dummy.getArmorValue(), 20);
            from = settled.size();
            hurt(ModDamageTypes.PHYSICAL, 10);
            check("armor reduces physical", total() < 10 && total() > 0, total());
            close("reduced report equals settlement", total(), settledSum(from));
            check("config change ends the round", !dummy.report().running() || summary().getInt("Hits") == 1, summary());
            act("attr_reset", tag("Id", "minecraft:generic.armor"));
            close("armor attribute reset", dummy.getArmorValue(), 0);
            CompoundTag health = tag("Id", "minecraft:generic.max_health");
            health.putDouble("Value", 5000);
            act("attr_set", health);
            close("max health clamped to vanilla range", dummy.getMaxHealth(), 1024);
            act("attr_reset_all");
            close("max health back to 200", dummy.getMaxHealth(), 200);
            act("clear_report");
            CompoundTag timing = tag("Timed", true);
            timing.putInt("Seconds", 1);
            act("timing", timing);
            hurt(ModDamageTypes.MAGIC, 5);
            check("timed round running", dummy.report().running(), summary());
        });
        waitTicks(25);
        once("timed window", () -> {
            check("timed round ended", !dummy.report().running(), summary());
            close("timed duration is the window", summary().getLong("Duration"), 20);
            close("timed DPS over one second", summary().getDouble("Avg"), 5);
            act("clear_report");
            CompoundTag timing = tag("Timed", false);
            timing.putInt("Seconds", 10);
            act("timing", timing);
            hurt(ModDamageTypes.MAGIC, 4);
            firstHit = player.serverLevel().getGameTime();
        });
        waitTicks(10);
        once("continuous second hit", () -> {
            hurt(ModDamageTypes.MAGIC, 4);
            firstHit = player.serverLevel().getGameTime() - firstHit;
        });
        waitTicks(105);
        once("continuous idle end", () -> {
            check("continuous round ended after 5 s idle", !dummy.report().running(), summary());
            close("continuous duration ends at last hit", summary().getLong("Duration"), firstHit);
            close("short round uses one second minimum", summary().getDouble("Avg"), 8);
            check("history keeps the ended round", dummy.report().history().size() == 1, dummy.report().history());
            act("clear_report");
            act("rule", rule("invulnerability", false));
            hurt(ModDamageTypes.MAGIC, 10);
            check("vanilla i-frames reject a weaker hit", !hurt(ModDamageTypes.MAGIC, 5), summary());
            close("only first hit recorded", total(), 10);
            act("rule", rule("invulnerability", true));
            act("clear_report");
            hurt(ModDamageTypes.MAGIC, 10);
            check("ignored i-frames accept a weaker hit", hurt(ModDamageTypes.MAGIC, 5), summary());
            close("both hits recorded", total(), 15);
        });
        once("shield", () -> {
            act("clear_report");
            dummy.equipFromMenu(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            act("rule", rule("shield", true));
            Vec3 front = dummy.position().add(dummy.getLookAngle().scale(3));
            Vec3 back = dummy.position().subtract(dummy.getLookAngle().scale(3));
            dummy.hurt(DamageHelper.source(dummy.level(), ModDamageTypes.PHYSICAL, null, null, null, front), 8);
            close("front hit blocked by shield", total(), 0);
            check("sustained shield keeps durability", dummy.getOffhandItem().getDamageValue() == 0, dummy.getOffhandItem());
            dummy.hurt(DamageHelper.source(dummy.level(), ModDamageTypes.PHYSICAL, null, null, null, back), 8);
            close("hit from behind passes", total(), 8);
            act("rule", rule("shield", false));
            dummy.equipFromMenu(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            act("clear_report");
            peakTilt = 0;
            probeId = dummy.getId();
            hurt(ModDamageTypes.PHYSICAL, 6);
        });
        probe("wobble");
        once("gui open", () -> {
            player.teleportTo(0.5, -60, 1.5);
            check("menu opens", dummy.interact(player, InteractionHand.MAIN_HAND).consumesAction(), "");
        });
        probe("gui");
        once("open settings sync probe", () -> dummy.interact(player, InteractionHand.MAIN_HAND));
        probe("settings-sync");
        once("persistence and presets", () -> {
            player.closeContainer();
            dummy.equipFromMenu(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            act("absorption", tag("Value", 6.0));
            hurt(ModDamageTypes.FIRE, 3);
            var saved = dummy.saveWithoutId(new CompoundTag());
            var copy = ContentEntities.TRAINING_DUMMY.get().create(player.serverLevel());
            copy.load(saved);
            close("save keeps config", copy.config().absorption, 6);
            check("save keeps equipment", copy.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE), "");
            close("save keeps report", copy.report().summary(0).getDouble("Absorbed")
                    + copy.report().summary(0).getDouble("Health"), total());
            check("reload ends the interrupted round", !copy.report().running(), "");
            act("preset_save", tag("Name", "smoke"));
            check("preset saved", DummyPresets.get(player.serverLevel()).names().contains("smoke"), "");
            act("default_config");
            close("default config clears absorption", dummy.config().absorption, 0);
            act("preset_load", tag("Name", "smoke"));
            close("preset restores absorption", dummy.config().absorption, 6);
            act("default_config");
        });
        once("finite totem", () -> {
            act("rule", rule("sustained", false));
            check("finite mode flag synced", !dummy.sustained(), "");
            dummy.equipFromMenu(EquipmentSlot.MAINHAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            hurt(ModDamageTypes.TRUE, 500);
            check("totem saves the dummy", dummy.isAlive() && dummy.getMainHandItem().isEmpty(), dummy.getHealth());
            act("reset");
        });
        waitTicks(25);
        once("finite death", () -> {
            act("clear_report");
            hurt(ModDamageTypes.TRUE, 500);
            check("finite dummy dies", !dummy.isAlive(), dummy.getHealth());
            probeId = dummy.getId();
            // Side view: the hit pushed toward +Z, so the camera looks along +X at the falling dummy.
            player.teleportTo(-3.5, -60, 4.5);
        });
        probe("topple");
        waitFor("rebuilt", () -> dummy.isRemoved());
        once("rebuild", () -> {
            var level = player.serverLevel();
            var around = new AABB(SPOT, SPOT).inflate(2);
            var fresh = level.getEntitiesOfClass(TrainingDummy.class, around, d -> d != dummy && d.isAlive());
            check("rebuilt in place", fresh.size() == 1 && fresh.getFirst().position().distanceTo(SPOT) < 0.01, fresh);
            check("no loot or experience", level.getEntitiesOfClass(ItemEntity.class, around).isEmpty()
                    && level.getEntitiesOfClass(ExperienceOrb.class, around).isEmpty(), "");
            if (fresh.isEmpty()) return;
            var old = dummy;
            dummy = fresh.getFirst();
            close("rebuild transfers the live five-second damage window", dummy.recentDps(), old.recentDps());
            check("rebuild retains recent damage after the report stopped", dummy.recentDps() >= 100, dummy.recentDps());
            check("equipment moved", dummy.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE)
                    && old.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "");
            check("config kept", !dummy.config().sustained, "");
            close("report kept with overkill", dummy.report().history().getCompound(0).getDouble("Health"), 500);
            close("rebuilt at full health", dummy.getHealth(), 200);
            check("rebuilt waits for manual restart", dummy.awaitingReset() && !hurt(ModDamageTypes.TRUE, 500), "");
            var saved = dummy.saveWithoutId(new CompoundTag());
            var copy = ContentEntities.TRAINING_DUMMY.get().create(level);
            copy.load(saved);
            check("restart requirement survives reload", copy.awaitingReset(), "");
            act("reset");
            check("restart arms rebuilt dummy", !dummy.awaitingReset() && hurt(ModDamageTypes.PHYSICAL, 5), "");
        });
        once("pickup", () -> {
            dummy.equipFromMenu(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            ItemStack expectedHelmet = dummy.getItemBySlot(EquipmentSlot.HEAD).copy();
            ItemStack expectedChest = dummy.getItemBySlot(EquipmentSlot.CHEST).copy();
            act("pickup");
            check("dummy removed", dummy.isRemoved(), "");
            check("equipment returned with remaining durability", player.getInventory().items.stream()
                    .anyMatch(s -> ItemStack.isSameItemSameComponents(s, expectedHelmet))
                    && player.getInventory().items.stream().anyMatch(s -> ItemStack.isSameItemSameComponents(s, expectedChest)), "");
            var items = player.serverLevel().getEntitiesOfClass(ItemEntity.class, new AABB(SPOT, SPOT).inflate(3),
                    e -> e.getItem().is(ContentItems.TRAINING_DUMMY.get()));
            check("configured dummy item dropped", items.size() == 1 && items.getFirst().getItem().get(DataComponents.CUSTOM_DATA)
                    .contains(TrainingDummyItem.CONFIG_KEY), items);
            items.forEach(e -> e.discard());
            dummy = spawn(SPOT.add(3, 0, 0));
            dummy.equipFromMenu(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        });
        once("forced kill", () -> dummy.kill());
        waitTicks(25);
        once("forced kill result", () -> {
            var around = new AABB(SPOT.add(3, 0, 0), SPOT.add(3, 0, 0)).inflate(2);
            check("forced kill does not rebuild", player.serverLevel().getEntitiesOfClass(TrainingDummy.class, around,
                    TrainingDummy::isAlive).isEmpty(), "");
            check("forced kill drops equipment", player.serverLevel().getEntitiesOfClass(ItemEntity.class, around,
                    e -> e.getItem().is(Items.IRON_BOOTS)).size() == 1, "");
        });
        once("chest idle setup", () -> {
            dummy = spawn(SPOT);
            act("rule", rule("invulnerability", true));
            probeId = dummy.getId();
            player.teleportTo(0.5, -60, 2);
            player.setYRot(0); player.setXRot(12);
            close("new dummy has zero recent DPS", dummy.recentDps(), 0);
        });
        probe("chest-idle");
        once("chest rolling damage", () -> {
            chestHitTick = player.serverLevel().getGameTime();
            int from = settled.size();
            check("chest first hit accepted", hurt(ModDamageTypes.MAGIC, 10), "");
            close("first ten damage uses the full five-second denominator", dummy.recentDps(), 2);
            check("chest same-tick hit accepted", hurt(ModDamageTypes.MAGIC, 5), "");
            close("same-tick hits accumulate", dummy.recentDps(), 3);
            act("absorption", tag("Value", 4.0));
            check("chest absorption hit accepted", hurt(ModDamageTypes.MAGIC, 10), "");
            close("rolling DPS includes health and absorption", dummy.recentDps(), 5);
            close("rolling DPS matches the true hurt settlements", dummy.recentDps() * 5, settledSum(from));
            close("rolling hit absorbed four damage", summary().getDouble("Absorbed"), 4);
            act("stop");
            check("chest report stopped", !dummy.report().running(), summary());
            close("stopping the report preserves rolling DPS", dummy.recentDps(), 5);
            act("clear_report");
            check("chest report cleared", summary().getBoolean("Empty"), summary());
            close("clearing the report preserves rolling DPS", dummy.recentDps(), 5);
            act("absorption", tag("Value", 0.0));
            var copy = ContentEntities.TRAINING_DUMMY.get().create(player.serverLevel());
            copy.load(dummy.saveWithoutId(new CompoundTag()));
            close("reload clears transient rolling DPS", copy.recentDps(), 0);
        });
        probe("chest-window");
        waitFor("rolling window tick 99", () -> {
            long age = player.serverLevel().getGameTime() - chestHitTick;
            if (age < 99) return false;
            close("rolling sample checked at tick 99", age, 99);
            close("rolling damage remains at tick 99", dummy.recentDps(), 5);
            return true;
        });
        once("rolling window tick 100", () -> {
            close("rolling sample checked at tick 100", player.serverLevel().getGameTime() - chestHitTick, 100);
            close("rolling damage expires at tick 100", dummy.recentDps(), 0);
            CompoundTag timing = tag("Timed", true);
            timing.putInt("Seconds", 1);
            act("timing", timing);
            check("chest timed hit accepted", hurt(ModDamageTypes.MAGIC, 10), "");
            chestHitTick = player.serverLevel().getGameTime();
            close("timed report begins with two rolling DPS", dummy.recentDps(), 2);
        });
        waitFor("timed report leaves rolling window", () -> {
            if (player.serverLevel().getGameTime() - chestHitTick < 20) return false;
            check("chest timed report ended", !dummy.report().running(), summary());
            close("timed report ending preserves rolling DPS", dummy.recentDps(), 2);
            act("clear_report");
            close("clearing an ended report preserves rolling DPS", dummy.recentDps(), 2);
            return true;
        });
        once("chest finite setup", () -> {
            dummy.discard();
            dummy = spawn(SPOT);
            probeId = dummy.getId();
            act("rule", rule("invulnerability", true));
            act("rule", rule("sustained", false));
            CompoundTag health = tag("Id", "minecraft:generic.max_health");
            health.putDouble("Value", 120);
            act("attr_set", health);
            check("chest finite hit accepted", hurt(ModDamageTypes.MAGIC, 30), "");
            close("finite damage updates logical health", Vitality.getLogicalHealth(dummy), 90);
            close("finite max health is 120", dummy.getMaxHealth(), 120);
            close("finite recent DPS is six", dummy.recentDps(), 6);
        });
        probe("chest-active");
        once("chest armor and healing", () -> {
            dummy.heal(5);
            close("healing updates logical health", Vitality.getLogicalHealth(dummy), 95);
            close("healing leaves rolling damage unchanged", dummy.recentDps(), 6);
            equipChestArmor();
        });
        probe("chest-armored");
        once("chest side setup", () -> {
            player.teleportTo(-1.25, -60, 2.35);
            player.setYRot(-39); player.setXRot(11);
        });
        probe("chest-side");
        once("chest scale 1.5 setup", () -> scaledChestSetup(1.5));
        probe("chest-large");
        once("chest scale 0.65 setup", () -> scaledChestSetup(0.65));
        probe("chest-small");
        once("complete", () -> done = true);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index + " " + steps.get(index).name(), false, error);
            LogUtils.getLogger().error("Dummy smoke server", error);
            done = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client timeout");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(13L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) return;
            if (!"gui".equals(probe) && !"settings-sync".equals(probe) && mc.screen != null) return;
            connected = true;
            if (probeId >= 0 && mc.level.getEntity(probeId) instanceof TrainingDummy watched)
                peakTilt = Math.max(peakTilt, Math.abs(watched.tiltX(1)) + Math.abs(watched.tiltZ(1)));
            if (probe != null) runProbe(mc);
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error);
            LogUtils.getLogger().error("Dummy smoke client", error);
            finish(mc);
        }
    }

    private void runProbe(Minecraft mc) {
        mc.player.setYRot("topple".equals(probe) ? -90 : "chest-side".equals(probe) ? -39 : 0);
        mc.player.setXRot(switch (probe) {
            case "chest-side" -> 11;
            case "chest-large" -> 0;
            case "chest-small" -> 29;
            default -> probe.startsWith("chest-") ? 12 : 15;
        });
        probeTicks++;
        switch (probe) {
            case "chest-idle", "chest-window", "chest-active", "chest-armored", "chest-side", "chest-large", "chest-small" -> {
                if (probeTicks < 12 || !(mc.level.getEntity(probeId) instanceof TrainingDummy client)) return;
                boolean idle = probe.equals("chest-idle"), window = probe.equals("chest-window");
                boolean scaled = probe.equals("chest-large") || probe.equals("chest-small");
                boolean armored = probe.equals("chest-armored") || probe.equals("chest-side") || scaled;
                double dps = idle ? 0 : window ? 5 : 6;
                double health = idle || window ? 200 : armored && !scaled ? 95 : 90;
                check(probe + " renders without a menu", mc.screen == null, mc.screen);
                close(probe + " recent DPS synchronized without GUI", client.recentDps(), dps);
                close(probe + " logical health synchronized without GUI", Vitality.getLogicalHealth(client), health);
                close(probe + " max health synchronized without GUI", client.getMaxHealth(), idle || window ? 200 : 120);
                if (armored) check(probe + " chest armor reached the client",
                        client.getItemBySlot(EquipmentSlot.CHEST).is(Items.NETHERITE_CHESTPLATE), "");
                if (scaled) close(probe + " scale synchronized without GUI", client.getScale(), probe.equals("chest-large") ? 1.5 : 0.65);
                if (!window) shot(mc, "dummy-" + probe);
                probeTicks = 0;
                probe = null;
            }
            case "settings-sync" -> {
                if (!(mc.screen instanceof DummyScreen screen)) return;
                if (probeTicks == 1) {
                    screen.showTab(4);
                    mc.getSingleplayerServer().execute(() -> act("rule", rule("sustained", false)));
                } else if (probeTicks == 20) {
                    String expected = net.minecraft.network.chat.Component.translatable(
                            "gui.cube_magic_content.dummy.rule.finite").getString();
                    Button toggle = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                            .filter(b -> b.getMessage().getString().equals(expected)).findFirst().orElse(null);
                    check("server config refreshes existing toggle label", toggle != null, DummyClient.summary());
                    if (toggle != null) toggle.onPress();
                } else if (probeTicks == 40) {
                    check("toggle click uses latest authoritative value",
                            DummyClient.summary().getCompound("Config").getBoolean("Sustained"), DummyClient.summary());
                    mc.player.closeContainer();
                    probeTicks = 0;
                    probe = null;
                }
            }
            case "wobble" -> {
                if (!(mc.level.getEntity(probeId) instanceof TrainingDummy client)) return;
                if (probeTicks == 1) shot(mc, "dummy-wobble");
                if (probeTicks == 12) {
                    check("hit wobbles the dummy", peakTilt > 0.05f, peakTilt);
                    check("no red hurt flash", client.hurtTime == 0 && client.deathTime == 0, client.hurtTime);
                    float rest = Math.abs(client.tiltX(1)) + Math.abs(client.tiltZ(1));
                    check("wobble settles", rest < peakTilt, rest);
                    probeTicks = 0;
                    probe = null;
                }
            }
            case "topple" -> {
                if (!(mc.level.getEntity(probeId) instanceof TrainingDummy client)) return;
                if (client.deathTicks() >= 14) {
                    check("death topples without the red death tint", client.deathTime == 0, client.deathTime);
                    check("topples toward the push", client.fallZ() > 0.9f, client.fallX() + "," + client.fallZ());
                    shot(mc, "dummy-topple");
                    probeTicks = 0;
                    probe = null;
                }
            }
            default -> {
                if (!(mc.screen instanceof DummyScreen screen)) return;
                if (probeTicks % 10 == 1) {
                    screen.showTab(guiTab);
                } else if (probeTicks % 10 == 0) {
                    if (guiTab == 0) check("report summary reaches the client", !DummyClient.summary().isEmpty(), "");
                    if (guiTab == 2) check("equipment slots shown only on equipment tab",
                            screen.getMenu().slots.getFirst().isActive(), "");
                    shot(mc, "dummy-gui-" + guiTab);
                    if (++guiTab > 4) {
                        guiTab = 0;
                        probeTicks = 0;
                        mc.player.closeContainer();
                        probe = null;
                    }
                }
            }
        }
    }

    private void shot(Minecraft mc, String name) {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(name + ".png"));
        } catch (Exception e) {
            check("screenshot " + name, false, e);
        }
    }

    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.002, actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail));
        checks.add(result);
        LogUtils.getLogger().info("Dummy {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("dummy-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Dummy report", error); }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(); mc.stop();
    }
}
