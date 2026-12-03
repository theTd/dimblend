package dimblend.experience.compat.sophisticated;

import net.minecraft.world.item.ItemStack;

/**
 * 精妙背包「铁砧升级」页：第一槽名称的本地草稿所有权（只作用于客户端容器实例）。
 *
 * <p>上游每次 {@code setUpgradeWrapper} 都会把主手槽里"发那一刻"的旧名称同步回来，
 * 并原样写进输入框（{@code setValue} 顺带把光标挪到末尾），于是连续输入会被逐字回滚、
 * 光标每 tick 跳位。这里给客户端容器一个"当前槽位是什么 + 用户改成了什么"的状态：
 *
 * <ul>
 *   <li>槽没换（等价栈、同栈副本、仅数量变动）→ 本地草稿始终优先，服务器回包不覆盖；</li>
 *   <li>槽换了（物品或组件变动、空↔非空）→ 开新一轮，丢掉旧草稿，改用服务器值；</li>
 *   <li>空槽 → 显示 {@code ""}（与上游清空分支一致）；</li>
 *   <li>从未写过草稿 → 继续采用 wrapper 的服务器更新（别人改的名字、退服重连都照常生效）。</li>
 * </ul>
 *
 * <p>草稿只改客户端显示与 delegate 的改名输入，不改变发包节奏：每个按键照旧
 * {@code sendDataToServer} 一次，服务端仍是名称唯一权威。</p>
 */
public final class AnvilNameSync {

    private final DraftState state = new DraftState();

    /** 第一槽最近一次观察到的栈副本；{@code null} 表示还没建立快照。 */
    private ItemStack lastInput;

    /** 记录一次真实的本地输入（{@code AnvilUpgradeTab#onNameChanged} → 容器 {@code setItemName}）。 */
    public void recordLocalEdit(ItemStack input, String value) {
        boolean empty = isEmpty(input);
        boolean same = sameItemAndComponents(input);
        refreshSnapshot(input, empty);
        state.recordLocalEdit(empty, same, value);
    }

    /** 当前应对界面与 delegate 生效的名称（{@code input} 为第一槽当前内容）。 */
    public String effectiveName(ItemStack input, String syncedName) {
        boolean empty = isEmpty(input);
        boolean same = sameItemAndComponents(input);
        refreshSnapshot(input, empty);
        return state.effectiveName(empty, same, syncedName);
    }

    /**
     * 判定完之后再刷新副本：先比值再覆盖，顺序反了会把"组件原地突变"当成没变。
     * 每次刷新而不是只在变更时刷新，是因为计数变动也算同一输入（比较本身忽略数量）。
     */
    private void refreshSnapshot(ItemStack input, boolean empty) {
        lastInput = empty ? null : input.copy();
    }

    /** 与 {@link ItemStack#isSameItemSameComponents} 同口径：物品 + 组件，忽略数量。 */
    private boolean sameItemAndComponents(ItemStack input) {
        if (lastInput == null || input == null || input.isEmpty() != lastInput.isEmpty()) {
            return false;
        }
        return ItemStack.isSameItemSameComponents(lastInput, input);
    }

    private static boolean isEmpty(ItemStack stack) {
        return stack == null || stack.isEmpty();
    }

    /**
     * 纯状态机：入参全是原始布尔 / 字符串，不碰 {@code ItemStack} 与注册表，
     * 便于 {@code AnvilNameSyncTest} 按真实接线顺序驱动。
     */
    static final class DraftState {

        private boolean primed;
        private boolean lastEmpty;
        private String draft;

        /** 真实输入：先观察槽，只有非空槽才记草稿（空串本身是合法草稿）。 */
        void recordLocalEdit(boolean empty, boolean sameItemAndComponents, String value) {
            observeSlot(empty, sameItemAndComponents);
            if (!empty) {
                draft = value == null ? "" : value;
            }
        }

        /** 当前有效名称：空槽空串；有草稿永远是草稿；否则采用服务器值。 */
        String effectiveName(boolean empty, boolean sameItemAndComponents, String syncedName) {
            observeSlot(empty, sameItemAndComponents);
            if (empty) {
                return "";
            }
            if (draft != null) {
                return draft;
            }
            return syncedName == null ? "" : syncedName;
        }

        String draft() {
            return draft;
        }

        boolean primed() {
            return primed;
        }

        /** 槽变更就开新一轮（清草稿）；未变更保留草稿。 */
        private void observeSlot(boolean empty, boolean sameItemAndComponents) {
            if (!isSlotChange(empty, sameItemAndComponents)) {
                return;
            }
            primed = true;
            lastEmpty = empty;
            draft = null;
        }

        private boolean isSlotChange(boolean empty, boolean sameItemAndComponents) {
            if (!primed) {
                return true;
            }
            if (lastEmpty || empty) {
                return lastEmpty != empty;
            }
            return !sameItemAndComponents;
        }
    }
}
