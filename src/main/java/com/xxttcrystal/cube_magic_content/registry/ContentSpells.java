package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.spell.FireballSpell;
import com.xxttcrystal.cube_magic_content.spell.GaleLightningSpell;
import com.xxttcrystal.cube_magic_content.spell.DomainSuppressionSpell;
import com.xxttcrystal.cube_magic_content.spell.MagicMissileSpell;
import com.xxttcrystal.cube_magic_content.spell.LifeBloomSpell;
import com.xxttcrystal.cube_magic_content.spell.HealingSpell;
import com.xxttcrystal.cube_magic_content.spell.LightningJudgmentSpell;
import com.xxttcrystal.cube_magic_content.spell.ThunderRushFistsSpell;
import com.xxttcrystal.cube_magic_content.spell.OrbitingSwordsSpell;
import com.xxttcrystal.cube_magic_content.spell.RippleSpell;
import com.xxttcrystal.cube_magic_content.spell.FireDomainSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellChain;
import com.xxttcrystal.cube_tale_magic_lib.registry.Spells;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Spells and spell chains of this mod, registered into the magic library's registries under our namespace. */
public final class ContentSpells {
    public static final DeferredRegister<Spell> SPELLS =
            DeferredRegister.create(Spells.REGISTRY_KEY, CubeMagicContent.MOD_ID);
    public static final DeferredRegister<SpellChain> CHAINS =
            DeferredRegister.create(Spells.CHAIN_REGISTRY_KEY, CubeMagicContent.MOD_ID);

    public static final DeferredHolder<Spell, Spell> EARTH_RIFT = SPELLS.register("earth_rift", com.xxttcrystal.cube_magic_content.spell.EarthRiftSpell::new);
    public static final DeferredHolder<Spell, Spell> EARTHQUAKE = SPELLS.register("earthquake", com.xxttcrystal.cube_magic_content.spell.EarthquakeSpell::new);

    /** 魔弹射击 */
    public static final DeferredHolder<Spell, Spell> MAGIC_MISSILE = SPELLS.register("magic_missile", MagicMissileSpell::new);
    /** 火球术 */
    public static final DeferredHolder<Spell, Spell> FIREBALL = SPELLS.register("fireball", FireballSpell::new);
    /** 生命绽放 */
    public static final DeferredHolder<Spell, Spell> LIFE_BLOOM = SPELLS.register("life_bloom", LifeBloomSpell::new);
    /** 治疗 */
    public static final DeferredHolder<Spell, Spell> HEALING = SPELLS.register("healing", HealingSpell::new);
    /** 雷电审判 */
    public static final DeferredHolder<Spell, Spell> LIGHTNING_JUDGMENT = SPELLS.register("lightning_judgment", LightningJudgmentSpell::new);
    /** 环绕飞剑 */
    public static final DeferredHolder<Spell, Spell> ORBITING_SWORDS =
            SPELLS.register("orbiting_swords", OrbitingSwordsSpell::new);
    /** 波纹 */
    public static final DeferredHolder<Spell, Spell> RIPPLE = SPELLS.register("ripple", RippleSpell::new);
    /** 领域压制 */
    public static final DeferredHolder<Spell, Spell> DOMAIN_SUPPRESSION =
            SPELLS.register("domain_suppression", DomainSuppressionSpell::new);
    /** 烈火领域; one registered spell with two persisted forms. */
    public static final DeferredHolder<Spell, Spell> FIRE_DOMAIN =
            SPELLS.register("fire_domain", FireDomainSpell::new);
    /** 奔雷连拳 */
    public static final DeferredHolder<Spell, Spell> THUNDER_RUSH_FISTS =
            SPELLS.register("thunder_rush_fists", ThunderRushFistsSpell::new);
    /** 疾风掣电: the same registered spell resolves both stages of its chain. */
    public static final DeferredHolder<Spell, Spell> GALE_LIGHTNING =
            SPELLS.register("gale_lightning", GaleLightningSpell::new);
    public static final DeferredHolder<SpellChain, SpellChain> GALE_LIGHTNING_CHAIN =
            CHAINS.register("gale_lightning", () -> SpellChain.builder().head(GALE_LIGHTNING)
                    .thenManual(GALE_LIGHTNING, GaleLightningSpell.WINDOW)
                    .maxSegments(GaleLightningSpell.SEGMENTS).manaPerSegment().build());
    /** 奔雷连拳 five punches, each recast by the player 0.05 to 1 s after the previous; same ID as the spell. */
    public static final DeferredHolder<SpellChain, SpellChain> THUNDER_RUSH_FISTS_CHAIN =
            CHAINS.register("thunder_rush_fists", () -> {
                var builder = SpellChain.builder().head(THUNDER_RUSH_FISTS);
                for (int i = 1; i < ThunderRushFistsSpell.SEGMENTS; i++)
                    builder.thenManual(THUNDER_RUSH_FISTS, ThunderRushFistsSpell.MIN_INTERVAL, ThunderRushFistsSpell.WINDOW);
                return builder.maxSegments(ThunderRushFistsSpell.SEGMENTS).build();
            });

    public static final DeferredHolder<Spell, com.xxttcrystal.cube_magic_content.spell.DragonRoarSpell> DRAGON_ROAR =
            SPELLS.register("dragon_roar", com.xxttcrystal.cube_magic_content.spell.DragonRoarSpell::new);

    public static final DeferredHolder<Spell, com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell> DRAGON_MOMENTUM =
            SPELLS.register("dragon_momentum", com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell::new);
    public static final DeferredHolder<SpellChain, SpellChain> DRAGON_MOMENTUM_CHAIN =
            CHAINS.register("dragon_momentum", () -> SpellChain.builder().head(DRAGON_MOMENTUM)
                    .thenManual(DRAGON_MOMENTUM, com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell.WINDOW_TICKS)
                    .thenManual(DRAGON_MOMENTUM, com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell.WINDOW_TICKS)
                    .maxSegments(3).build());

    public static final DeferredHolder<Spell, com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell> BLADE_ASSASSINATION =
            SPELLS.register("blade_assassination", com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell::new);

    public static final DeferredHolder<Spell, com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell> DRAGON_POWER =
            SPELLS.register("dragon_power", com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell::new);

    private ContentSpells() {}

    public static void register(IEventBus modEventBus) {
        SPELLS.register(modEventBus);
        CHAINS.register(modEventBus);
    }
}
