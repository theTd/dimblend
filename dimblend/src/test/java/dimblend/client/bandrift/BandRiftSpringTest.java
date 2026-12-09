package dimblend.client.bandrift;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Curve and state contracts of the band-rift spring. Everything here is pure math, so the tests
 * pin the numbers the shader sees rather than any Minecraft behaviour.
 */
class BandRiftSpringTest {
    private static final double STEP = 1.0 / 60.0;

    private static void run(BandRiftSpring spring, double distance, double speed, double seconds) {
        int steps = Math.max(1, (int) Math.round(seconds / STEP));
        for (int i = 0; i < steps; i++) {
            spring.advance(distance, speed, STEP);
        }
    }

    @Test
    void sableSpringOpensTheBoxCentredFullSizeDoorWithThePlayerOutOfRange() {
        var spring = new BandRiftSpring(BandRiftSpring.SABLE);
        run(spring, 1.0, 0.0, 3.0);
        var box = new ClientForceLoadedSables.Box(1, 95, 99, 75, 5);
        var aperture = box.aperture(spring.openFactor(), spring.profile().apertureScale());
        assertEquals(1.0, aperture.open(), 0.01);
        assertEquals(BandRiftSpring.SABLE.apertureScale(), aperture.scale());
        // No track snapping: the hole is centred on the box (75, 5), not on the corridor (70, 0).
        assertEquals(75.0, aperture.centerY());
        assertEquals(5.0, aperture.centerZ());
    }

    @Test
    void sableReverseReusesThePlayerWindowAtFullDoorwaySize() {
        assertEquals("sable_reverse", BandRiftSpring.SABLE_REVERSE.id());
        assertEquals(44.0, BandRiftSpring.SABLE_REVERSE.farDistance(), 1.0E-9);
        assertEquals(16.0, BandRiftSpring.SABLE_REVERSE.openNearBase(), 1.0E-9);
        assertEquals(22.0, BandRiftSpring.SABLE_REVERSE.approachLeadMax(), 1.0E-9);
        assertEquals(1.0, BandRiftSpring.SABLE_REVERSE.apertureScale(), 1.0E-9);
        // Same window as the player, full-size doorway: the train loses the hole at the distance
        // a player would, instead of carrying it 88 blocks into the next band.
        assertEquals(BandRiftSpring.PLAYER.farDistance(), BandRiftSpring.SABLE_REVERSE.farDistance(), 1.0E-9);
        assertEquals(BandRiftSpring.PLAYER.openNearBase(), BandRiftSpring.SABLE_REVERSE.openNearBase(), 1.0E-9);
        assertEquals(BandRiftSpring.PLAYER.approachLeadMax(), BandRiftSpring.SABLE_REVERSE.approachLeadMax(), 1.0E-9);
        assertEquals(38.0, BandRiftSpring.openNear(BandRiftSpring.SABLE_REVERSE, 500.0), 1.0E-9,
                "16 + 22: the reverse lead is capped like the player's");

        BandRiftSpring reverse = new BandRiftSpring(BandRiftSpring.SABLE_REVERSE);
        run(reverse, 60.0, 0.0, 2.0);
        assertTrue(reverse.openFactor() < 0.01, "past the plane the 44-block window is shut at 60");

        BandRiftSpring approaching = new BandRiftSpring(BandRiftSpring.SABLE);
        run(approaching, 60.0, 0.0, 2.0);
        assertTrue(approaching.openFactor() > 0.1, "the approaching window still previews at 60");
    }

    @Test
    void teleportJumpReanchorsInsteadOfFiringTheBurst() {
        BandRiftSpring spring = new BandRiftSpring();
        assertFalse(spring.updateBurst(0.0, 100.0, STEP), "first sample only records the camera");
        assertTrue(spring.burstArmed());

        // A respawn jumps a thousand blocks *across* the plane in one frame: it crosses without
        // travelling through the seam, so no burst may fire and the sample re-anchors on the new
        // position.
        assertFalse(spring.updateBurst(1066.0, 100.0, STEP));
        assertTrue(spring.burstIntensity() < 0.001, "no spurious crossing burst");
        assertFalse(spring.burstArmed(), "the jump must not leave the pass armed");

        // Ordinary driving from the new anchor still arms and fires, so the guard cannot swallow
        // a real crossing: walking back 1066 -> 90 steps through the plane on the way.
        boolean fired = false;
        for (double x = 1065.0; x >= 90.0; x -= 1.0) {
            fired |= spring.updateBurst(x, 100.0, STEP);
        }
        assertTrue(fired, "a real crossing after the jump fires");
        assertTrue(spring.burstArmed(), "driving away from the plane re-armed the pass");
    }

