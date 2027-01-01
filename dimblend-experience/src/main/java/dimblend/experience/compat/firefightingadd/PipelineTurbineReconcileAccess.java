package dimblend.experience.compat.firefightingadd;

/**
 * 管道叶轮机零流立即对账桥接接口（位于普通包，供 {@link PipelineTurbineFlowTracker}
 * 在 {@code LevelTickEvent.Post} 无编译期三方依赖地将失流叶轮机清零）。
 */
public interface PipelineTurbineReconcileAccess {

    /** 立刻以 0 管压刷新叶轮机协调器状态与输出转速/容量。 */
    void dimblend$reconcileZeroFlow();
}
