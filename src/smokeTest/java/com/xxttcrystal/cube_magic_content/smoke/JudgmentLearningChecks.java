package com.xxttcrystal.cube_magic_content.smoke;

import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageTransformEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModBlocks;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingUseTotemEvent;

/** Synchronous server-only learning cases, called by the single Lightning Judgment client fixture. */
public final class JudgmentLearningChecks {
    private static final ResourceLocation SPELL = ResourceLocation.parse("cube_magic_content:lightning_judgment");
    private static final ResourceLocation PARENT = ResourceLocation.parse("cube_magic_content:thunder_rush_fists");
    private static final ResourceLocation REQUIREMENT = ResourceLocation.parse("cube_magic_content:study/lightning_judgment");
    private static final String CRITERION = "lightning_totem_survival";

    @FunctionalInterface
    public interface Checker { void check(String name, boolean passed, Object actual); }

    private JudgmentLearningChecks() {}

    /** Run on the integrated server with the fixture's clean player; no client actions or second game launch. */
    public static void run(ServerPlayer player, Checker checks) {
        AdvancementHolder advancement = Objects.requireNonNull(player.server.getAdvancements().get(REQUIREMENT));
        var progress = player.getAdvancements().getOrStartProgress(advancement);
        boolean wasDone = Objects.requireNonNull(progress.getCriterion(CRITERION)).isDone();
        var savedKnowledge = SpellKnowledge.get(player);
        GameType savedMode = player.gameMode.getGameModeForPlayer();
        double savedHealth = Vitality.getLogicalHealth(player);
        float savedAbsorption = player.getAbsorptionAmount();
        Vec3 savedMotion = player.getDeltaMovement();
        boolean savedInvulnerable = player.isInvulnerable();
        int savedFrames = player.invulnerableTime;
        List<MobEffectInstance> savedEffects = player.getActiveEffects().stream().map(MobEffectInstance::new).toList();
        Map<EquipmentSlot, ItemStack> equipment = new LinkedHashMap<>();
        for (EquipmentSlot slot : EquipmentSlot.values()) equipment.put(slot, player.getItemBySlot(slot).copy());
        Map<Holder<Attribute>, Double> bases = new LinkedHashMap<>();
        var attributes = new ArrayList<>(ModAttributes.all().values());
        attributes.addAll(List.of(Attributes.MAX_HEALTH, Attributes.ARMOR, Attributes.ARMOR_TOUGHNESS,
                Attributes.MAX_ABSORPTION, Attributes.KNOCKBACK_RESISTANCE));
        for (var attribute : attributes) {
            var instance = player.getAttribute(attribute);
            if (instance != null) bases.put(attribute, instance.getBaseValue());
        }
        float[] finalDamage = {Float.NaN};
        boolean[] leaveFixtureAtZero = {false};
        Consumer<LivingDamageEvent.Post> post = event -> {
            if (event.getEntity() == player) finalDamage[0] = event.getNewDamage();
        };
        // Negative cases are allowed to reach die(), but the test player must remain reusable in this same world.
        Consumer<LivingDeathEvent> keepFixture = event -> {
            if (event.getEntity() == player) {
                event.setCanceled(true);
                if (!leaveFixtureAtZero[0]) player.setHealth(100);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, post);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, keepFixture);
        try {
            player.setGameMode(GameType.SURVIVAL);
            for (var slot : EquipmentSlot.values()) player.setItemSlot(slot, ItemStack.EMPTY);
            var entry = SpellStudy.server().entry(SPELL).orElseThrow();
            var parentEntry = SpellStudy.server().entry(PARENT).orElseThrow();
            checks.check("study: judgment is on the thunder page with fists prerequisite",
                    entry.page().equals(ResourceLocation.parse("cube_magic_content:thunder_punishment"))
                            && entry.parents().equals(List.of(PARENT)) && entry.requirement().orElseThrow().equals(REQUIREMENT), entry);
            checks.check("study: judgment is adjacent to fists",
                    Math.abs(entry.x() - parentEntry.x()) <= 2 && Math.abs(entry.y() - parentEntry.y()) <= 2, entry);

            DamageSource nativeLightning = player.damageSources().lightningBolt();
            DamageSource elementalLightning = DamageHelper.source(player.level(), ModDamageTypes.LIGHTNING);
            DamageSource generic = player.damageSources().generic();

            reset(player, advancement, finalDamage, true);
            boolean hit = player.hurt(nativeLightning, 12);
            checks.check("study: vanilla lightning over ten uses a totem and survives",
                    hit && player.isAlive() && player.getOffhandItem().isEmpty() && finalDamage[0] == 12, finalDamage[0]);
            checks.check("study: vanilla lightning and its own totem complete the requirement", done(player, advancement), done(player, advancement));

            reset(player, advancement, finalDamage, true);
            player.hurt(elementalLightning, 12);
            checks.check("study: elemental lightning over ten uses a totem and unlocks",
                    player.isAlive() && player.getOffhandItem().isEmpty() && done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            player.hurt(elementalLightning, 10);
            checks.check("study: exactly ten consumes a totem but does not unlock",
                    finalDamage[0] == 10 && player.getOffhandItem().isEmpty() && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            player.hurt(elementalLightning, 10.01F);
            checks.check("study: a fractional amount strictly above ten unlocks",
                    finalDamage[0] > 10 && done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            set(player, "lightning_damage_resistance", 0.5);
            player.hurt(elementalLightning, 20);
            checks.check("study: resistance reducing input twenty to final ten blocks learning",
                    finalDamage[0] == 10 && player.getOffhandItem().isEmpty() && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            player.getAttribute(Attributes.ARMOR).setBaseValue(20);
            player.hurt(elementalLightning, 12);
            checks.check("study: armor-reduced health damage rather than original input is checked",
                    finalDamage[0] > 0 && finalDamage[0] <= 10 && player.getOffhandItem().isEmpty()
                            && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            player.setAbsorptionAmount(10);
            player.hurt(elementalLightning, 15);
            checks.check("study: absorption is removed before the exclusive threshold is checked",
                    finalDamage[0] == 5 && player.getOffhandItem().isEmpty() && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            player.hurt(generic, 12);
            checks.check("study: non-lightning totem survival does not unlock",
                    player.isAlive() && player.getOffhandItem().isEmpty() && finalDamage[0] == 12
                            && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, false);
            player.setHealth(100);
            player.hurt(elementalLightning, 12);
            checks.check("study: nonlethal lightning over ten without a totem does not unlock",
                    player.isAlive() && finalDamage[0] == 12 && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, false);
            set(player, "critical_health", 100);
            player.hurt(elementalLightning, 12);
            checks.check("study: critical-health survival without a totem does not unlock",
                    player.isAlive() && Vitality.isCritical(player) && !done(player, advancement), Vitality.getLogicalHealth(player));

            reset(player, advancement, finalDamage, true);
            set(player, "critical_health", 100);
            player.hurt(elementalLightning, 12);
            checks.check("study: successful early totem protection before critical entry still unlocks",
                    player.isAlive() && !Vitality.isCritical(player) && player.getOffhandItem().isEmpty()
                            && finalDamage[0] == 12 && done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            Consumer<LivingIncomingDamageEvent> cancelHit = event -> {
                if (event.getEntity() == player) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, cancelHit);
            try { hit = player.hurt(elementalLightning, 12); }
            finally { NeoForge.EVENT_BUS.unregister(cancelHit); }
            checks.check("study: canceled incoming damage cannot consume a totem or unlock",
                    !hit && player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, true);
            Consumer<LivingUseTotemEvent> cancelTotem = event -> {
                if (event.getEntity() == player) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, cancelTotem);
            try { player.hurt(elementalLightning, 12); }
            finally { NeoForge.EVENT_BUS.unregister(cancelTotem); }
            checks.check("study: canceled totem event is not counted as successful protection",
                    player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && !done(player, advancement), finalDamage[0]);

            reset(player, advancement, finalDamage, false);
            player.setHealth(100);
            player.hurt(elementalLightning, 12);
            player.invulnerableTime = 0;
            player.setHealth(1);
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
            player.hurt(generic, 12);
            checks.check("study: lightning from an earlier call cannot pair with a later non-lightning totem",
                    player.isAlive() && player.getOffhandItem().isEmpty() && !done(player, advancement), done(player, advancement));

            reset(player, advancement, finalDamage, false);
            player.setHealth(100);
            boolean[] nested = {false};
            Consumer<LivingIncomingDamageEvent> nestedHit = event -> {
                if (event.getEntity() != player || event.getSource() != elementalLightning || nested[0]) return;
                nested[0] = true;
                player.setHealth(1);
                player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING));
                player.hurt(elementalLightning, 12);
                checks.check("study: nested same-source totem waits for the outer hurt result", !done(player, advancement), done(player, advancement));
                player.setHealth(100);
                player.invulnerableTime = 0;
            };
            NeoForge.EVENT_BUS.addListener(nestedHit);
            try { player.hurt(elementalLightning, 12); }
            finally { NeoForge.EVENT_BUS.unregister(nestedHit); }
            checks.check("study: nested same-source totem is committed after the surviving outer hurt",
                    nested[0] && player.isAlive() && done(player, advancement), done(player, advancement));

            reset(player, advancement, finalDamage, true);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
            DamageSource trueDamage = DamageHelper.source(player.level(), ModDamageTypes.TRUE);
            float[] secondaryAmount = {0.25F};
            Consumer<DamageTransformEvent> lethalSecondary = event -> {
                if (event.getEntity() == player && event.getOriginalSource() == elementalLightning)
                    event.addSecondaryDamage(trueDamage, secondaryAmount[0]);
            };
            NeoForge.EVENT_BUS.addListener(lethalSecondary);
            try { player.hurt(elementalLightning, 12); }
            finally { NeoForge.EVENT_BUS.unregister(lethalSecondary); }
            checks.check("study: surviving all components commits the primary lightning totem",
                    player.isAlive() && player.getOffhandItem().isEmpty() && done(player, advancement),
                    "health=" + Vitality.getLogicalHealth(player) + ", learned=" + done(player, advancement));

            reset(player, advancement, finalDamage, true);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
            secondaryAmount[0] = 9.99F;
            leaveFixtureAtZero[0] = true;
            NeoForge.EVENT_BUS.addListener(lethalSecondary);
            try { player.hurt(elementalLightning, 12); }
            finally {
                leaveFixtureAtZero[0] = false;
                NeoForge.EVENT_BUS.unregister(lethalSecondary);
            }
            checks.check("study: totem protection cannot unlock before a lethal secondary finishes",
                    !player.isAlive() && player.getOffhandItem().isEmpty() && !done(player, advancement),
                    "health=" + Vitality.getLogicalHealth(player) + ", learned=" + done(player, advancement));

            reset(player, advancement, finalDamage, true);
            Consumer<DamageTransformEvent> lethalTertiary = event -> {
                if (event.getEntity() != player || event.getOriginalSource() != generic) return;
                event.addSecondaryDamage(elementalLightning, 12);
                event.addSecondaryDamage(trueDamage, 9.99F);
            };
            leaveFixtureAtZero[0] = true;
            NeoForge.EVENT_BUS.addListener(lethalTertiary);
            try { player.hurt(generic, 0); }
            finally {
                leaveFixtureAtZero[0] = false;
                NeoForge.EVENT_BUS.unregister(lethalTertiary);
            }
            checks.check("study: a secondary lightning totem cannot unlock before lethal tertiary damage",
                    !player.isAlive() && player.getOffhandItem().isEmpty() && !done(player, advancement),
                    "health=" + Vitality.getLogicalHealth(player) + ", learned=" + done(player, advancement));

            reset(player, advancement, finalDamage, true);
            player.hurt(elementalLightning, 12);
            SpellKnowledge.forget(player, PARENT);
            SpellKnowledge.forget(player, SPELL);
            checks.check("study: completed survival requirement still needs Thunder Rush Fists",
                    done(player, advancement) && !SpellStudy.canLearn(player, SPELL), SpellStudy.canLearn(player, SPELL));
            BlockPos lectern = player.blockPosition().offset(1, 0, 0);
            var savedBlock = player.level().getBlockState(lectern);
            try {
                player.level().setBlockAndUpdate(lectern, ModBlocks.GOLDEN_LECTERN.get().defaultBlockState());
                ItemStack book = new ItemStack(ModItems.SPELL_CODEX.get());
                book.set(ModItems.SPELL.get(), SPELL);
                player.setItemInHand(InteractionHand.MAIN_HAND, book);
                var hitResult = new BlockHitResult(Vec3.atCenterOf(lectern), Direction.UP, lectern, false);
                player.gameMode.useItemOn(player, player.level(), book, InteractionHand.MAIN_HAND, hitResult);
                checks.check("study: real golden lectern refuses missing fists prerequisite", !SpellKnowledge.knows(player, SPELL), SpellKnowledge.knows(player, SPELL));
                SpellKnowledge.learn(player, PARENT, SpellKnowledge.LearnSource.API);
                checks.check("study: fists and survival together allow learning", SpellStudy.canLearn(player, SPELL), SpellStudy.canLearn(player, SPELL));
                player.gameMode.useItemOn(player, player.level(), book, InteractionHand.MAIN_HAND, hitResult);
                checks.check("study: real golden lectern teaches judgment once both conditions hold", SpellKnowledge.knows(player, SPELL), SpellKnowledge.knows(player, SPELL));
            } finally { player.level().setBlockAndUpdate(lectern, savedBlock); }
        } finally {
            NeoForge.EVENT_BUS.unregister(post);
            NeoForge.EVENT_BUS.unregister(keepFixture);
            player.removeAllEffects();
            bases.forEach((attribute, value) -> player.getAttribute(attribute).setBaseValue(value));
            equipment.forEach(player::setItemSlot);
            savedEffects.forEach(player::addEffect);
            player.setData(SpellKnowledge.ATTACHMENT, savedKnowledge);
            player.setHealth((float) savedHealth);
            player.setAbsorptionAmount(savedAbsorption);
            player.setDeltaMovement(savedMotion);
            player.invulnerableTime = savedFrames;
            player.setGameMode(savedMode);
            player.setInvulnerable(savedInvulnerable);
            if (wasDone) player.getAdvancements().award(advancement, CRITERION);
            else player.getAdvancements().revoke(advancement, CRITERION);
        }
    }

    private static void reset(ServerPlayer player, AdvancementHolder advancement, float[] finalDamage, boolean totem) {
        player.removeAllEffects();
        player.clearFire();
        player.setInvulnerable(false);
        player.invulnerableTime = 0;
        player.hurtTime = 0;
        for (var entry : ModAttributes.all().entrySet())
            player.getAttribute(entry.getValue()).setBaseValue(entry.getValue().value().getDefaultValue());
        player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        player.getAttribute(Attributes.MAX_ABSORPTION).setBaseValue(100);
        player.getAttribute(Attributes.ARMOR).setBaseValue(0);
        player.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0);
        player.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        player.setHealth(100);
        player.setAbsorptionAmount(0);
        player.setHealth(1);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setItemInHand(InteractionHand.OFF_HAND, totem ? new ItemStack(Items.TOTEM_OF_UNDYING) : ItemStack.EMPTY);
        player.getAdvancements().revoke(advancement, CRITERION);
        finalDamage[0] = Float.NaN;
    }

    private static boolean done(ServerPlayer player, AdvancementHolder advancement) {
        return player.getAdvancements().getOrStartProgress(advancement).isDone();
    }

    private static void set(ServerPlayer player, String path, double value) {
        player.getAttribute(ModAttributes.get(path)).setBaseValue(value);
    }
}
