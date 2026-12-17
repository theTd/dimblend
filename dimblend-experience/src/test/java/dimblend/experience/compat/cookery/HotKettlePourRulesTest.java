package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.experience.compat.cookery.HotKettlePourRules.KettleKind;
import dimblend.experience.compat.cookery.HotKettlePourRules.Options;
import dimblend.experience.compat.cookery.HotKettlePourRules.PourPlan;
import org.junit.jupiter.api.Test;

/**
 * 热水壶 / 浑浊热水壶倒水的纯数值规则（零 Minecraft 依赖）：
 * 750 / 250 mB、溢出浪费、泥土掉落、炼药锅整档折算、Q9 两个开关的默认口径。
 */
class HotKettlePourRulesTest {

    private static final Options DEFAULT = Options.DEFAULT;

    // ---------------------------------------------------------------- 常数与默认口径

    @Test
    void constantsMatchTheDesign() {
        assertEquals(750, HotKettlePourRules.HOT_KETTLE_MB);
        assertEquals(250, HotKettlePourRules.MUDDY_HOT_KETTLE_MB);
        assertEquals(3, HotKettlePourRules.PURIFIED_WATER_PURITY);
        assertEquals("Purity", HotKettlePourRules.PURITY_TAG);
        assertEquals(1, HotKettlePourRules.DIRT_PER_MUDDY_POUR);
        assertEquals(1000, HotKettlePourRules.CAULDRON_TOTAL_MB);
        assertEquals(3, HotKettlePourRules.CAULDRON_MAX_LEVEL);
        assertEquals(333, HotKettlePourRules.CAULDRON_LEVEL_MB);

        assertEquals(750, KettleKind.HOT.capacityMb());
        assertFalse(KettleKind.HOT.muddy());
        assertEquals(0, KettleKind.HOT.dirtDrops());
        assertEquals(250, KettleKind.MUDDY.capacityMb());
        assertTrue(KettleKind.MUDDY.muddy());
        assertEquals(1, KettleKind.MUDDY.dirtDrops());
    }

    @Test
    void q9DefaultsAreCauldronAllowedAndAcceptedPositiveRequired() {
        assertTrue(Options.DEFAULT.allowCauldron());
        assertTrue(Options.DEFAULT.requireAcceptedPositive());
        assertTrue(Options.ACCEPT_ANY.allowCauldron());
        assertFalse(Options.ACCEPT_ANY.requireAcceptedPositive());
    }

    // ---------------------------------------------------------------- 热水壶 750 mB

    @Test
    void hotKettlePouringIntoBigTankWastesNothingAndDropsNoDirt() {
        PourPlan plan = HotKettlePourRules.plan(KettleKind.HOT, false, 1000, DEFAULT);
        assertNotNull(plan);
        assertEquals(750, plan.offeredMb());
        assertEquals(750, plan.acceptedMb());
        assertEquals(0, plan.wastedMb());
        assertEquals(0, plan.dirtDrops());
        assertTrue(plan.acceptedAnything());
        assertFalse(plan.wastesAnything());
    }

    @Test
    void hotKettleOverflowIsWasted() {
        PourPlan plan = HotKettlePourRules.plan(KettleKind.HOT, false, 500, DEFAULT);
        assertNotNull(plan);
        assertEquals(750, plan.offeredMb());
        assertEquals(500, plan.acceptedMb());
        assertEquals(250, plan.wastedMb());
        assertEquals(0, plan.dirtDrops());
        assertTrue(plan.wastesAnything());
    }

    @Test
    void hotKettleTargetsAcceptingZeroAreRejectedByDefault() {
        assertNull(HotKettlePourRules.plan(KettleKind.HOT, false, 0, DEFAULT));
        assertNull(HotKettlePourRules.plan(KettleKind.HOT, false, -40, DEFAULT),
                "负的接受量按 0 处理，默认口径下同样不倒");
    }

    @Test
    void acceptAnyOptionStillPoursWhenNothingFits() {
        PourPlan plan = HotKettlePourRules.plan(KettleKind.HOT, false, 0, Options.ACCEPT_ANY);
        assertNotNull(plan);
        assertEquals(750, plan.offeredMb());
        assertEquals(0, plan.acceptedMb());
        assertEquals(750, plan.wastedMb());
        assertFalse(plan.acceptedAnything());
    }

    // ---------------------------------------------------------------- 浑浊热水壶 250 mB + 1 泥土

    @Test
    void muddyKettleDropsOneDirtAndFillsWhatItCan() {
        PourPlan full = HotKettlePourRules.plan(KettleKind.MUDDY, false, 1000, DEFAULT);
        assertNotNull(full);
        assertEquals(250, full.offeredMb());
        assertEquals(250, full.acceptedMb());
        assertEquals(0, full.wastedMb());
        assertEquals(1, full.dirtDrops());

        PourPlan partial = HotKettlePourRules.plan(KettleKind.MUDDY, false, 100, DEFAULT);
        assertNotNull(partial);
        assertEquals(250, partial.offeredMb());
        assertEquals(100, partial.acceptedMb());
        assertEquals(150, partial.wastedMb());
        assertEquals(1, partial.dirtDrops());
    }

    @Test
    void muddyKettleTargetsAcceptingZeroAreRejectedByDefault() {
        assertNull(HotKettlePourRules.plan(KettleKind.MUDDY, false, 0, DEFAULT));
        assertNull(HotKettlePourRules.plan(KettleKind.MUDDY, false, -1, DEFAULT));
    }

