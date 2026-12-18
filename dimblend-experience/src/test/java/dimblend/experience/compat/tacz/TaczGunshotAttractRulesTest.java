package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.tacz.TaczGunshotAttractRules.Action;
import org.junit.jupiter.api.Test;

/**
 * Pure rules of the TaCZ gunshot mob attraction (batch 1219): radius derivation / clamping, inner
 * aggro ring, cooldown + per-tick budget gates, target-override eligibility and the per-mob action
 * decision. No world, no entities, no TaCZ classes needed.
 */
class TaczGunshotAttractRulesTest {

    @Test
    void constantsMatchTheAgreedBudget() {
        assertEquals(64.0D, TaczGunshotAttractRules.DEFAULT_SOUND_DISTANCE);
        assertEquals(16.0D, TaczGunshotAttractRules.SILENCED_FALLBACK_DISTANCE);
        assertEquals(8.0D, TaczGunshotAttractRules.MIN_ATTRACT_RADIUS);
        assertEquals(96.0D, TaczGunshotAttractRules.MAX_ATTRACT_RADIUS);
        assertEquals(0.40D, TaczGunshotAttractRules.INNER_AGGRO_RATIO);
        assertEquals(24.0D, TaczGunshotAttractRules.INNER_AGGRO_MAX_RADIUS);
        assertEquals(10L, TaczGunshotAttractRules.SHOOTER_COOLDOWN_TICKS);
        assertEquals(20L, TaczGunshotAttractRules.GAME_EVENT_COOLDOWN_TICKS);
        assertEquals(4, TaczGunshotAttractRules.MAX_SCANS_PER_TICK);
        assertEquals(16, TaczGunshotAttractRules.MAX_MOBS_PER_SCAN);
        assertEquals(1.15D, TaczGunshotAttractRules.INVESTIGATE_SPEED);
        assertNotNull(Action.valueOf("AGGRO"));
        assertNotNull(Action.valueOf("INVESTIGATE"));
        assertNotNull(Action.valueOf("SKIP"));
    }

    @Test
    void clampRadiusBoundsAndTreatsNaNAsTheFloor() {
        assertEquals(64.0D, TaczGunshotAttractRules.clampRadius(64.0D));
        assertEquals(8.0D, TaczGunshotAttractRules.clampRadius(8.0D));
        assertEquals(96.0D, TaczGunshotAttractRules.clampRadius(96.0D));
        assertEquals(8.0D, TaczGunshotAttractRules.clampRadius(0.0D));
        assertEquals(8.0D, TaczGunshotAttractRules.clampRadius(-30.0D));
        assertEquals(96.0D, TaczGunshotAttractRules.clampRadius(1000.0D));
        assertEquals(8.0D, TaczGunshotAttractRules.clampRadius(Double.NaN));
        assertEquals(96.0D, TaczGunshotAttractRules.clampRadius(Double.POSITIVE_INFINITY));
        assertEquals(8.0D, TaczGunshotAttractRules.clampRadius(Double.NEGATIVE_INFINITY));
    }

    @Test
    void resolveRadiusUsesTaczSoundDistanceFirstThenFallsBackBySilencer() {
        // TaCZ already folds attachments into soundDistance: default 64, silenced guns ~16.
        assertEquals(64.0D, TaczGunshotAttractRules.resolveRadius(64, false));
        assertEquals(16.0D, TaczGunshotAttractRules.resolveRadius(16, true));
        // Clamp still applies to whatever TaCZ reports.
        assertEquals(96.0D, TaczGunshotAttractRules.resolveRadius(512, false));
        assertEquals(8.0D, TaczGunshotAttractRules.resolveRadius(4, true));
        // Unavailable / non-positive soundDistance: fall back on the silenced flag.
        assertEquals(64.0D, TaczGunshotAttractRules.resolveRadius(0, false));
        assertEquals(16.0D, TaczGunshotAttractRules.resolveRadius(0, true));
        assertEquals(64.0D, TaczGunshotAttractRules.resolveRadius(-1, false));
        assertEquals(16.0D, TaczGunshotAttractRules.resolveRadius(-1, true));
    }

