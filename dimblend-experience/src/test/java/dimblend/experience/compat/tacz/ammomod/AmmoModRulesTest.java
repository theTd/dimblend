package dimblend.experience.compat.tacz.ammomod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

/** Ammo-mod rules and the saved attachment tags they operate on. */
class AmmoModRulesTest {

    @Test
    void whitelistContainsExactlyTheFiveDecidedIds() {
        assertEquals(List.of("tacz:ammo_mod_i", "tacz:ammo_mod_hp", "tacz:ammo_mod_he",
                "tacz:ammo_mod_slug", "tacz:ammo_mod_fmj"), AmmoModRules.AMMO_MOD_IDS);
        assertEquals(5, new HashSet<>(AmmoModRules.AMMO_MOD_IDS).size(), "IDs must be unique");
        for (String id : AmmoModRules.AMMO_MOD_IDS) {
            assertTrue(AmmoModRules.isAmmoModId(id), id);
        }
    }

    @Test
    void whitelistRejectsEverythingElse() {
        assertFalse(AmmoModRules.isAmmoModId(null));
        assertFalse(AmmoModRules.isAmmoModId(""));
        assertFalse(AmmoModRules.isAmmoModId("tacz:extended_mag_3"), "real expanded mag must not match");
        assertFalse(AmmoModRules.isAmmoModId("tacz:muzzle_silence"));
        assertFalse(AmmoModRules.isAmmoModId("tacz:ammo_mod_fmj_extra"), "prefix must not match");
        assertFalse(AmmoModRules.isAmmoModId("tacz:attachment"));
        assertFalse(AmmoModRules.isAmmoModId("ammo_mod_fmj"), "namespace is required");
        assertFalse(AmmoModRules.isAmmoModId(" tacz:ammo_mod_fmj"), "no implicit trim");
    }

    @Test
    void whitelistMatchIsCaseInsensitive() {
        assertTrue(AmmoModRules.isAmmoModId("TACZ:AMMO_MOD_FMJ"));
        assertTrue(AmmoModRules.isAmmoModId("Tacz:Ammo_Mod_Slug"));
    }

    @Test
    void anyAmmoModAcceptedNeedsAtLeastOneTagHit() {
        assertFalse(AmmoModRules.anyAmmoModAccepted(null));
        assertFalse(AmmoModRules.anyAmmoModAccepted(id -> false));
        assertTrue(AmmoModRules.anyAmmoModAccepted(AmmoModRules.ID_SLUG::equals), "shotguns allow only slug+he");
        assertTrue(AmmoModRules.anyAmmoModAccepted(id -> true));
    }

    @Test
    void installRequiresWhitelistAndTag() {
        assertTrue(AmmoModRules.canInstallIntoAmmoSlot(AmmoModRules.ID_HE, true));
        assertFalse(AmmoModRules.canInstallIntoAmmoSlot(AmmoModRules.ID_HE, false));
        assertFalse(AmmoModRules.canInstallIntoAmmoSlot("tacz:extended_mag_2", true));
        assertFalse(AmmoModRules.canInstallIntoAmmoSlot(null, true));
    }

    @Test
    void resolvePrefersIndependentKey() {
        AmmoModRules.Resolution resolution =
                AmmoModRules.resolve(AmmoModRules.ID_HP, AmmoModRules.ID_SLUG);
        assertEquals(AmmoModRules.Source.INDEPENDENT, resolution.source());
        assertEquals(AmmoModRules.ID_HP, resolution.id());
        assertTrue(resolution.present());
    }

    @Test
    void resolveFallsBackToLegacyOnlyForAmmoMods() {
        AmmoModRules.Resolution legacy =
                AmmoModRules.resolve(null, AmmoModRules.ID_SLUG);
        assertEquals(AmmoModRules.Source.LEGACY_EXTENDED_MAG, legacy.source());
        assertEquals(AmmoModRules.ID_SLUG, legacy.id());
        assertTrue(legacy.present());

        AmmoModRules.Resolution realMag = AmmoModRules.resolve("", "tacz:extended_mag_3");
        assertEquals(AmmoModRules.Source.NONE, realMag.source());
        assertNull(realMag.id());
        assertFalse(realMag.present());
    }

    @Test
    void resolveIsEmptyWhenNothingInstalled() {
        assertFalse(AmmoModRules.resolve(null, null).present());
        assertFalse(AmmoModRules.resolve("", "").present());
    }

