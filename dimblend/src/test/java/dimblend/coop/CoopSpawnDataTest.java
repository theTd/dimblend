package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class CoopSpawnDataTest {
    @Test
    void emptySaveRecordsTheFirstLoginExactlyOnce() {
        UUID first = UUID.randomUUID();
        UUID later = UUID.randomUUID();
        CoopSpawnData data = CoopSpawnData.load(new CompoundTag());
        assertTrue(data.recordFirstEntrant(first));
        assertTrue(data.isDirty());
        assertFalse(data.recordFirstEntrant(later));

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertEquals(first, saved.getUUID("firstEntrantUuid"));
        CoopSpawnData reloaded = CoopSpawnData.load(saved);
        assertFalse(reloaded.recordFirstEntrant(later));
        assertFalse(reloaded.isDirty());
        assertEquals(saved, reloaded.save(new CompoundTag(), null));
        assertTrue(CoopSpawnData.load(new CompoundTag()).recordFirstEntrant(later));
    }
}
