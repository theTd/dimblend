package dimblend.experience.advancement.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class GuideUnreadDataTest {
    private static ResourceLocation id(String name) {
        return ResourceLocation.fromNamespaceAndPath("dimblend_experience", "guide/survival/" + name);
    }

    @Test
    void emptyAndNullInputsCollapseToEmpty() {
        assertTrue(GuideUnreadData.EMPTY.isEmpty());
        assertEquals(List.of(), GuideUnreadData.normalize(null));
        assertEquals(List.of(), GuideUnreadData.normalize(List.of()));
        assertSame(GuideUnreadData.EMPTY, GuideUnreadData.of(null));
        assertSame(GuideUnreadData.EMPTY, GuideUnreadData.of(List.of()));
        assertFalse(new GuideUnreadData(List.of(id("a"))).isEmpty());
    }

    @Test
    void normalizeDeduplicatesKeepingLastOccurrenceOrderAndDropsNulls() {
        ResourceLocation a = id("a");
        ResourceLocation b = id("b");
        ResourceLocation c = id("c");
        List<ResourceLocation> input = Arrays.asList(a, b, null, a, c, b);
        assertEquals(List.of(a, c, b), GuideUnreadData.normalize(input));
        assertEquals(List.of(b, a), GuideUnreadData.normalize(List.of(a, b, a)));
    }

    @Test
    void normalizeCapsAtMaxUnreadKeepingNewestTail() {
        List<ResourceLocation> many = new ArrayList<>();
        for (int i = 0; i < GuideUnreadData.MAX_UNREAD + 8; i++) {
            many.add(id("card" + i));
        }
        List<ResourceLocation> normalized = GuideUnreadData.normalize(many);
        assertEquals(GuideUnreadData.MAX_UNREAD, normalized.size());
        assertEquals(id("card8"), normalized.get(0));
        assertEquals(id("card" + (GuideUnreadData.MAX_UNREAD + 7)), normalized.get(normalized.size() - 1));
    }

    @Test
    void plusMovesDuplicateToNewestEndAndWithoutRemovesAllOccurrences() {
        ResourceLocation a = id("a");
        ResourceLocation b = id("b");
        GuideUnreadData data = GuideUnreadData.EMPTY.plus(a).plus(b);
        assertEquals(List.of(a, b), data.unread());

        GuideUnreadData moved = data.plus(a);
        assertEquals(List.of(b, a), moved.unread());
        assertEquals(List.of(a, b), data.unread(), "original must stay unchanged");

        GuideUnreadData removed = moved.without(a);
        assertEquals(List.of(b), removed.unread());
        assertSame(removed, removed.without(id("missing")));
        assertSame(GuideUnreadData.EMPTY, GuideUnreadData.EMPTY.without(a));
        assertSame(data, data.plus(null));
        assertSame(data, data.without(null));
    }

    @Test
    void unreadListIsImmutable() {
        GuideUnreadData data = GuideUnreadData.EMPTY.plus(id("a"));
        assertThrows(UnsupportedOperationException.class, () -> data.unread().add(id("b")));
    }

    @Test
    void codecRoundTripsAndNormalizesOnConstruction() {
        ResourceLocation a = id("a");
        ResourceLocation b = id("b");
        GuideUnreadData original = new GuideUnreadData(List.of(a, b));
        JsonElement encoded = GuideUnreadData.CODEC.encodeStart(JsonOps.INSTANCE, original).getOrThrow();
        GuideUnreadData decoded = GuideUnreadData.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertEquals(List.of(a, b), decoded.unread());
        assertNotNull(encoded);

        JsonElement duplicated = GuideUnreadData.CODEC
                .encodeStart(JsonOps.INSTANCE, new GuideUnreadData(List.of(a, b, a))).getOrThrow();
        GuideUnreadData decodedDup = GuideUnreadData.CODEC.parse(JsonOps.INSTANCE, duplicated).getOrThrow();
        assertEquals(List.of(b, a), decodedDup.unread());

        JsonElement empty = GuideUnreadData.CODEC.encodeStart(JsonOps.INSTANCE, GuideUnreadData.EMPTY).getOrThrow();
        assertEquals(List.of(), GuideUnreadData.CODEC.parse(JsonOps.INSTANCE, empty).getOrThrow().unread());
    }
}