    @Test
    void sableWindowHysteresisFlipsOnlyTwoBlocksPastThePlane() {
        double plane = 4096.5;
        // First frame of a box: decided purely by where it is, no hysteresis yet.
        assertTrue(BandRiftSpring.sableReverseWindow(false, true, plane + 0.01, plane));
        assertFalse(BandRiftSpring.sableReverseWindow(true, true, plane - 0.01, plane));
        assertFalse(BandRiftSpring.sableReverseWindow(true, true, plane, plane),
                "exactly on the plane is still the forward side");

        // Driving forward: nothing flips inside the ±2 band, everything flips just outside it.
        assertFalse(BandRiftSpring.sableReverseWindow(false, false, plane + 1.9, plane),
                "1.9 past the plane is still the 88-block window");
        assertTrue(BandRiftSpring.sableReverseWindow(false, false, plane + 2.1, plane),
                "2.1 past the plane swaps to the 44-block window");
        // Driving back: same band in the other direction.
        assertTrue(BandRiftSpring.sableReverseWindow(true, false, plane - 1.9, plane),
                "1.9 before the plane is still the 44-block window");
        assertFalse(BandRiftSpring.sableReverseWindow(true, false, plane - 2.1, plane),
                "2.1 before the plane swaps back to the 88-block window");
        // A box straddling the plane can never flip twice inside the band.
        assertTrue(BandRiftSpring.sableReverseWindow(true, false, plane + 1.9, plane));
        assertFalse(BandRiftSpring.sableReverseWindow(false, false, plane - 1.9, plane));
        assertEquals(2.0, BandRiftSpring.SABLE_SIDE_HYSTERESIS, 1.0E-9);
    }

    @Test
    void sableReverseIsAnIndependentSpringThatLatchesOnItsOwn() {
        assertNotEquals(BandRiftSpring.SABLE_REVERSE, BandRiftSpring.PLAYER);
        BandRiftSpring approaching = new BandRiftSpring(BandRiftSpring.SABLE);
        BandRiftSpring reverse = new BandRiftSpring(BandRiftSpring.SABLE_REVERSE);
        run(approaching, 20.0, 0.0, 1.5);
        run(reverse, 60.0, 0.0, 1.5);
        assertTrue(approaching.latched(), "the forward window still latches at 20");
        assertFalse(reverse.latched(), "the reverse spring cannot borrow the forward latch at 60");
        assertEquals(1.0, approaching.openFactor(), 0.01);
        assertTrue(reverse.openFactor() < 0.01, "the reverse window is shut at 60");
    }

    @Test
    void farDistanceClosesTheMembrane() {
        assertEquals(0.0, BandRiftSpring.target(44.0, 16.0, false), 1.0E-9);
        assertEquals(0.0, BandRiftSpring.target(200.0, 16.0, false), 1.0E-9);

        BandRiftSpring spring = new BandRiftSpring();
        run(spring, 60.0, 0.0, 2.0);
        assertTrue(spring.openFactor() < 0.01, "open at 60 blocks: " + spring.openFactor());
        assertFalse(spring.latched());
    }

    @Test
    void midDistanceHoldsThePreviewOpening() {
        double openNear = BandRiftSpring.openNear(0.0);
        double expected = 0.45 * BandRiftSpring.smoothstep(
                BandRiftSpring.FAR_DISTANCE, openNear, 25.0);
        assertEquals(expected, BandRiftSpring.target(25.0, openNear, false), 1.0E-9);
        assertTrue(expected > 0.0 && expected < 0.45, "the preview is a partial crack, was " + expected);

        BandRiftSpring spring = new BandRiftSpring();
        run(spring, 25.0, 0.0, 3.0);
        assertEquals(expected, spring.openFactor(), 0.01);
        assertFalse(spring.latched(), "25 blocks is outside the close-range latch (16 + 4.5)");
    }

