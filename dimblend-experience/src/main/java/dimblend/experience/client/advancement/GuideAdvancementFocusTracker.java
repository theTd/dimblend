package dimblend.experience.client.advancement;

/**
 * 成就界面侧「待定位卡片」重试状态机（纯逻辑，无 Minecraft 客户端类型，单测可覆盖）。
 *
 * <p>首帧渲染时目标卡片的页签 / {@code AdvancementWidget} 可能还没到客户端（成就树分页到达、
 * 或其它模组稍后才把节点塞进树里）。旧实现（{@code dimblend$focusPending} 布尔量）在尝试<b>之前</b>
 * 就把它置 {@code false}，一次定位失败就永久放弃，卡片永远不会被居中/跳转。</p>
 *
 * <p>现在 pending 只在定位成功、用户手动点页签、界面关闭或登出时才清除：每次
 * {@code AdvancementsScreen.render} HEAD 与树更新（{@code onAddAdvancementTask} RETURN）都调用
 * {@link #tryStep(boolean)} 重试，直到 widget 出现并居中成功（{@link Step#RESOLVED}）。</p>
 */
public final class GuideAdvancementFocusTracker {
    public enum Step {
        /** 当前没有待定位（未武装 / 已成功 / 已取消）。 */
        IDLE,
        /** 定位成功，pending 已清除，之后不再抢选中页签。 */
        RESOLVED,
        /** 目标 widget 还没出现，保持 pending，下一帧或下次树更新再试。 */
        RETRY
    }

    private boolean pending;
    private int attempts;

    /** {@code init()}（含窗口改尺寸引起的 re-init）之后重新武装首帧定位。 */
    public void arm() {
        pending = true;
        attempts = 0;
    }

    public boolean isPending() {
        return pending;
    }

    /** 自最近一次 {@link #arm()} 以来的定位尝试次数。 */
    public int attempts() {
        return attempts;
    }

    /** 用户手动点了页签 / 界面关闭 / 登出：放弃待定位，之后迟到的树更新也不再把用户拽回当前卡片。 */
    public void cancel() {
        pending = false;
    }

    /**
     * 一次定位尝试窗口：无 pending → {@link Step#IDLE}；定位成功 → {@link Step#RESOLVED}（清除 pending）；
     * 失败 → {@link Step#RETRY}（保持 pending）。
     */
    public Step tryStep(boolean focusSucceeded) {
        if (!pending) {
            return Step.IDLE;
        }
        attempts++;
        if (focusSucceeded) {
            pending = false;
            return Step.RESOLVED;
        }
        return Step.RETRY;
    }
}