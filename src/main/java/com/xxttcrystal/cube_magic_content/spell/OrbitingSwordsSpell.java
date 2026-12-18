package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.CompatibleEnchantments;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/** Three continuously orbiting swords; the summon owns its duration after the chant completes. */
public final class OrbitingSwordsSpell extends Spell {
    public static final int LIFE_TICKS = 200, HIT_INTERVAL = 10;
    public static final float RADIUS = 2, REACH = 4;
    public static final SpellFormula DAMAGE = ContentSpellScaling.output("metal", 8, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS);
    /** The main hand points skyward and twirls while chanting; on release both arms fling the swords outward. */
    public static final ResourceLocation CHANT_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "orbiting_swords_chant");
    public static final ResourceLocation CAST_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "orbiting_swords_cast");
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.SELF,
            SpellIndicator.circle(SpellIndicator.Anchor.CASTER, REACH, 0xB0E6E5BA));

    public OrbitingSwordsSpell() {
        // The registry base is the cost at level 1: 24 + 12 * 1 = 36.
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(20)
                .manaCost(36).manaCostPerLevel(10.8).cooldown(360)
                .primaryElement(ElementTypes.METAL.getKey()).rarity(SpellRarity.C).level(1, 9)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true))
                .sound(SpellPhase.CHANT_START, SpellSound.of(SoundEvents.ENCHANTMENT_TABLE_USE.getLocation()).volume(0.45f))
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.ARMOR_EQUIP_IRON.value().getLocation()).volume(0.7f))
                .animation(SpellPhase.CHANT_START, CHANT_ANIMATION).animation(SpellPhase.RESOLVE, CAST_ANIMATION)
                .build());
    }

    @Override public TargetRule targetRule() { return RULE; }
    @Override public List<SpellFormula> descriptionValues() { return List.of(DAMAGE); }

    public static int enchantmentCount(int spellLevel) { return 1 + (Math.clamp(spellLevel, 1, 9) - 1) / 3; }

    /** Only sword enchantments with an effect on these temporary attacks are selected. */
    public static ItemStack createSword(ServerLevel level, int spellLevel) {
        var registry = level.registryAccess().registryOrThrow(Registries.ENCHANTMENT);
        var pool = List.of(Enchantments.SHARPNESS, Enchantments.SMITE, Enchantments.BANE_OF_ARTHROPODS,
                Enchantments.KNOCKBACK, Enchantments.FIRE_ASPECT, Enchantments.LOOTING).stream()
                .map(registry::getHolderOrThrow).toList();
        var stack = new ItemStack(Items.IRON_SWORD);
        CompatibleEnchantments.enchantRandom(stack, pool, enchantmentCount(spellLevel),
                (Math.clamp(spellLevel, 1, 9) - 1) / 8.0, level.random);
        return stack;
    }

    @Override
    public void onResolve(SpellCastContext context) {
        var swords = ContentEntities.ORBITING_SWORDS.get().create(context.level());
        if (swords == null) throw new IllegalStateException("Could not create orbiting swords");
        swords.setPos(context.caster().position());
        swords.activate(context);
        context.level().addFreshEntity(swords);
    }
}
