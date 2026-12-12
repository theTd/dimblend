package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VoidscapeUndeadInfusionTest {
    @Test
    void bonusEssenceUsesTenPercentThreshold() {
        assertTrue(VoidscapeUndeadInfusion.shouldDropBonusEssence(0.0F));
        assertTrue(VoidscapeUndeadInfusion.shouldDropBonusEssence(0.09999F));
        assertFalse(VoidscapeUndeadInfusion.shouldDropBonusEssence(0.10F));
        assertFalse(VoidscapeUndeadInfusion.shouldDropBonusEssence(0.5F));
    }

    /**
     * 远程亡灵只打标记、不再灌注：已标记的必须判为“这一轮没活干”，否则灌注器会为了空转
     * 每 40 tick 烧掉 1 mB 虚空流体。
     */
    @Test
    void onlyFreshlyMarkedUndeadCountAsWork() {
        assertTrue(VoidscapeUndeadInfusion.shouldMark(false));
        assertFalse(VoidscapeUndeadInfusion.shouldMark(true));
    }
}
