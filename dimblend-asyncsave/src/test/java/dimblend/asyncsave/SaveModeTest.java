package dimblend.asyncsave;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SaveModeTest {
    @Test
    void restoresTheOuterModeAfterNestedAndOuterExceptions() {
        assertFalse(SaveMode.isSync());
        assertThrows(IllegalStateException.class, () -> SaveMode.runSync(() -> {
            assertTrue(SaveMode.isSync());
            assertThrows(IllegalArgumentException.class, () -> SaveMode.runSync(() -> {
                assertTrue(SaveMode.isSync());
                throw new IllegalArgumentException("inner save failed");
            }));
            assertTrue(SaveMode.isSync());
            throw new IllegalStateException("outer save failed");
        }));
        assertFalse(SaveMode.isSync());
    }
}