    @Test
    void closeRangeLatchesFullyOpenAndReleasesPastTheHysteresis() {
        BandRiftSpring spring = new BandRiftSpring();
        run(spring, 10.0, 0.0, 1.5);
        assertTrue(spring.latched());
        assertEquals(1.0, spring.openFactor(), 0.01);

        // Still latched inside the release margin.
        spring.advance(15.0, 0.0, STEP);
        assertTrue(spring.latched(), "release only past openNear + 4.5");

        spring.advance(21.0, 0.0, STEP);
        assertFalse(spring.latched());

        run(spring, 21.0, 0.0, 2.0);
        double preview = 0.45 * BandRiftSpring.smoothstep(
                BandRiftSpring.FAR_DISTANCE, BandRiftSpring.openNear(0.0), 21.0);
        assertEquals(preview, spring.openFactor(), 0.02);
    }

    @Test
    void closingSpeedTearsTheMembraneEarly() {
        assertEquals(16.0, BandRiftSpring.openNear(0.0), 1.0E-9);
        assertEquals(16.0 + 1.35 * 8.0, BandRiftSpring.openNear(8.0), 1.0E-9);
        // The lead cap sits at 22, so 16 + 22 = 38 still leaves 6 blocks of closed curtain.
        assertEquals(38.0, BandRiftSpring.openNear(20.0), 1.0E-9);
        assertEquals(38.0, BandRiftSpring.openNear(500.0), 1.0E-9,
                "the lead is capped so openNear can never reach FAR_DISTANCE");
        assertTrue(BandRiftSpring.openNear(500.0) < BandRiftSpring.FAR_DISTANCE);

        BandRiftSpring standing = new BandRiftSpring();
        standing.advance(30.0, 0.0, STEP);
        assertFalse(standing.latched(), "30 blocks away at zero speed is only the preview");

        BandRiftSpring train = new BandRiftSpring();
        train.advance(30.0, 20.0, STEP);
        assertTrue(train.latched(), "a 20 m/s train starts tearing 38 blocks out");
        run(train, 30.0, 20.0, 1.0);
        assertTrue(train.openFactor() > 0.9);
    }

    @Test
    void sableProfileDoublesEveryDistanceAndNothingElse() {
        // A train crosses a boundary at 40-100 blocks/s, so its window has to be roughly twice
        // the player's or the doorway would already be shut by the time it arrives.
        assertEquals(88.0, BandRiftSpring.SABLE.farDistance(), 1.0E-9);
        assertEquals(32.0, BandRiftSpring.SABLE.openNearBase(), 1.0E-9);
        assertEquals(44.0, BandRiftSpring.SABLE.approachLeadMax(), 1.0E-9);
        assertEquals(2.0, BandRiftSpring.SABLE.farDistance() / BandRiftSpring.PLAYER.farDistance(), 1.0E-9);
        assertEquals(2.0, BandRiftSpring.SABLE.openNearBase() / BandRiftSpring.PLAYER.openNearBase(), 1.0E-9);
        // Aperture size is the other axis: the player gets a peephole, the train the real doorway.
        assertEquals(0.5, BandRiftSpring.PLAYER.apertureScale(), 1.0E-9);
        assertEquals(1.0, BandRiftSpring.SABLE.apertureScale(), 1.0E-9);
        // 32 + 44 = 76 < 88: even the fastest lead keeps 12 blocks of closed curtain.
        assertEquals(76.0, BandRiftSpring.openNear(BandRiftSpring.SABLE, 500.0), 1.0E-9);
        assertTrue(BandRiftSpring.openNear(BandRiftSpring.SABLE, 500.0)
                < BandRiftSpring.SABLE.farDistance());
        // The pre-D2 constants are the player's, so every older call site and test is unchanged.
        assertEquals(BandRiftSpring.PLAYER.farDistance(), BandRiftSpring.FAR_DISTANCE, 1.0E-9);
        assertEquals(BandRiftSpring.PLAYER.openNearBase(), BandRiftSpring.OPEN_NEAR_BASE, 1.0E-9);
        assertEquals(BandRiftSpring.PLAYER.approachLeadMax(), BandRiftSpring.APPROACH_LEAD_MAX, 1.0E-9);
    }

    @Test
    void theTrainOpensWhereThePlayerWouldStillSeeAClosedCurtain() {
        // 60 blocks out is past the player's 44-block curtain but well inside the train's 88.
        BandRiftSpring player = new BandRiftSpring();
        run(player, 60.0, 0.0, 3.0);
        assertTrue(player.openFactor() < 0.01, "player closed at 60: " + player.openFactor());

        BandRiftSpring sable = new BandRiftSpring(BandRiftSpring.SABLE);
        run(sable, 60.0, 0.0, 3.0);
        double expected = BandRiftSpring.PREVIEW_TARGET * BandRiftSpring.smoothstep(
                BandRiftSpring.SABLE.farDistance(), BandRiftSpring.SABLE.openNearBase(), 60.0);
        assertEquals(expected, sable.openFactor(), 0.01);
        assertTrue(sable.openFactor() > 0.1, "the train sees an open curtain here");
        assertFalse(sable.latched(), "still the preview band");
    }

