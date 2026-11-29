package dimblend.experience.compat.tacz;

/**
 * TACZ「长按换弹键 = 检视、短按 = 换弹」的状态机（2026-11-29 用户口径）。
 *
 * <p>纯逻辑，不引用任何 TACZ / Minecraft 类型（便于单测与断线复位）：
 * <ul>
 *   <li>{@link #press}：按下即进入 {@link State#PRESSED}，并返回 {@link Action#SUPPRESS}
 *       —— 吞掉这一次按键事件，阻止 TACZ 原版"按下立刻换弹"；</li>
 *   <li>{@link #poll}：每客户端 tick 调用，按住满 {@link #HOLD_TO_INSPECT_MS} 毫秒即转入
 *       {@link State#INSPECTING} 并返回 {@link Action#INSPECT}（只返回一次）；</li>
 *   <li>{@link #release}：松开时按下不足阈值返回 {@link Action#RELOAD}（补上换弹）；
 *       已经检视过则什么都不做；松开时已超过阈值但仍未 poll 到（少见，如掉帧）则补一次检视。</li>
 * </ul>
 * 时间统一用毫秒（{@code Util.getMillis()} / {@code System.currentTimeMillis()} 均可），
 * 与服务端 tick 无关，掉线/暂停时由 {@link #reset()} 复位。</p>
 */
public final class TaczReloadInspect {

    /** 长按阈值：400 毫秒（20 tick/s 约 8 tick）。 */
    public static final long HOLD_TO_INSPECT_MS = 400L;

    /** 状态。 */
    public enum State {
        /** 换弹键没按。 */
        IDLE,
        /** 按住了但还没到阈值：此时仍是"蓄势换弹"。 */
        PRESSED,
        /** 已触发检视：HUD 左侧弹匣数显示 {@code ---}，直到松键。 */
        INSPECTING
    }

    /** 状态机对外返回的一次性动作。 */
    public enum Action {
        /** 什么都不做。 */
        NONE,
        /** 吞掉这次按键事件（阻止原版按下即换弹）。 */
        SUPPRESS,
        /** 执行换弹（短按松手时补发）。 */
        RELOAD,
        /** 执行检视（长按达标时）。 */
        INSPECT
    }

    private static State state = State.IDLE;

    /** 本次按下的起始时间（毫秒）；仅 {@link State#PRESSED} / {@link State#INSPECTING} 期间有效。 */
    private static long pressStartMs;

    /** 当前状态。 */
    public static State state() {
        return state;
    }

    /** 是否处于"已触发检视"（HUD 用它决定是否把弹匣数画成 {@code ---}）。 */
    public static boolean isInspecting() {
        return state == State.INSPECTING;
    }

    /** 是否按着换弹键（不论是否已进入检视）。 */
    public static boolean isPressing() {
        return state != State.IDLE;
    }

    /**
     * 按下换弹键。
     *
     * @return 恒为 {@link Action#SUPPRESS}
     */
    public static Action press(long nowMs) {
        state = State.PRESSED;
        pressStartMs = nowMs;
        return Action.SUPPRESS;
    }

    /**
     * 每 tick 轮询：按住满阈值就转检视（只返回一次 {@link Action#INSPECT}）。
     */
    public static Action poll(long nowMs) {
        if (state != State.PRESSED) {
            return Action.NONE;
        }
        if (nowMs - pressStartMs >= HOLD_TO_INSPECT_MS) {
            state = State.INSPECTING;
            return Action.INSPECT;
        }
        return Action.NONE;
    }

    /**
     * 松开换弹键。
     *
     * <p>不足阈值 → {@link Action#RELOAD}（短按）；已经检视过 → {@link Action#NONE}；
     * 刚好跨过阈值但没被 {@link #poll} 抓到的边角情况 → {@link Action#INSPECT}
     * （动作照做，但状态已复位，所以 HUD 占位符不会出现——该分支只可能发生在客户端 tick
     * 被跳过时，正常游玩中 {@code ClientTickEvent.Post} 每 tick 都会追平阈值，不可达）。</p>
     */
    public static Action release(long nowMs) {
        if (state == State.IDLE) {
            return Action.NONE;
        }
        State previous = state;
        long elapsed = nowMs - pressStartMs;
        reset();
        if (previous == State.INSPECTING) {
            return Action.NONE;
        }
        return elapsed >= HOLD_TO_INSPECT_MS ? Action.INSPECT : Action.RELOAD;
    }

    /**
     * 判断一条 TACZ 动画轨道名是否为检视动画（覆盖 {@code inspect}、{@code inspect_empty}、
     * {@code inspect_xmag} 等变体）。
     */
    public static boolean isInspectAnimationName(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        return name.regionMatches(true, 0, "inspect", 0, "inspect".length());
    }

    /**
     * 决定 HUD 左侧枪内弹药数是否显示真实数字（否则替换为 {@code ---}）。
     *
     * <p>用户口径（2026-11-29）：非检视时隐藏左侧枪内弹药数，仅检视期间显示真实数字。</p>
     */
    public static String formatAmmoCountForHud(String original, boolean inspecting) {
        return inspecting ? original : "---";
    }

    /** 复位（断线、打开界面、失去焦点、关键帧丢失时调用）。 */
    public static void reset() {
        state = State.IDLE;
        pressStartMs = 0L;
    }

    private TaczReloadInspect() {
    }
}
