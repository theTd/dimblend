package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 图腾保护的纯决策规则（单测跑在无 Minecraft bootstrap 的 JVM 里）：
 * 护符栏 vs 主背包的取用顺序、粉末落点，以及图腾 16 叠的常量契约。
 *
 * <p>常量用 {@code getField(...).getInt(null)} 读，而不是直接引用
 * {@code TotemStackDefaults.MAX_STACK_SIZE}：编译期常量会被 javac 内联，直接写
 * {@code assertEquals(16, 常量)} 等于断言字面量本身，改了源码也测不出来。</p>
 */
class TotemProtectionRulesTest {

    @Test
    void charmSlotWinsThenBackpackThenNoProtection() {
        assertEquals(TotemProtectionRules.Source.CHARM_SLOT,
                TotemProtectionRules.chooseSource(true, true),
                "两处都有图腾时必须先扣护符栏，主背包那一枚留到下一次死亡");
        assertEquals(TotemProtectionRules.Source.CHARM_SLOT,
                TotemProtectionRules.chooseSource(true, false));
        assertEquals(TotemProtectionRules.Source.MAIN_INVENTORY,
                TotemProtectionRules.chooseSource(false, true),
                "护符栏没有图腾时回落到 36 格主背包");
        assertEquals(TotemProtectionRules.Source.NONE,
                TotemProtectionRules.chooseSource(false, false),
                "两处都没有图腾时这次死亡不受保护");
    }

    @Test
    void powderPrefersMergeThenEmptySlotThenOverflow() {
        assertEquals(5, TotemProtectionRules.powderDestination(5, 10),
                "能叠进既有粉末堆时不再占新格子");
        assertEquals(10, TotemProtectionRules.powderDestination(-1, 10),
                "没有可叠加的粉末堆时用第一个空槽");
        assertEquals(TotemProtectionRules.NO_ROOM, TotemProtectionRules.powderDestination(-1, -1),
                "主背包既无同物品堆也无空槽时必须走死亡掉落兜底");
        assertEquals(-1, TotemProtectionRules.NO_ROOM, "NO_ROOM 的哨兵值必须是 -1");
    }

    @Test
    void totemDefaultMaxStackSizeIsSixteen() throws Exception {
        int declared = TotemStackDefaults.class.getField("MAX_STACK_SIZE").getInt(null);
        assertEquals(16, declared, "图腾默认堆叠上限必须是 16");
    }
}