    @Test
    void eachTriggerLatchesOnItsOwnCurve() {
        // Same distance, same approach: the player's lead is capped at 22 (38-block threshold),
        // the train's reaches 44 (76-block threshold).
        BandRiftSpring player = new BandRiftSpring();
        player.advance(70.0, 30.0, STEP);
        assertFalse(player.latched(), "70 blocks is far outside the player's latched band");

        BandRiftSpring sable = new BandRiftSpring(BandRiftSpring.SABLE);
        sable.advance(70.0, 30.0, STEP);
        assertTrue(sable.latched(), "70 < 32 + 40.5, so the train is already tearing");
        run(sable, 70.0, 30.0, 1.5);
        assertTrue(sable.openFactor() > 0.9);
    }

    @Test
    void profileRejectsACurveWhoseLeadSwallowsTheClosedBand() {
        assertThrows(IllegalArgumentException.class,
                () -> new BandRiftSpring.Profile("bad", 40.0, 16.0, 24.0, 1.0),
                "farDistance must stay above openNearBase + approachLeadMax");
        assertThrows(IllegalArgumentException.class,
                () -> new BandRiftSpring.Profile("bad", 44.0, 16.0, 28.0, 1.0));
    }

    @Test
    void defaultSpringIsThePlayerTrigger() {
        assertEquals(BandRiftSpring.PLAYER, new BandRiftSpring().profile());
        assertEquals(BandRiftSpring.PLAYER, new BandRiftSpring(null).profile(), "null is the player");
    }

    @Test
    void solidScaleRampsBetweenItsEdges() {
        assertEquals(0.0, BandRiftSpring.solidScale(0.0), 1.0E-9);
        assertEquals(0.0, BandRiftSpring.solidScale(0.42), 1.0E-9);
        assertEquals(1.0, BandRiftSpring.solidScale(0.98), 1.0E-9);
        assertEquals(1.0, BandRiftSpring.solidScale(1.0), 1.0E-9);
        double middle = BandRiftSpring.solidScale(0.70);
        assertTrue(middle > 0.0 && middle < 1.0, "0.70 -> " + middle);
        assertTrue(BandRiftSpring.solidScale(0.60) < BandRiftSpring.solidScale(0.80));
    }

    @Test
    void glitchDensityPeaksBeforeTheCoreTearsThenIsSuppressed() {
        assertEquals(0.0, BandRiftSpring.glitchDensity(0.0), 1.0E-9);
        double early = BandRiftSpring.glitchDensity(0.20);
        double peak = BandRiftSpring.glitchDensity(0.45);
        double late = BandRiftSpring.glitchDensity(0.95);
        assertTrue(peak <= BandRiftSpring.GLITCH_PEAK + 1.0E-9, "peak " + peak);
        assertTrue(peak > early, "holes appear before the core opens");
        assertTrue(peak > late, "the torn core suppresses the random holes");
        assertTrue(late >= 0.0);
    }

    @Test
    void carriageFadeRemovesTheMembraneBeforeItCanCutTheCabin() {
        assertEquals(0.0, BandRiftSpring.carriageFade(0.5, true, 40.0), 1.0E-9, "box straddles the plane");
        assertEquals(0.0, BandRiftSpring.carriageFade(0.0, false, 40.0), 1.0E-9, "camera inside the plane");
        assertEquals(1.0, BandRiftSpring.carriageFade(3.0, false, 40.0), 1.0E-9);
        assertEquals(0.0, BandRiftSpring.carriageFade(5.0, false, 0.4), 1.0E-9, "box almost touching");

        double cameraFade = BandRiftSpring.carriageFade(1.7, false, 40.0);
        assertTrue(cameraFade > 0.0 && cameraFade < 1.0, "camera fade " + cameraFade);

        double carriageFade = BandRiftSpring.carriageFade(5.0, false, 1.5);
        assertTrue(carriageFade > 0.0 && carriageFade < 1.0, "carriage fade " + carriageFade);

        assertNotEquals(0.0, BandRiftSpring.carriageFade(Double.POSITIVE_INFINITY, false, Double.POSITIVE_INFINITY));
    }