    @Test
    void muddyKettleAcceptAnyPoursEverythingAwayAndStillDropsDirt() {
        PourPlan plan = HotKettlePourRules.plan(KettleKind.MUDDY, false, 0, Options.ACCEPT_ANY);
        assertNotNull(plan);
        assertEquals(250, plan.offeredMb());
        assertEquals(0, plan.acceptedMb());
        assertEquals(250, plan.wastedMb());
        assertEquals(1, plan.dirtDrops());
    }

    // ---------------------------------------------------------------- allowCauldron 开关

    @Test
    void disallowingCauldronRejectsCauldronPoursOnly() {
        Options noCauldron = new Options(false, true);
        assertNull(HotKettlePourRules.plan(KettleKind.HOT, true, 666, noCauldron));
        assertNull(HotKettlePourRules.plan(KettleKind.MUDDY, true, 666, noCauldron));
        // 非炼药锅的普通流体容器不受影响
        PourPlan tank = HotKettlePourRules.plan(KettleKind.HOT, false, 1000, noCauldron);
        assertNotNull(tank);
        assertEquals(750, tank.acceptedMb());
    }

    // ---------------------------------------------------------------- 炼药锅整档折算

    @Test
    void cauldronAcceptsWholeLevelsOnly() {
        // 750 mB 能填两档（666 mB），余 84 mB 浪费
        assertEquals(666, HotKettlePourRules.cauldronAcceptedMb(0, HotKettlePourRules.HOT_KETTLE_MB));
        assertEquals(666, HotKettlePourRules.cauldronAcceptedMb(1, HotKettlePourRules.HOT_KETTLE_MB));
        assertEquals(333, HotKettlePourRules.cauldronAcceptedMb(2, HotKettlePourRules.HOT_KETTLE_MB));
        assertEquals(0, HotKettlePourRules.cauldronAcceptedMb(3, HotKettlePourRules.HOT_KETTLE_MB));
        // 250 mB 不足一档（333 mB），任何液位都一滴收不下
        for (int level = 0; level <= 3; level++) {
            assertEquals(0, HotKettlePourRules.cauldronAcceptedMb(level, HotKettlePourRules.MUDDY_HOT_KETTLE_MB),
                    "level=" + level);
        }
        // 边界：刚好一档 / 超量 / 负数
        assertEquals(333, HotKettlePourRules.cauldronAcceptedMb(0, 333));
        assertEquals(999, HotKettlePourRules.cauldronAcceptedMb(0, 1000));
        assertEquals(0, HotKettlePourRules.cauldronAcceptedMb(0, 332));
        assertEquals(0, HotKettlePourRules.cauldronAcceptedMb(0, -750));
        // 液位越界夹回 0..3
        assertEquals(666, HotKettlePourRules.cauldronAcceptedMb(-5, 750));
        assertEquals(0, HotKettlePourRules.cauldronAcceptedMb(9, 750));
    }

    @Test
    void cauldronPourPlansMatchTheLevelTable() {
        // 空锅（0 档）+ 热水壶 → 填 2 档，浪费 84 mB
        PourPlan empty = HotKettlePourRules.plan(KettleKind.HOT, true,
                HotKettlePourRules.cauldronAcceptedMb(0, HotKettlePourRules.HOT_KETTLE_MB), DEFAULT);
        assertEquals(new PourPlan(750, 666, 84, 0), empty);
        assertEquals(2, HotKettlePourRules.cauldronLevelsFilled(empty.acceptedMb()));

        // 1 档锅 + 热水壶 → 再填 2 档到满
        PourPlan one = HotKettlePourRules.plan(KettleKind.HOT, true,
                HotKettlePourRules.cauldronAcceptedMb(1, HotKettlePourRules.HOT_KETTLE_MB), DEFAULT);
        assertEquals(new PourPlan(750, 666, 84, 0), one);

        // 2 档锅 + 热水壶 → 只填 1 档，浪费 417 mB
        PourPlan two = HotKettlePourRules.plan(KettleKind.HOT, true,
                HotKettlePourRules.cauldronAcceptedMb(2, HotKettlePourRules.HOT_KETTLE_MB), DEFAULT);
        assertEquals(new PourPlan(750, 333, 417, 0), two);
        assertEquals(1, HotKettlePourRules.cauldronLevelsFilled(two.acceptedMb()));

        // 满锅（3 档）+ 热水壶 → 收 0，默认口径直接不倒
        assertNull(HotKettlePourRules.plan(KettleKind.HOT, true,
                HotKettlePourRules.cauldronAcceptedMb(3, HotKettlePourRules.HOT_KETTLE_MB), DEFAULT));

        // 浑浊热水壶对任何液位的炼药锅都收 0 → 默认口径不倒（壶保持原样、不掉土）
        for (int level = 0; level <= 3; level++) {
            assertNull(HotKettlePourRules.plan(KettleKind.MUDDY, true,
                    HotKettlePourRules.cauldronAcceptedMb(level, HotKettlePourRules.MUDDY_HOT_KETTLE_MB), DEFAULT),
                    "level=" + level);
        }
    }

    @Test
    void cauldronLevelsFilledIsFloorDivisionByLevelSize() {
        assertEquals(0, HotKettlePourRules.cauldronLevelsFilled(0));
        assertEquals(0, HotKettlePourRules.cauldronLevelsFilled(-333));
        assertEquals(1, HotKettlePourRules.cauldronLevelsFilled(333));
        assertEquals(2, HotKettlePourRules.cauldronLevelsFilled(666));
        assertEquals(3, HotKettlePourRules.cauldronLevelsFilled(999));
    }

    @Test
    void planRejectsNullArguments() {
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> HotKettlePourRules.plan(null, false, 100, DEFAULT));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> HotKettlePourRules.plan(KettleKind.HOT, false, 100, null));
    }
}