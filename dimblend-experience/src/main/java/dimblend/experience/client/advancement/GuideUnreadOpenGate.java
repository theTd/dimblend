package dimblend.experience.client.advancement;

import java.lang.ref.WeakReference;

/**
 * 成就界面「打开确认」闸门（纯逻辑，无 Minecraft 客户端类型，单测可覆盖）。
 *
 * <p>{@code Minecraft.setScreen} 里 {@code ScreenEvent.Opening} 在界面真正显示<b>之前</b>触发：
 * 事件可能被其它模组取消（原界面保持不动），其它监听器也可能把 {@code event.getNewScreen()}
 * 换成别的界面（本次打开被替换）。旧实现直接在 {@code Opening} 里快照并清空未读，一旦打开被
 * 取消/替换，未读卡片就白白丢失、导览会话也起在了根本没打开的界面上。</p>
 *
 * <p>现在把流程拆成「请求 → 确认」：{@code Opening} 里只登记 {@link #openRequested(Object)}，并用
 * {@link WeakReference} 绑定本次要打开的 {@code Screen} 实例；只有 {@code AdvancementsScreen.init()}
 * 真的在该实例上执行才调 {@link #confirmInit(Object)} 结算未读快照 + 开启导览会话并收起 HUD（按引用相等判断，
 * 窗口改尺寸再次 init 同一实例不重复结算；已打开界面因改尺寸 re-init 也不会误消费另一个被取消打开的陈旧登记）。
 * 打开被取消/被替换时 {@code Opening} / {@code ScreenEvent.Init.Post} 调 {@link #openAbandoned()} 或
 * {@link #abandonIfNot(Object)} 撤销请求；登出调 {@link #reset()} 清干净。未读本身只在悬停确认时按单卡移除，
 * 打开确认不会清空服务端未读。</p>
 */
public final class GuideUnreadOpenGate {
    private static WeakReference<Object> pendingScreen = new WeakReference<>(null);
    private static boolean pending;
    private static boolean committed;

    private GuideUnreadOpenGate() {
    }

    /**
     * {@code ScreenEvent.Opening}：{@code newScreen} 是（且仍未被取消的）成就界面 → 登记一次待确认的打开，
     * 并绑定该界面实例本身。
     */
    public static void openRequested(Object screen) {
        pending = screen != null;
        pendingScreen = new WeakReference<>(screen);
        committed = false;
    }

    /** 打开被取消 / {@code newScreen} 被换成别的界面（{@code ScreenEvent.Init.Post} 看到的实际界面不是成就界面）。 */
    public static void openAbandoned() {
        pending = false;
        pendingScreen = new WeakReference<>(null);
    }

    /** 实际执行 init 的界面不是登记的待确认实例（{@code newScreen} 被换成了另一个成就界面实例）→ 撤销登记。 */
    public static void abandonIfNot(Object screen) {
        if (pending && pendingScreen.get() != screen) {
            openAbandoned();
        }
    }

    /**
     * {@code AdvancementsScreen.init()} 真正执行时调用，{@code screen} 是正在 init 的界面实例（{@code this}）。
     * 返回 {@code true} 表示这是本次打开请求在<b>同一实例</b>上的第一次结算：调用方应立刻快照未读、开启
     * 导览会话并收起 HUD（不发服务端全清包）；返回 {@code false} 表示没有待确认的打开、实例不匹配（被取消的
     * 打开残留的登记 / 被替换 / 已打开的旧界面 re-init）或已结算过，什么都不该动。
     */
    public static boolean confirmInit(Object screen) {
        if (!pending) {
            return false;
        }
        Object target = pendingScreen.get();
        if (target == null) {
            openAbandoned();
            return false;
        }
        if (screen == null || target != screen) {
            return false;
        }
        pending = false;
        pendingScreen = new WeakReference<>(null);
        committed = true;
        return true;
    }

    public static boolean isPending() {
        return pending && pendingScreen.get() != null;
    }

    /** 当前这次打开是否已经结算过未读快照 / 导览会话（用于诊断/单测）。 */
    public static boolean isCommitted() {
        return committed;
    }

    /** 登出 / 换角色：清空全部状态。 */
    public static void reset() {
        pending = false;
        pendingScreen = new WeakReference<>(null);
        committed = false;
    }
}