package dimblend.experience.compat.curios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 普通灯笼当 Curios 护符的"只能放一个"规则。
 *
 * <p>纯布尔/整数断言，不碰 Curios、不碰 {@code ItemStack}、不需要 Minecraft bootstrap——
 * {@link LanternCurioRules} 里没有任何第三方类型。真正与 Curios 打交道的
 * {@code LanternCurioEvents} 只在 {@code ModList.isLoaded("curios")} 之后才被注册，
 * 这里刻意不加载它。</p>
 */
class LanternCurioRulesTest {

    // ---- 整叠拦截 ----

    @Test
    void singleLanternInAnEmptySlotIsAllowed() {
        assertFalse(LanternCurioRules.blocksEquip(true, 1, false),
                "空槽里放一个普通灯笼必须放行，否则整个功能没法用");
    }

    @Test
    void stackedLanternsAreBlocked() {
        // Curios 的 charm 单格上限跟随 MAX_STACK_SIZE(64)：不挡的话玩家一次就塞进 64 个，
        // 那件 count=64 的护符之后永远"戴着"，一格拿到整叠收益。
        assertTrue(LanternCurioRules.blocksEquip(true, 2, false), "2 个已经算整叠");
        assertTrue(LanternCurioRules.blocksEquip(true, 16, false));
        assertTrue(LanternCurioRules.blocksEquip(true, 64, false));
    }

    @Test
    void nonLanternStacksAreNeverTouchedByStackCount() {
        // 万用表、不死图腾、别家的护符都是单件上限 1，多件进不来是它们自己的
        // MAX_STACK_SIZE 在管；本规则不替它们做决定。
        assertFalse(LanternCurioRules.blocksEquip(false, 16, false));
        assertFalse(LanternCurioRules.blocksEquip(false, 64, true));
    }

    // ---- 第二个灯笼 ----

    @Test
    void secondLanternOnTheOtherSlotIsBlocked() {
        // 现在只有 charm 一个槽，但 Curios 的槽位表可由数据包/别的 mod 扩成 2 格以上，
        // 也可能被别的模组把灯笼塞进 ring 之类。规则按"身上已有一件就拒"写，不依赖槽名。
        assertTrue(LanternCurioRules.blocksEquip(true, 1, true));
    }

    // ---- 原地替换 ----

    @Test
    void sameSlotIsRecognisedByIdentifierAndIndex() {
        assertTrue(LanternCurioRules.isSameSlot("charm", 0, "charm", 0),
                "把旧灯笼换成新灯笼必须允许：不排除这一格就永远换不掉");
        assertFalse(LanternCurioRules.isSameSlot("charm", 1, "charm", 0), "同槽位类型的另一格是第二个灯笼");
        assertFalse(LanternCurioRules.isSameSlot("charm", 0, "ring", 0), "槽位类型不同就是另一格");
        assertFalse(LanternCurioRules.isSameSlot(null, 0, "charm", 0), "读不到槽名时不能当成同一格");
        assertFalse(LanternCurioRules.isSameSlot("charm", 0, null, 0));
    }

    @Test
    void slotConstantMatchesTheCharmTagPath() {
        // 标签文件是 data/curios/tags/item/charm.json，槽位标识必须逐字相同。
        assertEquals("charm", LanternCurioRules.CHARM_SLOT);
    }
}
