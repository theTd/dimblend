package dimblend.experience.compat.tavern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class BarrelWaterPurityTest {

    @Test
    void preservesExactPurityWhileFillingItem() {
        assertNull(BarrelWaterPurity.extractionPurity());
        assertEquals(3, BarrelWaterPurity.withinBarrelTake(3, BarrelWaterPurity::extractionPurity));
        assertNull(BarrelWaterPurity.extractionPurity());
    }

    @Test
    void restoresOuterPurityWhenAnInnerTransferThrows() {
        BarrelWaterPurity.withinBarrelTake(2, () -> {
            assertThrows(IllegalStateException.class, () -> BarrelWaterPurity.withinBarrelTake(1, () -> {
                assertEquals(1, BarrelWaterPurity.extractionPurity());
                throw new IllegalStateException();
            }));
            assertEquals(2, BarrelWaterPurity.extractionPurity());
            return null;
        });
        assertNull(BarrelWaterPurity.extractionPurity());
    }
}
