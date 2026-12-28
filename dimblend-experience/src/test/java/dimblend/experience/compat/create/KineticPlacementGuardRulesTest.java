package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dimblend.experience.compat.create.KineticPlacementGuardRules.ScopeMode;

class KineticPlacementGuardRulesTest {

    @Test
    void activeModeIsLockedToAllKineticsExemptCreative() {
        assertEquals(ScopeMode.EXEMPT_CREATIVE, KineticPlacementGuardRules.ACTIVE_SCOPE_MODE);
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "create",
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "createaddition",
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "create_connected",
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertTrue(KineticPlacementGuardRules.isCreativeExempt(true, KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertFalse(KineticPlacementGuardRules.isCreativeExempt(false, KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertFalse(KineticPlacementGuardRules.shouldBreak(true, true, 32f, 32f, false, true,
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, true, 32f, 32f, false, true,
                KineticPlacementGuardRules.ACTIVE_SCOPE_MODE));
    }

    @Test
    void candidateScopeCoversCreateAndAddonsByDefault() {
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "create", ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "createaddition",
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "create_connected",
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertFalse(KineticPlacementGuardRules.isCandidateBlock(false, "create", ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
    }

    @Test
    void createOnlyScopeRejectsAddonKinetics() {
        assertTrue(KineticPlacementGuardRules.isCandidateBlock(true, "create", ScopeMode.CREATE_ONLY));
        assertFalse(KineticPlacementGuardRules.isCandidateBlock(true, "createaddition", ScopeMode.CREATE_ONLY));
        assertFalse(KineticPlacementGuardRules.isCandidateBlock(true, "create_connected", ScopeMode.CREATE_ONLY));
        assertFalse(KineticPlacementGuardRules.isCandidateBlock(false, "create", ScopeMode.CREATE_ONLY));
    }

    @Test
    void creativeOnlyExemptInExemptCreativeMode() {
        assertFalse(KineticPlacementGuardRules.isCreativeExempt(true, ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertFalse(KineticPlacementGuardRules.isCreativeExempt(true, ScopeMode.CREATE_ONLY));
        assertTrue(KineticPlacementGuardRules.isCreativeExempt(true, ScopeMode.EXEMPT_CREATIVE));
        assertFalse(KineticPlacementGuardRules.isCreativeExempt(false, ScopeMode.EXEMPT_CREATIVE));
    }

    @Test
    void inPlaceConversionsAreSkipped() {
        assertTrue(KineticPlacementGuardRules.isInPlaceConversion(true, false)); // wrench swap shaft->gearbox
        assertTrue(KineticPlacementGuardRules.isInPlaceConversion(true, true)); // casing encasing
        assertTrue(KineticPlacementGuardRules.isInPlaceConversion(false, true)); // same block
        assertFalse(KineticPlacementGuardRules.isInPlaceConversion(false, false)); // fresh placement
    }

    @Test
    void rotatingSeesOverstressedNetworks() {
        assertFalse(KineticPlacementGuardRules.isRotating(0f, 0f));
        assertTrue(KineticPlacementGuardRules.isRotating(32f, 0f));
        assertTrue(KineticPlacementGuardRules.isRotating(0f, 64f)); // overstressed: speed clamped to 0
        assertTrue(KineticPlacementGuardRules.isRotating(-16f, 0f));
    }

    @Test
    void standaloneGeneratorsAreSafe() {
        // water wheel / hand crank / creative motor placed alone: source, no spinning neighbour
        for (ScopeMode mode : ScopeMode.values()) {
            assertFalse(KineticPlacementGuardRules.shouldBreak(false, false, 32f, 32f, true, true, mode),
                    "standalone generator must not break in " + mode);
        }
    }

    @Test
    void standaloneGeneratorNextToSpinningNeighborBreaks() {
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, true, 32f, 32f, true, true,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertFalse(KineticPlacementGuardRules.shouldBreak(true, true, 32f, 32f, true, true,
                ScopeMode.EXEMPT_CREATIVE));
        assertTrue(KineticPlacementGuardRules.shouldBreak(true, true, 32f, 32f, true, true,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
    }

    @Test
    void shaftOrCogPlacedOntoSpinningNetworkBreaks() {
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, true, 32f, 32f, false, true,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        // overstressed live network: getSpeed()==0 but theoreticalSpeed!=0
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, true, 0f, 64f, false, true,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        // joined a network without direct spinning neighbour (indirect via cog/chain) -> non-source with source
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, false, 16f, 16f, false, true,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
    }

    @Test
    void orphanIdleKineticDoesNotBreak() {
        assertFalse(KineticPlacementGuardRules.shouldBreak(false, false, 0f, 0f, false, false,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
        assertFalse(KineticPlacementGuardRules.shouldBreak(false, true, 0f, 0f, false, false,
                ScopeMode.ALL_KINETICS_EXTERNAL_ONLY));
    }

    @Test
    void nonCandidateOrCreativeDoesNotBreakInCreateOnlyMode() {
        assertFalse(KineticPlacementGuardRules.isCandidateBlock(true, "createaddition", ScopeMode.CREATE_ONLY));
        assertTrue(KineticPlacementGuardRules.shouldBreak(false, true, 32f, 32f, false, true,
                ScopeMode.CREATE_ONLY));
    }
}