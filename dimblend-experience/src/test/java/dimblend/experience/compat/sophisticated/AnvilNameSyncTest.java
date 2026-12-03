package dimblend.experience.compat.sophisticated;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * 铁砧升级页名称所有权：服务端回包不得覆盖本地草稿。
 *
 * <p>纯 JUnit 里 {@code ItemStack.<clinit>} 要 {@code Bootstrap} 注册表（见
 * {@code VillagerTradeSwapTest} 的说明），所以这里不碰 {@link AnvilNameSync} 的 ItemStack 适配层，
 * 直接按 mixin 的真实调用顺序驱动可纯测的 {@link AnvilNameSync.DraftState}。
 * 等价栈 / 同栈副本 / 计数变动 / 组件变动这些 {@code isSameItemSameComponents} 口径只能在
 * 实机与 GameTest 之外验证，单测用 {@code sameItemAndComponents} 布尔入参表达。</p>
 */
class AnvilNameSyncTest {

    // ---- 服务端回包不覆盖本地输入 ----

    @Test
    void serverEchoesNeverRollBackLocalDraft() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();

        // 1. 没有草稿：初次读取以服务端值初始化（这一步建立槽 A 的快照）。
        assertEquals("abcd", state.effectiveName(false, false, "abcd"));

        // 2. 用户敲到 abXcd；服务端回包还停在 abcd。
        state.recordLocalEdit(false, true, "abXcd");
        assertEquals("abXcd", state.effectiveName(false, true, "abcd"), "旧回包不能吃掉本地输入");

        // 3. 用户继续敲到 abXYcd，期间回包依次是 abXcd / abXYcd / abXcd。
        state.recordLocalEdit(false, true, "abXYcd");
        assertEquals("abXYcd", state.effectiveName(false, true, "abXcd"), "陈旧快照不能回滚");
        assertEquals("abXYcd", state.effectiveName(false, true, "abXYcd"), "同值回包也不改写");
        assertEquals("abXYcd", state.effectiveName(false, true, "abXcd"), "重复回包不能回滚");
        assertEquals("abXYcd", state.draft());
    }

    @Test
    void fastBackspaceToEmptyStaysEmpty() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        assertEquals("abcd", state.effectiveName(false, false, "abcd"));

        state.recordLocalEdit(false, true, "");
        assertEquals("", state.effectiveName(false, true, "abcd"), "清空后回包不能把名字填回来");
        assertEquals("", state.draft(), "空串是合法草稿，且必须与'没有草稿'区分");
    }

    @Test
    void abaAndSkippedIntermediateSnapshotsKeepLastLocal() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "");

        state.recordLocalEdit(false, true, "a");
        state.recordLocalEdit(false, true, "b");
        state.recordLocalEdit(false, true, "a");
        assertEquals("a", state.effectiveName(false, true, "b"));

        state.recordLocalEdit(false, true, "abXYcd");
        assertEquals("abXYcd", state.effectiveName(false, true, "ab"), "跳过中间快照仍然保留本地");
    }

    @Test
    void losingFocusDoesNotDropDraft() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "abcd");
        state.recordLocalEdit(false, true, "abXYcd");

        // 失焦只意味着不再有按键，草稿状态与焦点无关。
        assertEquals("abXYcd", state.effectiveName(false, true, "abXYcd"));
        assertNotNull(state.draft());
    }

    // ---- 没有草稿时跟随服务器 ----

    @Test
    void withoutAnyLocalEditServerWins() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        assertEquals("first", state.effectiveName(false, false, "first"));
        assertEquals("", state.effectiveName(false, false, ""), "服务端清空名字要能生效");
        assertEquals("second", state.effectiveName(false, false, "second"));
        assertNull(state.draft());
    }

    @Test
    void sameSlotWithEquivalentCopyAndCountChangeKeepsDraft() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "iron sword");
        state.recordLocalEdit(false, true, "Sharp");

        // 等价栈的新副本 / 数量 1→2：sameItemAndComponents 仍为 true。
        assertEquals("Sharp", state.effectiveName(false, true, "iron sword"));
        assertEquals("Sharp", state.effectiveName(false, true, "iron sword"));
        assertEquals("Sharp", state.draft(), "计数变动保留编辑");
    }

    // ---- 真实换槽：开新一轮 ----

    @Test
    void differentItemOpensNewRound() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "iron sword");
        state.recordLocalEdit(false, true, "Sharp");

        assertEquals("diamond sword", state.effectiveName(false, false, "diamond sword"),
                "换物品后改用新槽默认名");
        assertNull(state.draft(), "换物品必须丢掉旧草稿");
    }

    @Test
    void componentMutationOpensNewRound() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "iron sword");
        state.recordLocalEdit(false, true, "Sharp");

        assertEquals("iron sword", state.effectiveName(false, false, "iron sword"),
                "组件变了（same=false）就是新输入，回落到服务端值");
        assertNull(state.draft());
    }

    @Test
    void emptiedSlotShowsEmptyAndClearsDraft() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "iron sword");
        state.recordLocalEdit(false, true, "Sharp");

        assertEquals("", state.effectiveName(true, false, "Sharp"), "空槽显示空串");
        assertNull(state.draft());
    }

    @Test
    void emptySlotNeverRecordsDraft() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        assertEquals("", state.effectiveName(true, false, ""));

        state.recordLocalEdit(true, true, "typed");
        assertNull(state.draft(), "空槽里的输入不该在下一轮复活");
        assertEquals("", state.effectiveName(true, true, "typed"));
    }

    @Test
    void refillingAfterEmptyStartsFreshRound() {
        AnvilNameSync.DraftState state = new AnvilNameSync.DraftState();
        state.effectiveName(false, false, "iron sword");
        state.recordLocalEdit(false, true, "Sharp");
        assertEquals("", state.effectiveName(true, false, "Sharp"));

        assertEquals("apple", state.effectiveName(false, false, "apple"), "空→非空是新一轮");
        assertNull(state.draft());
    }

    @Test
    void twoMenusKeepSeparateDrafts() {
        AnvilNameSync.DraftState first = new AnvilNameSync.DraftState();
        AnvilNameSync.DraftState second = new AnvilNameSync.DraftState();
        first.effectiveName(false, false, "shared");
        second.effectiveName(false, false, "shared");

        first.recordLocalEdit(false, true, "menu-a");
        second.recordLocalEdit(false, true, "menu-b");

        assertEquals("menu-a", first.effectiveName(false, true, "shared"));
        assertEquals("menu-b", second.effectiveName(false, true, "shared"));
    }
}
