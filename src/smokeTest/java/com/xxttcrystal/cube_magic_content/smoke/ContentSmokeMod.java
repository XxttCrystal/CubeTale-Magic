package com.xxttcrystal.cube_magic_content.smoke;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;

/** Dev-only smoke mod for the content spells; runs only with {@code -Dcmc.contentSmoke=true} or one of the focused {@code -Dcmc.*Smoke=true} flags. */
@Mod(value = ContentSmokeMod.ID, dist = Dist.CLIENT)
public final class ContentSmokeMod {
    public static final String ID = "cube_magic_content_smoke";

    public ContentSmokeMod(net.neoforged.bus.api.IEventBus modBus) {
        if (Boolean.getBoolean("cmc.contentSmoke")) new ContentSmokeClient();
        if (Boolean.getBoolean("cmc.bloomSmoke")) new BloomSmokeClient();
        if (Boolean.getBoolean("cmc.lifeBloomSmoke")) new LifeBloomSmokeClient();
        if (Boolean.getBoolean("cmc.domainSmoke")) new DomainSuppressionSmokeClient();
        if (Boolean.getBoolean("cmc.uiSmoke")) new UiTweaksSmokeClient();
        if (Boolean.getBoolean("cmc.observatoryDirectorySmoke")) new ObservatoryDirectorySmokeClient();
        if (Boolean.getBoolean("cmc.jeiSpellSmoke")) new JeiSpellSmokeClient();
        if (Boolean.getBoolean("cmc.dummySmoke")) new DummySmokeClient();
        if (Boolean.getBoolean("cmc.galeLightningSmoke")) new GaleLightningSmokeClient();
        if (Boolean.getBoolean("cmc.orbitingSwordsSmoke")) new OrbitingSwordsSmokeClient();
        if (Boolean.getBoolean("cmc.spellAnimationSmoke")) new SpellAnimationSmokeClient();
        if (Boolean.getBoolean("cmc.wetSmoke")) new WetSmokeClient();
        if (Boolean.getBoolean("cmc.healingSmoke")) new HealingSpellSmokeClient();
        if (Boolean.getBoolean("cmc.fireDomainSmoke")) new FireDomainSmokeClient();
        if (Boolean.getBoolean("cmc.lightningJudgmentSmoke")) new LightningJudgmentSmokeClient();
        if (Boolean.getBoolean("cmc.rippleSmoke")) {
            RippleSmokeClient.SPELLS.register(modBus);
            new RippleSmokeClient();
        }
    }
}
