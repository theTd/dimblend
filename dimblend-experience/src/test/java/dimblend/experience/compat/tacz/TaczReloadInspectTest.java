package dimblend.experience.compat.tacz;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaczReloadInspectTest {

    private final TaczReloadInspect hud = new TaczReloadInspect();
    private final Object gun = new Object();

    @Test
    void idleGunOnlyShowsAmmoWhileInspecting() {
        hud.update(0, gun, "rifle", false, 0L);
        assertFalse(hud.shouldShowAmmoCount(0L, false));
        assertTrue(hud.shouldShowAmmoCount(1L, true));
        assertFalse(hud.shouldShowAmmoCount(2L, false));
    }

    @Test
    void reloadShowsAmmoThroughoutAndForExactlyThreeSecondsAfterItEnds() {
        hud.update(0, gun, "rifle", true, 10L);
        assertTrue(hud.shouldShowAmmoCount(10L, false));
        hud.update(0, gun, "rifle", true, 5000L);
        assertTrue(hud.shouldShowAmmoCount(5000L, false));

        hud.update(0, gun, "rifle", false, 5100L);
        hud.update(0, gun, "rifle", false, 6000L);
        assertTrue(hud.shouldShowAmmoCount(8099L, false));
        assertFalse(hud.shouldShowAmmoCount(8100L, false));
        assertTrue(hud.shouldShowAmmoCount(8100L, true));
    }

    @Test
    void anotherReloadRefreshesLingerWhenItEnds() {
        hud.update(0, gun, "rifle", true, 0L);
        hud.update(0, gun, "rifle", false, 500L);
        hud.update(0, gun, "rifle", true, 3000L);
        assertTrue(hud.shouldShowAmmoCount(3600L, false));

        hud.update(0, gun, "rifle", false, 4000L);
        assertTrue(hud.shouldShowAmmoCount(6999L, false));
        assertFalse(hud.shouldShowAmmoCount(7000L, false));
    }

    @Test
    void sameGunIdValuePreservesReloadAcrossStackUpdates() {
        hud.update(0, gun, new String("rifle"), true, 0L);
        hud.update(0, gun, new String("rifle"), true, 100L);
        assertTrue(hud.shouldShowAmmoCount(100L, false));
        hud.update(0, gun, new String("rifle"), false, 200L);
        assertTrue(hud.shouldShowAmmoCount(3199L, false));
    }

    @Test
    void switchingSlotsClearsReloadAndIgnoresStaleSyncUntilIdle() {
        hud.update(0, gun, "rifle", true, 10L);
        hud.update(1, gun, "rifle", true, 20L);
        hud.update(1, gun, "rifle", true, 50L);
        assertFalse(hud.shouldShowAmmoCount(50L, false));

        hud.update(1, gun, "rifle", false, 60L);
        assertFalse(hud.shouldShowAmmoCount(60L, false));
        hud.update(1, gun, "rifle", true, 70L);
        assertTrue(hud.shouldShowAmmoCount(70L, false));
    }

    @Test
    void switchingBackToSameGunInAnotherSlotDoesNotRestoreLinger() {
        hud.update(0, gun, "rifle", true, 10L);
        hud.update(0, gun, "rifle", false, 20L);
        hud.update(1, gun, "rifle", false, 30L);
        assertFalse(hud.shouldShowAmmoCount(30L, false));
        hud.update(0, gun, "rifle", false, 40L);
        assertFalse(hud.shouldShowAmmoCount(40L, false));
    }

    @Test
    void changingGunIdOrItemInSameSlotClearsLinger() {
        hud.update(0, gun, "rifle", true, 10L);
        hud.update(0, gun, "rifle", false, 20L);
        hud.update(0, gun, "shotgun", false, 30L);
        assertFalse(hud.shouldShowAmmoCount(30L, false));

        hud.update(0, gun, "shotgun", true, 40L);
        hud.update(0, gun, "shotgun", false, 50L);
        hud.update(0, new Object(), "shotgun", false, 60L);
        assertFalse(hud.shouldShowAmmoCount(60L, false));
    }

    @Test
    void emptyHandClearsStateAndDoesNotTransferStaleReloadBackToGun() {
        hud.update(0, gun, "rifle", true, 10L);
        hud.update(0, null, null, true, 20L);
        assertFalse(hud.shouldShowAmmoCount(20L, true));
        hud.update(0, gun, "rifle", true, 30L);
        assertFalse(hud.shouldShowAmmoCount(30L, false));
        hud.update(0, gun, "rifle", false, 40L);
        assertFalse(hud.shouldShowAmmoCount(40L, false));
    }

    @Test
    void resetClearsLingerAndAllowsFirstReloadSampleInNewSession() {
        hud.update(0, gun, "rifle", true, 10L);
        hud.update(0, gun, "rifle", false, 20L);
        hud.resetAll();
        hud.update(0, gun, "rifle", false, 30L);
        assertFalse(hud.shouldShowAmmoCount(30L, false));

        hud.resetAll();
        hud.update(1, gun, "rifle", true, 40L);
        assertTrue(hud.shouldShowAmmoCount(40L, false));

        hud.resetAll();
        assertFalse(hud.shouldShowAmmoCount(41L, true));
        hud.update(1, gun, "rifle", false, 42L);
        assertFalse(hud.shouldShowAmmoCount(42L, false));
    }

    @Test
    void inspectAnimationNameMatchesVariants() {
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect_empty"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("inspect_xmag"));
        assertTrue(TaczReloadInspect.isInspectAnimationName("INSPECT_TACTICAL"));
        assertFalse(TaczReloadInspect.isInspectAnimationName("reload_empty"));
        assertFalse(TaczReloadInspect.isInspectAnimationName("idle"));
        assertFalse(TaczReloadInspect.isInspectAnimationName(""));
        assertFalse(TaczReloadInspect.isInspectAnimationName(null));
    }

    @Test
    void hudPreservesFormattedAmmoWhenVisible() {
        assertEquals("---", TaczReloadInspect.formatAmmoCountForHud("030", false));
        assertEquals("030", TaczReloadInspect.formatAmmoCountForHud("030", true));
    }
}