    @Test
    void innerAggroRadiusIsFortyPercentCappedAtTwentyFour() {
        // 64 -> min(25.6, 24) = 24
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(64.0D), 1.0E-9D);
        // 16 (silenced) -> 6.4
        assertEquals(6.4D, TaczGunshotAttractRules.innerAggroRadius(16.0D), 1.0E-9D);
        // 60 -> exactly 24; 96 -> still 24 (cap)
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(60.0D), 1.0E-9D);
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(96.0D), 1.0E-9D);
        // 20 -> 8
        assertEquals(8.0D, TaczGunshotAttractRules.innerAggroRadius(20.0D), 1.0E-9D);
        // The input is clamped first: below MIN (8) behaves like 8 -> 3.2, above MAX like 96 -> 24.
        assertEquals(3.2D, TaczGunshotAttractRules.innerAggroRadius(1.0D), 1.0E-9D);
        assertEquals(24.0D, TaczGunshotAttractRules.innerAggroRadius(1000.0D), 1.0E-9D);
    }

    @Test
    void perShooterScanCooldownGatesUntilTenTicksHavePassed() {
        assertTrue(TaczGunshotAttractRules.isScanReady(0L, 0L, false), "never scanned: first shot always scans");
        assertTrue(TaczGunshotAttractRules.isScanReady(100L, 0L, false), "hasScanned flag is authoritative");
        assertFalse(TaczGunshotAttractRules.isScanReady(100L, 100L, true), "same tick: cooldown");
        assertFalse(TaczGunshotAttractRules.isScanReady(109L, 100L, true), "9 ticks later: still cooling down");
        assertTrue(TaczGunshotAttractRules.isScanReady(110L, 100L, true), "10 ticks later: ready again");
        assertTrue(TaczGunshotAttractRules.isScanReady(111L, 100L, true));
    }

    @Test
    void globalScanBudgetAllowsFourScansPerServerTick() {
        assertTrue(TaczGunshotAttractRules.hasScanBudget(0));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(1));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(2));
        assertTrue(TaczGunshotAttractRules.hasScanBudget(3));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(4));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(5));
        assertFalse(TaczGunshotAttractRules.hasScanBudget(100));
    }

    @Test
    void gameEventVibrationCooldownGatesUntilTwentyTicksHavePassed() {
        assertTrue(TaczGunshotAttractRules.isGameEventReady(0L, 0L, false));
        assertFalse(TaczGunshotAttractRules.isGameEventReady(119L, 100L, true));
        assertTrue(TaczGunshotAttractRules.isGameEventReady(120L, 100L, true));
        assertTrue(TaczGunshotAttractRules.isGameEventReady(200L, 100L, true));
    }

    @Test
    void mayOverrideTargetNeverStealsAMobFromACloserLivingPlayer() {
        // No living target at all -> free to pick a target.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(false, false, false, 0.0D, 10.0D));
        // Target is already the shooter -> never an "override" question (caller skips it anyway).
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, true, true, 3.0D, 10.0D));
        // Targeted player is strictly closer than the shooter -> never steal.
        assertFalse(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 5.0D, 10.0D));
        // Targeted player is the same distance or farther -> allowed to switch to the shooter.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 10.0D, 10.0D));
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, true, 15.0D, 10.0D));
        // Non-player target (golem, another mob) is never a protected player target.
        assertTrue(TaczGunshotAttractRules.mayOverrideTarget(true, false, false, 1.0D, 10.0D));
    }

    @Test
    void innerRingWithLineOfSightAggrosAndOuterRingInvestigates() {
        // Inner ring (24 for radius 64), LOS, idle -> AGGRO.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                20.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Exactly at the inner radius boundary still aggro (<=).
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                24.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Just outside the inner ring (25) -> INVESTIGATE even with LOS.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                25.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        // Inner ring but no LOS -> INVESTIGATE.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                20.0D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
        // Outer ring, idle -> INVESTIGATE.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                63.9D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
        // Exactly at the outer radius boundary still reacts (<=).
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                64.0D, 64.0D, true, false, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void beyondRadiusOrNaNIsAlwaysSkipped() {
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                64.1D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                500.0D, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                Double.NaN, 64.0D, true, true, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void mobAlreadyTargetingTheShooterOrABusyMobIsLeftAlone() {
        // Already chasing the shooter: nothing to (re)set.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, true, true, 5.0D));
        // Busy with a farther player: the closer shooter may take over inside the inner ring with LOS.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, false, true, 30.0D));
        // Busy with a closer player: never stolen, even point-blank with LOS.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, true, true, true, false, true, 3.0D));
        // Busy with a non-player target outside the inner ring: do not pull it away to investigate.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                40.0D, 64.0D, true, false, true, false, false, 2.0D));
        // Busy with a non-player target inside the inner ring with LOS: may switch to the shooter.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                10.0D, 64.0D, true, true, true, false, false, 2.0D));
    }

    @Test
    void silencerShrinksBothRings() {
        double radius = TaczGunshotAttractRules.resolveRadius(16, true);
        assertEquals(16.0D, radius);
        double inner = TaczGunshotAttractRules.innerAggroRadius(radius);
        assertEquals(6.4D, inner, 1.0E-9D);
        // 10 blocks away with LOS: outside the 6.4 inner ring -> investigate only.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                10.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
        // 6 blocks away with LOS -> aggro.
        assertEquals(Action.AGGRO, TaczGunshotAttractRules.decideAction(
                6.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
        // 20 blocks away: out of the silenced radius -> skip.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                20.0D, radius, true, true, false, false, false, Double.MAX_VALUE));
    }

    @Test
    void crossSpaceOrBrainDrivenMobsCanOnlyInvestigateNeverAggro() {
        // canAggro == false models (a) a mob in the other Sable coordinate space and
        // (b) brain-driven mobs (piglin/hoglin/zoglin/breeze) where Mob#setTarget is ignored.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, false, true, false, false, false, Double.MAX_VALUE));
        // Even point-blank with the caller passing lineOfSight=true, no AGGRO without canAggro.
        assertEquals(Action.INVESTIGATE, TaczGunshotAttractRules.decideAction(
                1.0D, 64.0D, false, true, false, false, false, Double.MAX_VALUE));
        // A busy cross-space mob is not redirected either.
        assertEquals(Action.SKIP, TaczGunshotAttractRules.decideAction(
                5.0D, 64.0D, false, true, true, false, false, 3.0D));
    }

    @Test
    void capMobCountBoundsPerScanWork() {
        assertEquals(0, TaczGunshotAttractRules.capMobCount(0));
        assertEquals(0, TaczGunshotAttractRules.capMobCount(-5));
        assertEquals(1, TaczGunshotAttractRules.capMobCount(1));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(16));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(17));
        assertEquals(16, TaczGunshotAttractRules.capMobCount(1000));
    }
}