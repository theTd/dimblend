package dimblend.band;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.api.BandTrainMarker;
import dimblend.api.BandTrainMarker.Marker;
import dimblend.api.BandTrainMarker.ScopedMarker;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class BandTrainScopedOverrideTest {
    private final UUID participant = UUID.randomUUID();
    private final UUID bystander = UUID.randomUUID();
    private final Marker chase = new Marker(9000, true);

    @AfterEach
    void clearMarker() {
        BandTrainMarker.clear();
    }

    @Test
    void rangeIsInclusiveAndParticipantsAreAnIndependentMatch() {
        Set<UUID> participants = new HashSet<>(Set.of(participant));
        ScopedMarker scoped = new ScopedMarker(chase, 8192, 10239, participants);
        participants.clear();
        assertTrue(scoped.appliesTo(participant, 2000));
        assertTrue(scoped.appliesTo(bystander, 8192));
        assertTrue(scoped.appliesTo(null, 10239));
        assertFalse(scoped.appliesTo(bystander, 8191.99));
        assertFalse(scoped.appliesTo(bystander, 10239.01));
        assertFalse(scoped.appliesTo(null, Double.NaN));
        assertFalse(new ScopedMarker(chase, Double.NEGATIVE_INFINITY, 10239, null)
                .appliesTo(bystander, 8192));
        assertTrue(new ScopedMarker(chase, Double.NaN, Double.NaN, Set.of(participant))
                .appliesTo(participant, Double.NaN));
    }

    @Test
    void scopedChaseAndLocalTrainResolveForDifferentPlayersInTheSameTick() {
        BandTrainMarker.setScopedOverride(new ScopedMarker(chase, 8192, 10239, Set.of(participant)));
        BandTrainPayload local = BandTrainSync.resolvePayload(BandTrainMarker.overrideFor(bystander, 100),
                Optional.of(new BandTrainMath.Selection(190, 170)), null);
        BandTrainPayload alert = BandTrainSync.resolvePayload(BandTrainMarker.overrideFor(participant, 9000),
                Optional.of(new BandTrainMath.Selection(9100, 9090)), null);
        assertEquals(new BandTrainPayload(190, 170, false), local);
        assertEquals(BandTrainPayload.at(9000, true), alert);
        assertEquals(BandTrainPayload.at(9000, false),
                BandTrainSync.resolvePayload(BandTrainMarker.overrideFor(bystander, 100), Optional.empty(), alert));
    }

    @Test
    void legacySetAndClearPreserveTheirContract() {
        Marker legacy = new Marker(42, false);
        BandTrainMarker.setOverride(legacy);
        BandTrainMarker.setScopedOverride(null);
        assertEquals(legacy, BandTrainMarker.overrideFor(bystander, 100));
        ScopedMarker scoped = new ScopedMarker(chase, 8192, 10239, null);
        BandTrainMarker.setScopedOverride(scoped);
        assertEquals(scoped, BandTrainMarker.scopedOverride());
        assertNull(BandTrainMarker.override());
        assertNull(BandTrainMarker.overrideFor(bystander, 100));
        BandTrainMarker.setOverride(legacy);
        assertNull(BandTrainMarker.scopedOverride());
        assertEquals(legacy, BandTrainMarker.override());
        BandTrainMarker.clear();
        assertNull(BandTrainMarker.overrideFor(bystander, 100));
        assertNull(BandTrainMarker.scopedOverride());
    }
}
