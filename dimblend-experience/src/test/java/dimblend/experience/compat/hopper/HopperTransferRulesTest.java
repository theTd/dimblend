package dimblend.experience.compat.hopper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 原版漏斗「禁止往漏斗里传」谓词（2026-11-29）。
 */
class HopperTransferRulesTest {

    @Test
    void pushesIntoHopperBlockAreBlocked() {
        assertTrue(HopperTransferRules.blocksPush(true, false), "朝向前方是漏斗方块 → 禁止推");
        assertTrue(HopperTransferRules.blocksPush(true, true));
        assertTrue(HopperTransferRules.blocksTransfer(true, false));
    }

    @Test
    void pushesIntoHopperMinecartAreBlocked() {
        assertTrue(HopperTransferRules.blocksPush(false, true), "朝向前方那格有漏斗矿车 → 禁止推");
        assertTrue(HopperTransferRules.blocksTransfer(false, true));
    }

    @Test
    void pushesIntoNonHopperAreAllowed() {
        assertFalse(HopperTransferRules.blocksPush(false, false),
                "箱子/溜槽/空气 → 保持原版传输");
        assertFalse(HopperTransferRules.blocksTransfer(false, false));
    }

    @Test
    void suckingFromHopperBlockOrMinecartAboveIsBlocked() {
        assertTrue(HopperTransferRules.blocksSuck(true, false), "正上方是漏斗方块 → 禁止吸");
        assertTrue(HopperTransferRules.blocksSuck(false, true), "正上方有漏斗矿车 → 禁止吸");
        assertTrue(HopperTransferRules.blocksTransfer(true, false));
    }

    @Test
    void suckingFromNonHopperAboveIsAllowed() {
        assertFalse(HopperTransferRules.blocksSuck(false, false),
                "上方是箱子/溜槽/空气（地面散落物）→ 一点不改");
    }

    @Test
    void pushAndSuckShareTheSamePredicate() {
        for (boolean block : new boolean[] {false, true}) {
            for (boolean minecart : new boolean[] {false, true}) {
                assertEquals(HopperTransferRules.blocksTransfer(block, minecart),
                        HopperTransferRules.blocksPush(block, minecart));
                assertEquals(HopperTransferRules.blocksTransfer(block, minecart),
                        HopperTransferRules.blocksSuck(block, minecart));
            }
        }
    }
}