    @Test
    void burstFiresOncePerPassAndRearmsAfterSixBlocks() {
        BandRiftSpring spring = new BandRiftSpring();
        assertFalse(spring.updateBurst(0.0, 100.0, STEP), "first sample only records the camera");
        assertTrue(spring.burstArmed(), "0 vs 100 is far outside the re-arm window");

        assertFalse(spring.updateBurst(99.0, 100.0, STEP));
        assertTrue(spring.updateBurst(101.0, 100.0, STEP), "crossing the plane fires");
        assertTrue(spring.burstIntensity() > 0.99);
        assertTrue(spring.flashIntensity() > 0.99);
        assertFalse(spring.burstArmed());

        assertFalse(spring.updateBurst(103.0, 100.0, STEP), "same pass never re-fires");
        assertTrue(spring.burstIntensity() < 1.0);

        for (int i = 0; i < 120; i++) {
            spring.updateBurst(103.0, 100.0, STEP);
        }
        assertTrue(spring.burstIntensity() < 0.001, "burst decays in ~0.25 s, got " + spring.burstIntensity());
        assertTrue(spring.flashIntensity() < 0.001);

        // 3 blocks away does not re-arm; a full 10 away does.
        assertFalse(spring.updateBurst(97.0, 100.0, STEP));
        assertFalse(spring.burstArmed());
        spring.updateBurst(90.0, 100.0, STEP);
        assertTrue(spring.burstArmed());
        assertTrue(spring.updateBurst(101.0, 100.0, STEP), "second pass after re-arming fires again");
    }

    @Test
    void glitchBlitStopsAtThreePercentWhileTheFlashContinues() {
        assertTrue(BandRiftSpring.needsGlitchBlit(Math.nextUp(0.03)));
        assertFalse(BandRiftSpring.needsGlitchBlit(0.03));
        assertFalse(BandRiftSpring.needsGlitchBlit(Math.nextDown(0.03)));

        BandRiftSpring spring = new BandRiftSpring();
        spring.triggerBurst();
        for (int frame = 0; frame < 19; frame++) {
            spring.updateBurst(0.0, 0.0, 1.0 / 60.0);
        }
        assertFalse(BandRiftSpring.needsGlitchBlit(spring.burstIntensity()));
        assertTrue(spring.flashIntensity() > BandRiftSpring.FLASH_DRAW_CUTOFF);
    }

    @Test
    void fogBlendConvergesOnTheTargetAndIgnoresBrokenTimeSteps() {
        double value = 0.0;
        for (int i = 0; i < 80; i++) {
            value = BandRiftSpring.fogBlendStep(value, 1.0, 1.0 / 20.0);
        }
        assertEquals(1.0, value, 0.01, "4 s is over five time constants");

        assertEquals(0.25, BandRiftSpring.fogBlendStep(0.25, 1.0, 0.0), 1.0E-9);
        assertEquals(0.5, BandRiftSpring.fogBlendStep(Double.NaN, 0.5, 0.1), 1.0E-9);
        assertEquals(0.5, BandRiftSpring.fogBlendStep(0.5, Double.NaN, 0.1), 1.0E-9);
    }

    @Test
    void brokenTimeStepsCannotInjectEnergy() {
        assertEquals(0.0, BandRiftSpring.sanitizeDt(Double.NaN), 1.0E-12);
        assertEquals(0.0, BandRiftSpring.sanitizeDt(-1.0), 1.0E-12);
        assertEquals(0.0, BandRiftSpring.sanitizeDt(Double.POSITIVE_INFINITY), 1.0E-12);
        assertEquals(0.25, BandRiftSpring.sanitizeDt(30.0), 1.0E-12);

        BandRiftSpring spring = new BandRiftSpring();
        double before = spring.advance(10.0, 0.0, Double.NaN);
        assertEquals(0.0, before, 1.0E-12, "a NaN frame leaves the opening untouched");
        assertTrue(spring.latched(), "the latch is a distance decision, not a time one");

        run(spring, 10.0, 0.0, 3.0);
        assertEquals(1.0, spring.openFactor(), 0.01, "no overshoot past full open");
        assertEquals(0.0, spring.velocity(), 1.0E-6, "clamping at 1 kills the velocity");
    }
}
