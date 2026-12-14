package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 只碰纯常量：1 个篝火的数值口径、组件谓词的 SNBT 文本、槽位/温度层名。
 *
 * <p>刻意不触达 {@code ItemTempData} / {@code ItemRequirement}：它们的静态初始化要
 * {@code BuiltInRegistries}（需要 {@code Bootstrap.bootStrap()}），且真正的语义断言
 * （组件谓词能否匹配点燃/未点燃、CODEC 能否带过服务端同步）只能在 GameTest 里跑。</p>
 */
class LighterColdSweatCompatTest {

    @Test
    void litLighterCarriesExactlyOneCampfireOfHeat() {
        // 单位换算必须和 world.toml:244 的篝火条目逐位一致，不能只"接近"。
        assertEquals(25.0, LighterColdSweatCompat.CAMPFIRE_TEMPERATURE_F, 0.0, "campfire TOML temperature");
        assertEquals(400.0, LighterColdSweatCompat.CAMPFIRE_MAX_TEMP_F, 0.0, "campfire TOML temp limit");
        assertEquals(25.0 / 45.0, LighterColdSweatCompat.CAMPFIRE_HEAT_MC, 0.0, "25 F relative = 25/45 MC");
        assertEquals(LighterColdSweatCompat.CAMPFIRE_HEAT_MC, LighterColdSweatCompat.MAX_EFFECT_MC, 0.0,
                "one lighter caps at one campfire");
        assertEquals((400.0 - 32.0) / 45.0, LighterColdSweatCompat.MAX_TEMP_MC, 0.0,
                "400 F absolute = (400-32)/45 MC");
        assertEquals(Double.NEGATIVE_INFINITY, LighterColdSweatCompat.MIN_TEMP_MC, 0.0, "no lower bound");
    }

    @Test
    void componentPredicateTargetsTheLitLighterStateOnly() {
        assertEquals("createdieselgenerators:lighter", LighterColdSweatCompat.LIGHTER_ID);
        assertEquals("createdieselgenerators:lighter_state", LighterColdSweatCompat.LIGHTER_STATE_COMPONENT);
        assertEquals("open_ignited", LighterColdSweatCompat.OPEN_IGNITED_VALUE);
        // SNBT 口径与 item.toml 手写条目同源（单引号 + 单个键值），不是 lambda。
        assertEquals("{'createdieselgenerators:lighter_state':'open_ignited'}",
                LighterColdSweatCompat.LIGHTER_LIT_COMPONENTS);
        assertTrue(!LighterColdSweatCompat.LIGHTER_LIT_COMPONENTS.contains("\""),
                "single-quoted SNBT keeps it copy-pasteable into item.toml");
        assertTrue(LighterColdSweatCompat.LIGHTER_LIT_COMPONENTS.contains(
                        "'" + LighterColdSweatCompat.OPEN_IGNITED_VALUE + "'"),
                "the predicate must quote the lit state, so an unlit 'open' lighter never matches");
    }

    @Test
    void slotAndTraitMatchTheCampfireBaseline() {
        assertEquals("hand", LighterColdSweatCompat.SLOT_NAME, "main hand + off hand, never the backpack");
        assertEquals("world", LighterColdSweatCompat.TRAIT_NAME, "campfire heat lands on the world trait");
    }
}