    @Test
    void matchingAndDifferentLegacyIdsContributeOnlyTheEffectiveAmmoMod() {
        assertEquals(List.of(AmmoModRules.ID_HE), propertyAmmoMods(AmmoModRules.ID_HE, AmmoModRules.ID_HE));
        assertEquals(List.of(AmmoModRules.ID_HE), propertyAmmoMods(AmmoModRules.ID_HE, AmmoModRules.ID_FMJ));
        assertEquals(List.of(AmmoModRules.ID_HE), propertyAmmoMods(null, AmmoModRules.ID_HE));
        assertEquals(List.of(), propertyAmmoMods(null, "tacz:extended_mag_3"));
    }

    private static List<String> propertyAmmoMods(String independent, String legacy) {
        List<String> contributions = new ArrayList<>();
        if (!AmmoModRules.shouldHideFromMagSlot(legacy) && AmmoModRules.isAmmoModId(legacy)) {
            contributions.add(legacy);
        }
        String extraSlot = AmmoModRules.extraSlotIdFor(independent, legacy);
        if (extraSlot != null) {
            contributions.add(extraSlot);
        }
        return contributions;
    }

    @Test
    void installingRealMagMovesLegacyStackWithItsDurabilityIntact() {
        CompoundTag gun = new CompoundTag();
        CompoundTag legacy = savedAmmoMod(AmmoModRules.ID_HE, 749);
        gun.put(AmmoModRules.KEY_LEGACY_EXTENDED_MAG, legacy.copy());

        AmmoModStorage.moveLegacyForMagInstall(gun);
        assertEquals(legacy, gun.getCompound(AmmoModRules.KEY_AMMO_MOD));
        assertFalse(gun.contains(AmmoModRules.KEY_LEGACY_EXTENDED_MAG));

        CompoundTag newMag = savedAmmoMod("tacz:extended_mag_3", 6);
        gun.put(AmmoModRules.KEY_LEGACY_EXTENDED_MAG, newMag.copy());
        assertEquals(newMag, gun.getCompound(AmmoModRules.KEY_LEGACY_EXTENDED_MAG));
        assertEquals(legacy, gun.getCompound(AmmoModRules.KEY_AMMO_MOD));

        gun.put(AmmoModRules.KEY_LEGACY_EXTENDED_MAG, savedAmmoMod(AmmoModRules.ID_SLUG, 4));
        AmmoModStorage.moveLegacyForMagInstall(gun);
        assertEquals(legacy, gun.getCompound(AmmoModRules.KEY_AMMO_MOD));
        assertTrue(gun.contains(AmmoModRules.KEY_LEGACY_EXTENDED_MAG));
    }

    @Test
    void clearingEffectiveAmmoAlsoClearsShadowedLegacyButPreservesRealMag() {
        CompoundTag gun = new CompoundTag();
        gun.put(AmmoModRules.KEY_AMMO_MOD, savedAmmoMod(AmmoModRules.ID_HE, 749));
        gun.put(AmmoModRules.KEY_LEGACY_EXTENDED_MAG, savedAmmoMod(AmmoModRules.ID_FMJ, 36));
        AmmoModStorage.clearEffectiveTags(gun);
        assertTrue(gun.isEmpty());

        CompoundTag realMag = savedAmmoMod("tacz:extended_mag_3", 12);
        gun.put(AmmoModRules.KEY_LEGACY_EXTENDED_MAG, realMag.copy());
        gun.put(AmmoModRules.KEY_AMMO_MOD, savedAmmoMod(AmmoModRules.ID_HE, 749));
        AmmoModStorage.clearEffectiveTags(gun);
        assertEquals(realMag, gun.getCompound(AmmoModRules.KEY_LEGACY_EXTENDED_MAG));
        assertFalse(gun.contains(AmmoModRules.KEY_AMMO_MOD));
    }

    private static CompoundTag savedAmmoMod(String id, int damage) {
        CompoundTag stack = new CompoundTag();
        CompoundTag components = new CompoundTag();
        CompoundTag customData = new CompoundTag();
        customData.putString(AmmoModRules.TAG_ATTACHMENT_ID, id);
        components.put("minecraft:custom_data", customData);
        components.putInt(AmmoModRules.TAG_DAMAGE, damage);
        stack.put("components", components);
        stack.putInt("count", 1);
        return stack;
    }

