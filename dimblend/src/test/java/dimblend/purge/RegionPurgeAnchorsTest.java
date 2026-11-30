package dimblend.purge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

class RegionPurgeAnchorsTest {
    private static final long DAY = 86_400_000L;

    @Test
    void expiryKeepsAllOnlineAndUnexpiredOfflineCenters() {
        var anchors = new RegionPurgeAnchors();
        UUID offlineOld = UUID.randomUUID();
        UUID onlineOld = UUID.randomUUID();
        UUID offlineRecent = UUID.randomUUID();
        anchors.record(offlineOld, 100, DAY);
        anchors.record(onlineOld, 200, DAY);
        anchors.record(offlineRecent, 300, 2 * DAY + 1);
        anchors.setDirty(false);

        anchors.expireOffline(0, 100 * DAY, Set.of());
        assertArrayEquals(new int[] {100, 200, 300}, sortedCenters(anchors));
        assertFalse(anchors.isDirty());
        anchors.expireOffline(2, 4 * DAY, Set.of(onlineOld));
        assertArrayEquals(new int[] {200, 300}, sortedCenters(anchors));
        assertTrue(anchors.isDirty());
    }

    @Test
    void legacyAnchorIsTimestampedOnLoadAndSurvivesReloadBeforeExpiring() {
        CompoundTag legacy = new CompoundTag();
        CompoundTag entry = new CompoundTag();
        entry.putUUID("id", UUID.randomUUID());
        entry.putInt("chunkX", 512);
        ListTag entries = new ListTag();
        entries.add(entry);
        legacy.put("anchors", entries);

        var upgraded = RegionPurgeAnchors.load(legacy, 10 * DAY);
        assertTrue(upgraded.isDirty());
        CompoundTag saved = upgraded.save(new CompoundTag(), null);
        assertEquals(10 * DAY, saved.getList("anchors", Tag.TAG_COMPOUND).getCompound(0).getLong("lastSeenMillis"));
        var reloaded = RegionPurgeAnchors.load(saved, 40 * DAY);
        reloaded.expireOffline(3, 13 * DAY - 1, Set.of());
        assertArrayEquals(new int[] {512}, reloaded.chunkXs());
        reloaded.expireOffline(3, 13 * DAY, Set.of());
        assertEquals(0, reloaded.size());
    }

    @Test
    void dryRunPreviewsAndAnInvalidatedScanDoesNotTouchEitherPath() {
        AtomicBoolean active = new AtomicBoolean(true);
        AtomicInteger previews = new AtomicInteger();
        var preview = new PurgeAction(true, active::get);
        var real = new PurgeAction(false, active::get);
        assertFalse(preview.permitsMutation(previews::incrementAndGet));
        assertTrue(real.permitsMutation(previews::incrementAndGet));
        active.set(false);
        assertFalse(real.permitsMutation(previews::incrementAndGet));
        assertFalse(preview.permitsMutation(previews::incrementAndGet));
        assertEquals(1, previews.get());
    }

    private static int[] sortedCenters(RegionPurgeAnchors anchors) {
        return Arrays.stream(anchors.chunkXs()).sorted().toArray();
    }
}
