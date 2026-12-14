package dimblend.experience.compat.create.stockkeeperrequest;

/**
 * 仓库管理员送达地址栏「长按 3 秒解锁编辑、失焦/回车/关闭确认并重新上锁」状态机（纯逻辑，可单测）。
 *
 * <p>规则：
 * <ul>
 *   <li>初始与失焦后一律锁定（不可编辑、灰字、拦截点击与右键清空）；</li>
 *   <li>在锁定态左键按住地址栏满 {@link #UNLOCK_TICKS}（60 tick = 3 秒）才解锁进入编辑态；</li>
 *   <li>未满 60 tick 松手（短按）或拖出地址栏矩形即取消本次按压、保持锁定；</li>
 *   <li>长按期间 {@link #holding()} 为 {@code true}，用于驱动管理员图标上方的「长按编辑」提示；</li>
 *   <li>解锁后点击/拖拽选字不会重新上锁；失焦（回车 / 点界面其他位置 / 关闭界面）或窗口缩放重新上锁。</li>
 * </ul>
 */
public final class StockKeeperAddressHold {

    /** 长按解锁所需 tick 数：20 tps × 3s = 60。 */
    public static final int UNLOCK_TICKS = 60;

    /** 本轮是否正按着锁定态的地址栏（按下点落在地址框内）。 */
    private boolean armed;

    /** 是否已按满 60 tick 解锁进入编辑态。 */
    private boolean unlocked;

    /** 本轮已累计的界面 tick。 */
    private int screenTicks;

    /**
     * 左键按下地址栏。
     *
     * <p>已处于编辑态时不做任何改动（再点框内移动光标不会重新上锁）。
     */
    public void press() {
        if (unlocked) {
            return;
        }
        armed = true;
        screenTicks = 0;
    }

    /** 界面每渲染 tick（{@code containerTick}）调一次。 */
    public void tick() {
        if (!armed || unlocked) {
            return;
        }
        screenTicks++;
        if (screenTicks >= UNLOCK_TICKS) {
            unlocked = true;
            armed = false;
        }
    }

    /**
     * 左键松开。
     *
     * <p>若未满 60 tick，直接取消本次按压并保持锁定；若已解锁，则保持编辑态。
     */
    public void release() {
        if (!armed) {
            return;
        }
        armed = false;
        screenTicks = 0;
    }

    /** 光标拖出地址栏矩形：未解锁前取消本次按压；已解锁后选字拖出不锁框。 */
    public void leave() {
        if (!armed || unlocked) {
            return;
        }
        armed = false;
        screenTicks = 0;
    }

    /** 失焦（回车 / 点别处 / 关闭界面）：重新上锁并清零计时。 */
    public void focusLost() {
        armed = false;
        unlocked = false;
        screenTicks = 0;
    }

    /** 窗口尺寸变化重建控件时：重新上锁并作废进行中的计时，防止缩放绕过锁定。 */
    public void resize() {
        focusLost();
    }

    /** 当前是否允许编辑地址栏。 */
    public boolean canEdit() {
        return unlocked;
    }

    /** 是否处于「正在长按但尚未解锁」状态（驱动管理员图标上方的「长按编辑」横幅）。 */
    public boolean holding() {
        return armed && !unlocked;
    }

    /** 是否正按着。 */
    public boolean armed() {
        return armed;
    }

    /** 本轮已累计的整 tick 数。 */
    public int screenTicks() {
        return screenTicks;
    }

    /** 点是否落在矩形内（半开区间）。 */
    public static boolean within(double pointX, double pointY, int x, int y, int width, int height) {
        return pointX >= x && pointX < x + width && pointY >= y && pointY < y + height;
    }

    /**
     * 地址是否需要下发到服务端。
     *
     * <p>仅当此前确实处于可编辑态且内容相对已提交值发生变化时下发，避免锁定态回填或无改动失焦刷空单包。
     */
    public static boolean needsCommit(boolean editable, String current, String committed) {
        if (!editable) {
            return false;
        }
        String a = current == null ? "" : current;
        String b = committed == null ? "" : committed;
        return !a.equals(b);
    }
}