    @Test
    void requestMustTargetTheSelectedHotbarSlot() {
        assertTrue(AmmoModRules.isSelectedGunSlot(0, 0));
        assertTrue(AmmoModRules.isSelectedGunSlot(8, 8));
        assertFalse(AmmoModRules.isSelectedGunSlot(0, 1));
        assertFalse(AmmoModRules.isSelectedGunSlot(-1, -1));
        assertFalse(AmmoModRules.isSelectedGunSlot(9, 9));
    }

    @Test
    void aStackedSourceNeedsASeparateFreeSlotForTheReplacedAmmoMod() {
        assertEquals(4, AmmoModRules.replacementSlot(4, 1, -1));
        assertEquals(20, AmmoModRules.replacementSlot(4, 2, 20));
        assertEquals(-1, AmmoModRules.replacementSlot(4, 2, -1));
    }

    @Test
    void unloadRequiresAnEmptyMainInventorySlot() {
        assertEquals(0, AmmoModRules.firstEmptyMainSlot(slot -> true));
        assertEquals(35, AmmoModRules.firstEmptyMainSlot(slot -> slot == 35));
        assertEquals(-1, AmmoModRules.firstEmptyMainSlot(slot -> slot >= 36));
    }

    @Test
    void unsupportedSlotAllowsInteractionOnlyToRemoveAnInstalledAmmoMod() {
        assertFalse(AmmoModRules.isAmmoSlotInteractive(false, false));
        assertTrue(AmmoModRules.isAmmoSlotInteractive(false, true));
        assertTrue(AmmoModRules.isAmmoSlotInteractive(true, false));
    }

    @Test
    void settleThe750thShotOnceAfterAllProjectilesAndSkipFailedShots() {
        CompoundTag gun = new CompoundTag();
        gun.put(AmmoModRules.KEY_AMMO_MOD, savedAmmoMod(AmmoModRules.ID_HE, 749));
        Runnable settle = () -> {
            int damage = gun.getCompound(AmmoModRules.KEY_AMMO_MOD).getCompound("components")
                    .getInt(AmmoModRules.TAG_DAMAGE);
            assertEquals(750, AmmoModRules.nextDurability(damage));
            AmmoModStorage.clearEffectiveTags(gun);
        };
        AmmoModRules.afterSuccessfulShot(true, false, settle);
        AmmoModRules.afterSuccessfulShot(false, true, settle);
        List<String> projectileEffects = new ArrayList<>();
        for (int pellet = 0; pellet < 3; pellet++) {
            projectileEffects.add(AmmoModStorage.savedAttachmentIdString(gun.getCompound(AmmoModRules.KEY_AMMO_MOD)));
        }
        AmmoModRules.afterSuccessfulShot(true, !projectileEffects.isEmpty(), settle);
        assertEquals(List.of(AmmoModRules.ID_HE, AmmoModRules.ID_HE, AmmoModRules.ID_HE), projectileEffects);
        assertFalse(gun.contains(AmmoModRules.KEY_AMMO_MOD));
    }

    @Test
    void ammoModGivesZeroMagCapacityButRealMagsKeepTheirs() {
        assertEquals(0, AmmoModRules.magExtendLevelFor(AmmoModRules.ID_FMJ, 3));
        assertEquals(0, AmmoModRules.magExtendLevelFor(AmmoModRules.ID_HE, 1));
        assertEquals(3, AmmoModRules.magExtendLevelFor("tacz:extended_mag_3", 3));
        assertEquals(1, AmmoModRules.magExtendLevelFor("tacz:extended_mag_1", 1));
        assertEquals(0, AmmoModRules.magExtendLevelFor("tacz:extended_mag_1", 0));
        assertEquals(0, AmmoModRules.magExtendLevelFor("tacz:extended_mag_1", -5));
        assertEquals(3, AmmoModRules.magExtendLevelFor("tacz:extended_mag_4", 9), "clamped to 3");
    }

    @Test
    void legacyAmmoModIsHiddenFromMagSlot() {
        assertTrue(AmmoModRules.shouldHideFromMagSlot(AmmoModRules.ID_SLUG));
        assertFalse(AmmoModRules.shouldHideFromMagSlot("tacz:extended_mag_2"));
        assertFalse(AmmoModRules.shouldHideFromMagSlot(null));
    }

