package dimblend.experience.compat.tacz.killfeed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Pure formatting rules of the global kill-feed broadcast (batch 1219). They mirror the upstream
 * {@code tacz_kill_feed} 1.0.0 {@code KillFeedLogic#accept} text/colour layout character-for-character
 * (see the javadoc on {@link KillFeedRules}).
 */
class KillFeedRulesTest {

    private static final ResourceLocation AK_ID = ResourceLocation.fromNamespaceAndPath("tacz", "ak47");

    @Test
    void separatorMatchesUpstreamHeadshotAndPlainText() {
        assertEquals(" [HEADSHOT] ", KillFeedRules.separator(true, true));
        assertEquals("  >  ", KillFeedRules.separator(true, false),
                "headshot with showHeadshots off falls back to the plain '  >  ' text");
        assertEquals("  >  ", KillFeedRules.separator(false, true));
        assertEquals("  >  ", KillFeedRules.separator(false, false));
    }

    @Test
    void separatorColourOnlyLooksAtHeadshot() {
        assertEquals(ChatFormatting.GOLD, KillFeedRules.separatorColor(true));
        assertEquals(ChatFormatting.DARK_GRAY, KillFeedRules.separatorColor(false));
    }

    @Test
    void attackerColourIsAquaOnlyForTheKillerThemselves() {
        assertEquals(ChatFormatting.AQUA, KillFeedRules.attackerColor(true));
        assertEquals(ChatFormatting.WHITE, KillFeedRules.attackerColor(false));
    }

    @Test
    void distanceTextHasTwoLeadingSpacesAndTheMetreSuffix() {
        assertEquals("  23m", KillFeedRules.distanceText(23));
        assertEquals("  0m", KillFeedRules.distanceText(0));
        assertEquals("  128m", KillFeedRules.distanceText(128));
    }

    @Test
    void victimVisibilityFollowsUpstreamFeedConfigFilters() {
        assertTrue(KillFeedRules.shouldShow(true, true, true));
        assertFalse(KillFeedRules.shouldShow(true, false, true), "player victim needs showPlayerKills");
        assertTrue(KillFeedRules.shouldShow(true, true, false));
        assertFalse(KillFeedRules.shouldShow(false, true, false), "mob victim needs showMobKills");
        assertTrue(KillFeedRules.shouldShow(false, false, true));
        assertFalse(KillFeedRules.shouldShow(false, false, false));
    }

    @Test
    void weaponNameUsesTranslationKeyOrFallsBackToTheGunIdPath() {
        Component translated = KillFeedRules.weaponName(AK_ID, "gun.tacz.ak47");
        assertEquals(Component.translatable("gun.tacz.ak47"), translated);

        Component literal = KillFeedRules.weaponName(AK_ID, null);
        assertEquals(Component.literal("ak47"), literal, "missing key falls back to gunId.getPath()");

        assertEquals(Component.literal("ak47"), KillFeedRules.weaponName(AK_ID, ""));
        assertEquals(Component.literal("ak47"), KillFeedRules.weaponName(AK_ID, null));
    }

    @Test
    void buildLineReproducesUpstreamTextForAFullLine() {
        Component attacker = Component.literal("Steve");
        Component victim = Component.literal("Zombie");
        Component weapon = Component.literal("AK-47");

        MutableComponent line = KillFeedRules.buildLine(
                attacker, false, victim, false, true, weapon, true, 23, true);

        assertEquals("Steve  >  Zombie  [AK-47]  23m", line.getString());
        assertEquals(ChatFormatting.WHITE.getColor(), line.getStyle().getColor().getValue(),
                "root (attacker name) carries the attacker colour");
    }

    @Test
    void buildLineStylesEverySegmentLikeUpstream() {
        Component attacker = Component.literal("Steve");
        Component victim = Component.literal("Zombie");
        Component weapon = Component.literal("AK-47");

        // Self kill, headshot with showHeadshots on, weapon + distance shown.
        MutableComponent line = KillFeedRules.buildLine(
                attacker, true, victim, true, true, weapon, true, 12, true);

        assertEquals(ChatFormatting.AQUA.getColor(), line.getStyle().getColor().getValue());
        assertEquals("Steve", line.getString().substring(0, 5));

        var siblings = line.getSiblings();
        // [0] separator, [1] victim, [2] "  [", [3] weapon, [4] "]", [5] distance
        assertEquals(6, siblings.size());
        assertEquals(KillFeedRules.HEADSHOT_SEPARATOR, siblings.get(0).getString());
        assertEquals(ChatFormatting.GOLD.getColor(), siblings.get(0).getStyle().getColor().getValue());

        assertEquals("Zombie", siblings.get(1).getString());
        assertEquals(ChatFormatting.RED.getColor(), siblings.get(1).getStyle().getColor().getValue());

        assertEquals(KillFeedRules.WEAPON_PREFIX, siblings.get(2).getString());
        assertEquals(ChatFormatting.DARK_GRAY.getColor(), siblings.get(2).getStyle().getColor().getValue());
        assertEquals("AK-47", siblings.get(3).getString());
        assertEquals(ChatFormatting.GRAY.getColor(), siblings.get(3).getStyle().getColor().getValue());
        assertEquals(KillFeedRules.WEAPON_SUFFIX, siblings.get(4).getString());
        assertEquals(ChatFormatting.DARK_GRAY.getColor(), siblings.get(4).getStyle().getColor().getValue());
        assertEquals("  12m", siblings.get(5).getString());
        assertEquals(ChatFormatting.DARK_GRAY.getColor(), siblings.get(5).getStyle().getColor().getValue());

        assertEquals("Steve [HEADSHOT] Zombie  [AK-47]  12m", line.getString());
    }

    @Test
    void headshotWithoutShowHeadshotsKeepsTheGoldPlainSeparator() {
        // Upstream quirk faithfully kept: the separator text depends on showHeadshots, but the
        // colour only depends on isHeadShot, so a hidden headshot shows a GOLD "  >  ".
        MutableComponent line = KillFeedRules.buildLine(
                Component.literal("Steve"), false, Component.literal("Zombie"),
                true, false, null, false, 0, false);
        assertEquals("Steve  >  Zombie", line.getString());
        var siblings = line.getSiblings();
        assertEquals(2, siblings.size());
        assertEquals(KillFeedRules.NORMAL_SEPARATOR, siblings.get(0).getString());
        assertEquals(ChatFormatting.GOLD.getColor(), siblings.get(0).getStyle().getColor().getValue());
    }

    @Test
    void hiddenWeaponAndDistanceSectionsAreOmittedEntirely() {
        MutableComponent line = KillFeedRules.buildLine(
                Component.literal("Alex"), false, Component.literal("Skeleton"),
                false, true, Component.literal("M4"), false, 40, false);
        assertEquals("Alex  >  Skeleton", line.getString());
        assertEquals(2, line.getSiblings().size());
        assertFalse(line.getString().contains("["));
        assertFalse(line.getString().contains("m"));
    }

    @Test
    void buildLineNeverMutatesTheCallerComponents() {
        Component attacker = Component.literal("Steve");
        Component victim = Component.literal("Zombie");
        Component weapon = Component.literal("AK-47");

        KillFeedRules.buildLine(attacker, true, victim, true, true, weapon, true, 5, true);

        assertNull(attacker.getStyle().getColor(), "attacker name is copied before styling");
        assertNull(victim.getStyle().getColor(), "victim name is copied before styling");
        assertNull(weapon.getStyle().getColor(), "weapon name is copied before styling");
    }

    @Test
    void plainLineMatchesTheBuiltComponentText() {
        assertEquals("Steve  >  Zombie  [AK-47]  23m",
                KillFeedRules.plainLine("Steve", "Zombie", false, true, "AK-47", true, 23, true));
        assertEquals("Steve [HEADSHOT] Zombie  [AK-47]  23m",
                KillFeedRules.plainLine("Steve", "Zombie", true, true, "AK-47", true, 23, true));
        assertEquals("Steve  >  Zombie  23m",
                KillFeedRules.plainLine("Steve", "Zombie", true, false, "AK-47", false, 23, true));
        assertEquals("Steve  >  Zombie",
                KillFeedRules.plainLine("Steve", "Zombie", false, true, null, false, 23, false));
        // A null weapon text is skipped even when showWeapon is set.
        assertEquals("Steve  >  Zombie  5m",
                KillFeedRules.plainLine("Steve", "Zombie", false, true, null, true, 5, true));
    }

    @Test
    void plainLineAndBuiltLineAgreeOnEveryTextFlagCombination() {
        Component attacker = Component.literal("Steve");
        Component victim = Component.literal("Zombie");
        for (boolean headshot : new boolean[] {false, true}) {
            for (boolean showHeadshots : new boolean[] {false, true}) {
                for (boolean showWeapon : new boolean[] {false, true}) {
                    for (boolean showDistance : new boolean[] {false, true}) {
                        MutableComponent line = KillFeedRules.buildLine(attacker, false, victim,
                                headshot, showHeadshots, Component.literal("AK-47"), showWeapon, 23, showDistance);
                        String plain = KillFeedRules.plainLine("Steve", "Zombie", headshot, showHeadshots,
                                "AK-47", showWeapon, 23, showDistance);
                        assertEquals(plain, line.getString(),
                                "headshot=" + headshot + " showHeadshots=" + showHeadshots
                                        + " showWeapon=" + showWeapon + " showDistance=" + showDistance);
                    }
                }
            }
        }
    }

    @Test
    void translationKeyWeaponIsWrappedIntoTheBracketsAsATranslatableComponent() {
        Component attacker = Component.literal("Steve");
        Component victim = Component.literal("Zombie");
        Component weapon = KillFeedRules.weaponName(AK_ID, "gun.tacz.ak47");
        assertNotNull(weapon);

        MutableComponent line = KillFeedRules.buildLine(attacker, false, victim, false, true, weapon, true, 7, false);
        var siblings = line.getSiblings();
        assertEquals(5, siblings.size());
        assertEquals(ChatFormatting.GRAY.getColor(), siblings.get(3).getStyle().getColor().getValue());
        // Headless: the language table has no entry for our key, so the translatable string is the key.
        assertEquals("Steve  >  Zombie  [gun.tacz.ak47]", line.getString());
        assertTrue(line.getString().contains("  [gun.tacz.ak47]"), "unexpected line text: " + line.getString());
    }

    @Test
    void sentryTurretAttackersAreRecognisedByClassOrFakeProfileName() {
        assertTrue(KillFeedRules.isSentryTurretAttacker(
                "euphy.upo.sentrymechanicalarm.util.SentryFakePlayer$RobustFakePlayer", true, "Sentry_12_64_-33"));
        assertTrue(KillFeedRules.isSentryTurretAttacker(
                "euphy.upo.sentrymechanicalarm.util.SentryFakePlayer$RobustFakePlayer", false, "anything"),
                "RobustFakePlayer class name alone identifies a block turret");
        assertTrue(KillFeedRules.isSentryTurretAttacker(
                "euphy.upo.sentrymechanicalarm.content.SentryArmBlockEntity", false, null),
                "any class in the sentry package counts as a turret attacker");
        assertTrue(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "Sentry_12_64_-33"));
        assertTrue(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "SentryC_9876"),
                "contraption turrets use the SentryC_ counter name");
        assertTrue(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "Sentry_-1_0_2"));

        assertFalse(KillFeedRules.isSentryTurretAttacker("net.minecraft.world.entity.player.Player", false, "Steve"),
                "ordinary players must never be mistaken for turrets");
        assertFalse(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "Steve"));
        assertFalse(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "Sentry_12_64"),
                "three coordinates are required");
        assertFalse(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "SentryC_abc"));
        assertFalse(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", true, "SentryC_"));
        assertFalse(KillFeedRules.isSentryTurretAttacker("other.mod.FakePlayer", false, "Sentry_12_64_-33"),
                "the profile-name fallback only applies to fake players");
        assertFalse(KillFeedRules.isSentryTurretAttacker("euphy.upo.sentrymechanicalarm2.Other", true, "Bob"),
                "the package prefix must end at the package boundary");
        assertFalse(KillFeedRules.isSentryTurretAttacker(null, false, null));
        assertFalse(KillFeedRules.isSentryTurretAttacker(null, true, null));
    }

    @Test
    void turretKillReplacesOnlyTheAttackerSlotAndKeepsUpstreamLayout() {
        MutableComponent line = KillFeedRules.buildLine(
                Component.translatable(KillFeedRules.TURRET_KILL_KEY), false, Component.literal("Zombie"),
                false, true, Component.literal("AK-47"), true, 23, true);
        // Headless has no language table loaded, so the translatable renders as its key; the
        // client resolves the same key from the lang files to "炮塔击杀" / "炮塔擊殺" / "Turret Kill".
        assertEquals("killfeed.dimblend_experience.turret_kill  >  Zombie  [AK-47]  23m", line.getString());
        assertEquals(ChatFormatting.WHITE.getColor(), line.getStyle().getColor().getValue());
        assertEquals(6, line.getSiblings().size(), "turret kills keep the exact upstream segments");

        MutableComponent resolved = KillFeedRules.buildLine(
                Component.literal("炮塔击杀"), false, Component.literal("Zombie"),
                false, true, Component.literal("AK-47"), true, 23, true);
        assertEquals("炮塔击杀  >  Zombie  [AK-47]  23m", resolved.getString());
    }

    @Test
    void taczKillFeedGlobalBroadcastsTheTurretTranslationKey() throws Exception {
        String source = dimblend.experience.audit.MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/tacz/killfeed/TaczKillFeedGlobal.java");
        assertTrue(source.contains("Component.translatable(KillFeedRules.TURRET_KILL_KEY)"),
                "turret kills must broadcast the translatable key, not a pre-rendered server string");
        assertTrue(source.contains("attacker instanceof FakePlayer"),
                "the fake-player flag must come from NeoForge FakePlayer");
        assertTrue(source.contains("player.getGameProfile().getName()"),
                "the profile-name fallback must read the attacker GameProfile name");
    }

    @Test
    void turretKillLangKeyExistsInAllThreeLocales() throws Exception {
        String zhCn = dimblend.experience.audit.MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/zh_cn.json");
        String zhTw = dimblend.experience.audit.MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/zh_tw.json");
        String enUs = dimblend.experience.audit.MixinSourceContractSupport.readSource(
                "src/main/resources/assets/dimblend_experience/lang/en_us.json");
        String key = "\"killfeed.dimblend_experience.turret_kill\"";
        assertTrue(zhCn.contains(key + ": \"炮塔击杀\""), "zh_cn value");
        assertTrue(zhTw.contains(key + ": \"炮塔擊殺\""), "zh_tw value");
        assertTrue(enUs.contains(key + ": \"Turret Kill\""), "en_us value");
        assertFalse(enUs.contains("炮塔"), "en_us.json must stay free of CJK");
    }

    @Test
    void broadcastDistanceProjectsSableSubLevelPositionsToWorldSpace() throws Exception {
        // Sable 子层级（列车车厢）里的实体坐标在 level 内是 ~20480000 量级的子层级坐标，
        // 直接 distanceTo 会广播出几千万米的假距离；两方位置都必须先经 SableWorldPosition.project。
        String source = dimblend.experience.audit.MixinSourceContractSupport.readSource(
                "src/main/java/dimblend/experience/compat/tacz/killfeed/TaczKillFeedGlobal.java");
        assertTrue(source.contains("SableWorldPosition.project(level, attacker.position())"),
                "attacker position must be projected out of Sable sub-levels");
        assertTrue(source.contains("SableWorldPosition.project(victimLevel, victim.position())"),
                "victim position must be projected out of Sable sub-levels");
        assertFalse(source.contains("Math.round(attacker.distanceTo(victim))"),
                "raw sub-level distanceTo must be gone");
    }
}