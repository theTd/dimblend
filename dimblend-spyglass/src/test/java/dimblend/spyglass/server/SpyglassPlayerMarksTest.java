package dimblend.spyglass.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.spyglass.net.SpyglassSetMarkPayload;
import dimblend.spyglass.structure.OutlineBox;
import dimblend.spyglass.structure.StructureKey;
import dimblend.spyglass.structure.StructureOutline;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

class SpyglassPlayerMarksTest {
    private static final UUID ALICE = new UUID(0, 1);
    private static final UUID BOB = new UUID(0, 2);
    private static final UUID CAROL = new UUID(0, 3);
    private static final StructureKey FIRST = new StructureKey(ResourceLocation.withDefaultNamespace("village"), 16, -16);
    private static final StructureKey SECOND = new StructureKey(FIRST.id(), 32, -32);
    private final SpyglassPlayerMarks marks = new SpyglassPlayerMarks();

    @Test
    void setsReplacesAndClearsOnlyTheSendersMark() {
        deliver(ALICE, Level.OVERWORLD, FIRST, SECOND);
        deliver(BOB, Level.OVERWORLD, FIRST);
        assertEquals(Set.of(Level.OVERWORLD), set(ALICE, Level.OVERWORLD, FIRST));
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
        assertEquals(Set.of(Level.OVERWORLD), set(ALICE, Level.OVERWORLD, SECOND));
        assertEquals(Set.of(SECOND), marks.otherMarks(CAROL, Level.OVERWORLD));
        assertTrue(marks.otherMarks(ALICE, Level.OVERWORLD).isEmpty());

        set(BOB, Level.OVERWORLD, FIRST);
        assertEquals(Set.of(FIRST), marks.otherMarks(ALICE, Level.OVERWORLD));
        assertEquals(Set.of(SECOND), marks.otherMarks(BOB, Level.OVERWORLD));
        assertEquals(Set.of(Level.OVERWORLD), clear(ALICE, Level.OVERWORLD, Level.OVERWORLD));
        assertEquals(Set.of(FIRST), marks.otherMarks(CAROL, Level.OVERWORLD));
    }

    @Test
    void overlappingMarksRemainVisibleUntilBothOwnersClear() {
        deliver(ALICE, Level.OVERWORLD, FIRST);
        deliver(BOB, Level.OVERWORLD, FIRST);
        set(ALICE, Level.OVERWORLD, FIRST);
        set(BOB, Level.OVERWORLD, FIRST);
        assertEquals(Set.of(FIRST), marks.otherMarks(CAROL, Level.OVERWORLD));
        assertEquals(Set.of(FIRST), marks.otherMarks(ALICE, Level.OVERWORLD));

        clear(ALICE, Level.OVERWORLD, Level.OVERWORLD);
        assertEquals(Set.of(FIRST), marks.otherMarks(CAROL, Level.OVERWORLD));
        assertTrue(marks.otherMarks(BOB, Level.OVERWORLD).isEmpty());
        clear(BOB, Level.OVERWORLD, Level.OVERWORLD);
        assertTrue(marks.otherMarks(CAROL, Level.OVERWORLD).isEmpty());
    }

    @Test
    void validatesTheCurrentDimensionAndMostRecentlyDeliveredKeysForTheSender() {
        deliver(BOB, Level.OVERWORLD, FIRST);
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
        deliver(ALICE, Level.OVERWORLD, FIRST);
        assertTrue(marks.update(ALICE, Level.OVERWORLD, new SpyglassSetMarkPayload(
                Level.NETHER, Optional.of(FIRST))).isEmpty());
        assertTrue(set(ALICE, Level.NETHER, FIRST).isEmpty());
        assertTrue(set(ALICE, Level.OVERWORLD, SECOND).isEmpty());
        assertTrue(marks.otherMarks(BOB, Level.OVERWORLD).isEmpty());

        set(ALICE, Level.OVERWORLD, FIRST);
        deliver(ALICE, Level.OVERWORLD, SECOND);
        assertEquals(Set.of(FIRST), marks.otherMarks(BOB, Level.OVERWORLD));
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
        // Clearing needs neither the old delivered key nor a matching packet dimension.
        assertEquals(Set.of(Level.OVERWORLD), clear(ALICE, Level.NETHER, Level.END));
        assertTrue(marks.otherMarks(BOB, Level.OVERWORLD).isEmpty());
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
        assertEquals(Set.of(Level.OVERWORLD), set(ALICE, Level.OVERWORLD, SECOND));
    }

    @Test
    void logoutRemovesTheMarkAndOutlineAuthorization() {
        deliver(ALICE, Level.OVERWORLD, FIRST);
        set(ALICE, Level.OVERWORLD, FIRST);

        assertEquals(Level.OVERWORLD, marks.remove(ALICE));
        assertTrue(marks.otherMarks(BOB, Level.OVERWORLD).isEmpty());
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
    }

    @Test
    void dimensionChangeRemovesTheOldMarkAndRequiresNewDeliveryEvenWhenReturning() {
        deliver(ALICE, Level.OVERWORLD, FIRST);
        set(ALICE, Level.OVERWORLD, FIRST);

        assertEquals(Level.OVERWORLD, marks.arrive(ALICE, Level.NETHER));
        assertTrue(marks.otherMarks(BOB, Level.OVERWORLD).isEmpty());
        assertTrue(marks.otherMarks(BOB, Level.NETHER).isEmpty());
        assertTrue(set(ALICE, Level.NETHER, FIRST).isEmpty());
        assertNull(marks.arrive(ALICE, Level.OVERWORLD));
        assertTrue(set(ALICE, Level.OVERWORLD, FIRST).isEmpty());
    }

    @Test
    void respawnKeepsSameDimensionMarksAndClearsCrossDimensionMarks() {
        deliver(ALICE, Level.END, FIRST);
        deliver(BOB, Level.OVERWORLD, SECOND);
        set(ALICE, Level.END, FIRST);
        set(BOB, Level.OVERWORLD, SECOND);

        assertNull(marks.arrive(ALICE, Level.END));
        assertEquals(Set.of(FIRST), marks.otherMarks(CAROL, Level.END));
        assertEquals(Level.END, marks.arrive(ALICE, Level.OVERWORLD));
        assertTrue(marks.otherMarks(CAROL, Level.END).isEmpty());
        assertEquals(Set.of(SECOND), marks.otherMarks(ALICE, Level.OVERWORLD));
    }

    private Set<ResourceKey<Level>> set(UUID player, ResourceKey<Level> dimension, StructureKey key) {
        return marks.update(player, dimension, new SpyglassSetMarkPayload(dimension, Optional.of(key)));
    }

    private Set<ResourceKey<Level>> clear(UUID player, ResourceKey<Level> dimension, ResourceKey<Level> packetDimension) {
        return marks.update(player, dimension, new SpyglassSetMarkPayload(packetDimension, Optional.empty()));
    }

    private void deliver(UUID player, ResourceKey<Level> dimension, StructureKey... keys) {
        List<OutlineBox> pieces = List.of(new OutlineBox(0, 0, 0, 1, 1, 1));
        marks.recordDelivery(player, dimension,
                Arrays.stream(keys).map(key -> StructureOutline.of(key, pieces)).toList());
    }
}