    @Test
    void everyShotAddsOneAndBreaksAt750() {
        assertEquals(1, AmmoModRules.nextDurability(0));
        assertEquals(750, AmmoModRules.nextDurability(749));
        assertEquals(1, AmmoModRules.nextDurability(-3), "negative damage is clamped to 0");

        assertFalse(AmmoModRules.shouldBreak(0));
        assertFalse(AmmoModRules.shouldBreak(749));
        assertTrue(AmmoModRules.shouldBreak(750));
        assertTrue(AmmoModRules.shouldBreak(751));
        assertTrue(AmmoModRules.shouldBreak(1500), "legacy 1500-max saves break on the next shot");
    }

    @Test
    void maxDurabilityIs750OnlyForAmmoMods() {
        assertEquals(750, AmmoModRules.maxDurabilityFor(AmmoModRules.ID_I, 1500));
        assertEquals(1500, AmmoModRules.maxDurabilityFor("tacz:extended_mag_3", 1500));
        assertEquals(0, AmmoModRules.maxDurabilityFor(null, 0));
        assertEquals(750, AmmoModRules.MAX_DURABILITY);
    }

    @Test
    void capacityTooltipLinesAreRecognised() {
        assertTrue(AmmoModRules.isCapacityLineKey("tooltip.tacz.attachment.extended_mag_level_1"));
        assertTrue(AmmoModRules.isCapacityLineKey("tooltip.tacz.attachment.extended_mag_level_2"));
        assertTrue(AmmoModRules.isCapacityLineKey("tooltip.tacz.attachment.extended_mag_level_3"));
        assertFalse(AmmoModRules.isCapacityLineKey("tooltip.tacz.attachment.extended_mag"));
        assertFalse(AmmoModRules.isCapacityLineKey("tacz.attachment.ammo_mod_fmj.desc"));
        assertFalse(AmmoModRules.isCapacityLineKey(null));
    }

    @Test
    void capacityLinesAreHiddenOnlyForAmmoMods() {
        assertTrue(AmmoModRules.shouldHideCapacityLines(AmmoModRules.ID_HE));
        assertFalse(AmmoModRules.shouldHideCapacityLines("tacz:extended_mag_1"));
        assertFalse(AmmoModRules.shouldHideCapacityLines(null));
    }

    @Test
    void shotgunCollapsesToSingleProjectileOnlyForSlugLikeAmmoMods() {
        assertTrue(AmmoModRules.shouldCollapseToSingleProjectile(AmmoModRules.ID_SLUG, true));
        assertTrue(AmmoModRules.shouldCollapseToSingleProjectile(AmmoModRules.ID_HE, true),
                "intrinsic/slug covers slug + he");
        assertFalse(AmmoModRules.shouldCollapseToSingleProjectile(AmmoModRules.ID_HE, false));
        assertFalse(AmmoModRules.shouldCollapseToSingleProjectile(AmmoModRules.ID_FMJ, false),
                "fmj is not in intrinsic/slug, keep multi projectile");
        assertFalse(AmmoModRules.shouldCollapseToSingleProjectile("tacz:extended_mag_3", true));
        assertFalse(AmmoModRules.shouldCollapseToSingleProjectile(null, true));
    }

    @Test
    void npbtKeysAndSlotGeometryAreStable() {
        assertEquals("AttachmentDimBlendAmmoMod", AmmoModRules.KEY_AMMO_MOD);
        assertEquals("AttachmentEXTENDED_MAG", AmmoModRules.KEY_LEGACY_EXTENDED_MAG);
        assertEquals("AttachmentId", AmmoModRules.TAG_ATTACHMENT_ID);
        assertEquals("minecraft:damage", AmmoModRules.TAG_DAMAGE);
        assertEquals("tacz:intrinsic/slug", AmmoModRules.SLUG_TAG);
        assertEquals("tooltip.tacz.attachment.ammo_mod", AmmoModRules.LANG_SLOT_NAME);
        assertEquals(18, AmmoModRules.SLOT_SIZE);
        assertEquals(138, AmmoModRules.SLOT_X_FROM_RIGHT);
        assertEquals(10, AmmoModRules.SLOT_Y);
        assertEquals(Set.of("tacz:ammo_mod_i", "tacz:ammo_mod_hp", "tacz:ammo_mod_he",
                "tacz:ammo_mod_slug", "tacz:ammo_mod_fmj"), Set.copyOf(AmmoModRules.AMMO_MOD_IDS));
    }
}
