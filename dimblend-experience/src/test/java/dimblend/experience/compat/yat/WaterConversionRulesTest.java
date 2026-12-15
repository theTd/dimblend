package dimblend.experience.compat.yat;

import static dimblend.experience.compat.yat.WaterConversionRules.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WaterConversionRulesTest {
    private int convert(int... grades) {
        int votes = 0;
        for (int grade : grades) votes = add(votes, grade);
        return result(votes);
    }

    @Test
    void allContributorsMustAgreeAndSterilizedNeverClones() {
        assertEquals(NO_CONVERSION, convert());
        assertEquals(NO_CONVERSION, convert(2));
        assertEquals(0, convert(0, 0));
        assertEquals(1, convert(1, 1));
        assertEquals(BLOCK, convert(0, 1));
        assertEquals(BLOCK, convert(0, 2));
        assertEquals(BLOCK, convert(1, 2));
        assertEquals(BLOCK, convert(2, 2));
        assertEquals(BLOCK, convert(1, 1, 0));
        assertEquals(BLOCK, convert(1, 1, 2));
        assertEquals(BLOCK, convert(0, 0, 0, 1));
    }
}
