package dimblend.experience.compat.create;

import java.lang.ref.WeakReference;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.core.Direction;

/**
 * 分液池补水“自愈”的去重账本：每个（池面方向，修复种类）最多记一次，直到调用方明确报告该面恢复正常才清账。
 *
 * <p>为什么需要两套种类而不是一个“face”键：同一个面可能连续踩到两种坏态——例如先被泵判死分支
 * （零外压），补上压力之后又因为 FluidNetwork 的 targets 掉项而断供。两种修复动作不同
 * （{@code propagateChangedPipe} vs {@code FluidNetwork#reset()}），必须各自记账，否则第二种
 * 坏态会被第一笔旧账挡住。</p>
 *
 * <p>去重语义：{@link #claim} 只在“这面这动作上次记得的令牌不是同一个对象”时返回 true。
 * 令牌用弱引用持有——Create 重建 FlowSource / PipeConnection / FluidNetwork 后旧对象会被回收，
 * 回收后槽位清空，下一次同类坏态可以再修一次。这正是“只在状态真的变化时动手”的判据：
 * 同一个 PumpBlockEntity 断电不动时连接对象不变，于是 {@code REPRESSURIZE} 只触发一次，
 * 不会每 20 tick 刷一次 {@code propagateChangedPipe}。</p>
 *
 * <p>纯逻辑（只依赖原版 {@link Direction}），单元测试见
 * {@code DrainEndpointRecoveryTest}。</p>
 */
public final class DrainEndpointRecovery {

    /** 一次自愈要走的 Create 入口。 */
    public enum Action {
        /** 上游 {@code FluidNetwork#targets} 丢了仍然有效的目标：重搜路由（{@code FluidNetwork#reset()}）。 */
        RESET_ROUTING,
        /** 管口已认成分液池但该面没有任何外压：重跑一次压力分发（{@code propagateChangedPipe}）。 */
        REPRESSURIZE
    }

    private final Map<Direction, Map<Action, WeakReference<Object>>> claims = new EnumMap<>(Direction.class);

    /**
     * 记一笔并返回“是否应该现在动手”。令牌为空、方向为空时不动手（返回 false）。
     * 同一（面，动作）重复提交同一个令牌返回 false。
     */
    public boolean claim(Direction face, Action action, Object token) {
        if (face == null || action == null || token == null) {
            return false;
        }
        Map<Action, WeakReference<Object>> byAction = claims.get(face);
        if (byAction == null) {
            byAction = new EnumMap<>(Action.class);
            claims.put(face, byAction);
        }
        WeakReference<Object> previous = byAction.get(action);
        if (previous != null && previous.get() == token) {
            return false;
        }
        byAction.put(action, new WeakReference<>(token));
        return true;
    }

    /** 该面这一类坏态已经恢复：清掉旧账，允许下次再修。 */
    public void forget(Direction face, Action action) {
        Map<Action, WeakReference<Object>> byAction = claims.get(face);
        if (byAction == null) {
            return;
        }
        byAction.remove(action);
        if (byAction.isEmpty()) {
            claims.remove(face);
        }
    }

    /** 该面整体恢复（无管道/无接口/不再是分液池目标）：所有动作全部清账。 */
    public void forget(Direction face) {
        claims.remove(face);
    }

    /** 已记录的（面，动作）笔数，仅供单测与诊断。 */
    public int size() {
        int size = 0;
        for (Map<Action, WeakReference<Object>> byAction : claims.values()) {
            size += byAction.size();
        }
        return size;
    }

    /** 清理已被回收的令牌，防止长期运行时 EnumMap 里堆空壳。 */
    public void prune() {
        Iterator<Map.Entry<Direction, Map<Action, WeakReference<Object>>>> outer = claims.entrySet().iterator();
        while (outer.hasNext()) {
            Map<Action, WeakReference<Object>> byAction = outer.next().getValue();
            byAction.values().removeIf(reference -> reference.get() == null);
            if (byAction.isEmpty()) {
                outer.remove();
            }
        }
    }
}
