package dimblend.experience.tuning;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class TuningSignBitTest {
    @Test
    void snapshotProtocolIsFortyAfterTheBatch1228FuelCellOption() {
        // The snapshot carries one value per option, so the wire length changed when OBSERVER_BLAZE_RADIUS was
        // added (v28), when STATION_CARRIAGE_LIMIT was (v29), when the four radio knobs left for the
        // jukebox screen (v30), and when the eight Dragon Chase options arrived (v31); v32 only widened the
        // identifier limit to 64, v33 added the ninth Dragon Chase option (nest keep-away distance), v34 added
        // the tenth (the HUD's random End-region reveal switch), v35 removed the brake sound speed threshold
        // (batch 1204 moved the one-shot rule into TrainBrakeSoundState), and v36 appends the trailing
        // requestId plus registers the TuningBatchEditPayload: any client still speaking an older version
        // would mis-decode the tail of the snapshot and be rejected. v37 drops deadman_radius (it never had
        // a reader) and appends deadman_grace_seconds + shear_pin_recipes at the tail. v38 appends
        // fishing_abundance at the tail (batch 1218). v39 appends kill_feed_global at the tail (batch 1219).
        // v40 appends fuel_cell_extra_loss at the tail (batch 1228 Item 6).
        // v41 appends alternator_idle_drain_fe_per_sec at the tail (batch 1231b).
        // v42 appends gunshot_loudness_percent at the tail (batch 0102b).
        assertEquals("42", TuningNetwork.PROTOCOL_VERSION);
        assertNull(TuningOption.byId("brake_sound_speed_threshold"),
                "the retired brake sound speed threshold must not come back on the wire");
        assertNull(TuningOption.byId("deadman_radius"),
                "the unattended radius never had a reader; the pure Sable mount replaced it");
        for (var option : TuningOption.values()) {
            assertTrue(option.id().length() <= TuningOption.MAX_ID_LENGTH, option.id());
        }
        assertTrue(TuningOption.values().length <= Long.SIZE, "the availability mask is a long");
        assertTrue(TuningOption.OBSERVER_BLAZE_RADIUS.ordinal() < Long.SIZE);
        assertTrue(TuningOption.STATION_CARRIAGE_LIMIT.ordinal() < Long.SIZE);
        assertTrue(TuningOption.DRAGON_CHASE_KEEP_AWAY_DISTANCE.ordinal() < Long.SIZE,
                "the last Dragon Chase option still fits the availability mask");
        assertTrue(TuningOption.DRAGON_CHASE_REVEAL_END_REGION.ordinal() < Long.SIZE,
                "the newest Dragon Chase option still fits the availability mask");
        assertTrue(TuningOption.DEADMAN_GRACE_SECONDS.ordinal() < Long.SIZE,
                "the unattended grace option still fits the availability mask");
        assertTrue(TuningOption.SHEAR_PIN_RECIPES.ordinal() < Long.SIZE,
                "the shear-pin recipe switch still fits the availability mask");
        assertTrue(TuningOption.FISHING_ABUNDANCE.ordinal() < Long.SIZE,
                "the batch-1218 fishing abundance switch still fits the availability mask");
        assertTrue(TuningOption.KILL_FEED_GLOBAL.ordinal() < Long.SIZE,
                "the batch-1219 global kill-feed switch still fits the availability mask");
        assertTrue(TuningOption.FUEL_CELL_EXTRA_LOSS.ordinal() < Long.SIZE,
                "the batch-1228 fuel-cell extra loss option still fits the availability mask");
        assertTrue(TuningOption.ALTERNATOR_IDLE_DRAIN_FE_PER_SEC.ordinal() < Long.SIZE,
                "the batch-1231b alternator self-discharge rate option still fits the availability mask");
        assertTrue(TuningOption.GUNSHOT_LOUDNESS_PERCENT.ordinal() < Long.SIZE,
                "the batch-0102b TaCZ gunshot loudness multiplier option still fits the availability mask");
        assertEquals(59, TuningOption.values().length, "the availability mask still has room below 64 bits");
    }

    @Test
    void everyAvailabilityBitIsIndependentIncludingOptionsBeyondThirtyTwo() {
        assertTrue(TuningOption.values().length <= Long.SIZE);
        assertTrue(TuningOption.values().length > Integer.SIZE,
                "more than 32 options: the availability mask must go past the int boundary");
        // Removing BRAKE_SOUND_SPEED_THRESHOLD shifted ordinals down, so pin the property (something sits at
        // ordinal >= 32) instead of hardcoding which option happens to land there.
        assertTrue(TuningOption.values()[TuningOption.values().length - 1].ordinal() >= Integer.SIZE,
                "the last option's ordinal must reach the high bits of the availability mask");
        for (var enabled : TuningOption.values()) {
            var snapshot = new TuningSnapshotPayload(false, false, 1L << enabled.ordinal(),
                    Arrays.stream(TuningOption.values()).map(TuningOption::defaultValue).toList(), "", "");
            for (var option : TuningOption.values()) {
                assertEquals(option == enabled, snapshot.available(option), enabled + " aliases " + option);
            }
        }
    }

    @Test
    void snapshotRoundTripPreservesHighBitsAndEveryValue() {
        long mask = (1L << TuningOption.COPPER_SINK_INFINITE.ordinal())
                | (1L << TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.ordinal())
                | (1L << TuningOption.SABLE_HEADLIGHT_OCCLUSION.ordinal());
        var original = new TuningSnapshotPayload(true, true, mask,
                Arrays.stream(TuningOption.values()).map(TuningOption::defaultValue).toList(), "sable_headlight_fog_samples", "saved", 7);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TuningSnapshotPayload.STREAM_CODEC.encode(buffer, original);
            var decoded = TuningSnapshotPayload.STREAM_CODEC.decode(buffer);
            assertEquals(original, decoded);
            assertEquals(7, decoded.requestId(), "the v37 ack correlation id must survive the round trip");
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
    }

    @Test
    void legacySixArgumentSnapshotConstructionStillMeansRequestIdZero() {
        var six = new TuningSnapshotPayload(false, true, 0L,
                Arrays.stream(TuningOption.values()).map(TuningOption::defaultValue).toList(), "", "saved");
        assertEquals(0, six.requestId(), "broadcast/login/open snapshots carry no correlation id");
    }

    @Test
    void everyOptionIdentifierRoundTripsThroughBothPayloadCodecs() {
        var values = Arrays.stream(TuningOption.values()).map(TuningOption::defaultValue).toList();
        var identifiers = new java.util.ArrayList<String>();
        for (var option : TuningOption.values()) {
            identifiers.add(option.id());
        }
        identifiers.add("");
        for (var identifier : identifiers) {
            var editBuffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                var edit = new TuningEditPayload(identifier,
                        TuningOption.byId(identifier) == null ? 0.0D : TuningOption.byId(identifier).defaultValue());
                TuningEditPayload.STREAM_CODEC.encode(editBuffer, edit);
                assertEquals(edit, TuningEditPayload.STREAM_CODEC.decode(editBuffer));
                assertFalse(editBuffer.isReadable());
            } finally {
                editBuffer.release();
            }

            var snapshotBuffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                var snapshot = new TuningSnapshotPayload(false, true, 0L, values, identifier, "saved");
                TuningSnapshotPayload.STREAM_CODEC.encode(snapshotBuffer, snapshot);
                assertEquals(snapshot, TuningSnapshotPayload.STREAM_CODEC.decode(snapshotBuffer));
                assertFalse(snapshotBuffer.isReadable());
            } finally {
                snapshotBuffer.release();
            }
        }
    }

    @Test
    void headlightsHaveExperienceOwnershipAndTheRequestedSteps() {
        for (var option : TuningOption.values()) {
            if (!option.headlight()) continue;
            assertEquals(TuningOption.Section.SABLE, option.section());
            assertFalse(option.sable(), "headlights must not be routed into Sable's physics config");
            assertTrue(option.isValid(option.defaultValue()));
        }
        assertEquals(0.5, TuningOption.SABLE_HEADLIGHT_RANGE.step());
        assertTrue(TuningOption.SABLE_HEADLIGHT_RANGE.isValid(24.5));
        assertFalse(TuningOption.SABLE_HEADLIGHT_RANGE.isValid(24.1));
        assertEquals(0.05, TuningOption.SABLE_HEADLIGHT_INTENSITY.step());
        assertTrue(TuningOption.SABLE_HEADLIGHT_INTENSITY.isValid(1.05));
        assertFalse(TuningOption.SABLE_HEADLIGHT_INTENSITY.isValid(1.01));
        assertFalse(TuningOption.SABLE_HEADLIGHT_ANGLE.isValid(50.5));
        assertTrue(TuningOption.SABLE_HEADLIGHT_FOG.isCheckbox());
        assertEquals(1.0, TuningOption.SABLE_HEADLIGHT_FOG.defaultValue());
        assertEquals(0.35, TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.defaultValue());
        assertEquals(0.01, TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.step());
        assertTrue(TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.isValid(0));
        assertTrue(TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.isValid(2));
        assertFalse(TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.isValid(2.01));
        assertFalse(TuningOption.SABLE_HEADLIGHT_FOG_DENSITY.isValid(0.355));
        assertEquals(8, TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.defaultValue());
        assertEquals(1, TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.step());
        assertTrue(TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.isValid(4));
        assertTrue(TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.isValid(24));
        assertFalse(TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.isValid(3));
        assertFalse(TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.isValid(25));
        assertFalse(TuningOption.SABLE_HEADLIGHT_FOG_SAMPLES.isValid(8.5));
        assertTrue(TuningOption.SABLE_HEADLIGHT_OCCLUSION.isCheckbox());
        assertEquals(1.0, TuningOption.SABLE_HEADLIGHT_OCCLUSION.defaultValue());
        assertTrue(TuningOption.SABLE_HEADLIGHT_OCCLUSION.headlight());
    }
}
