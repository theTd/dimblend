package dimblend.experience.tuning;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Arrays;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class TuningSignBitTest {
    @Test
    void snapshotProtocolIsThirtyFiveAfterRemovingTheBrakeSoundSpeedThreshold() {
        // The snapshot carries one value per option, so the wire length changed when OBSERVER_BLAZE_RADIUS was
        // added (v28), when STATION_CARRIAGE_LIMIT was (v29), when the four radio knobs left for the
        // jukebox screen (v30), and when the eight Dragon Chase options arrived (v31); v32 only widened the
        // identifier limit to 64, v33 added the ninth Dragon Chase option (nest keep-away distance), v34 added
        // the tenth (the HUD's random End-region reveal switch), and v35 removes the brake sound speed threshold
        // (batch 1204 moved the one-shot rule into TrainBrakeSoundState): any client still speaking an older
        // version would mis-decode the tail of the list and be rejected.
        assertEquals("35", TuningNetwork.PROTOCOL_VERSION);
        assertNull(TuningOption.byId("brake_sound_speed_threshold"),
                "the retired brake sound speed threshold must not come back on the wire");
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
                Arrays.stream(TuningOption.values()).map(TuningOption::defaultValue).toList(), "sable_headlight_fog_samples", "saved");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TuningSnapshotPayload.STREAM_CODEC.encode(buffer, original);
            assertEquals(original, TuningSnapshotPayload.STREAM_CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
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
