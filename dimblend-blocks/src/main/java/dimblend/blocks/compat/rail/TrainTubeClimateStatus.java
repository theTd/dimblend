package dimblend.blocks.compat.rail;

/**
 * 单个管道节点（或分量）的温控供应快照。
 *
 * @param mode          热气 / 冷气 / 中和 / 无
 * @param activeVents   当前已启动（处于开启状态）的出风口（烟囱）数量；即便供应不足导致部分未能实际出风，仍会计入
 * @param totalVents    本管网连通的全部敞开烟囱出风口总量（含未启动/空车厢/超上限出风口）
 * @param totalCapacity 本管网所有有效高压水泵叠加后的最大可支持出风口数量
 */
public record TrainTubeClimateStatus(TrainTubeClimateMode mode, int activeVents, int totalVents, int totalCapacity) {

    public static final TrainTubeClimateStatus NONE = new TrainTubeClimateStatus(TrainTubeClimateMode.NONE, 0, 0, 0);

    public TrainTubeClimateStatus(TrainTubeClimateMode mode, int activeVents, int totalCapacity) {
        this(mode, activeVents, activeVents, totalCapacity);
    }

    public TrainTubeClimateStatus {
        mode = mode == null ? TrainTubeClimateMode.NONE : mode;
        activeVents = Math.max(0, activeVents);
        totalVents = Math.max(activeVents, totalVents);
        totalCapacity = Math.max(0, totalCapacity);
    }

    public boolean isActive() {
        return mode != TrainTubeClimateMode.NONE;
    }

    /** 已启动的烟囱数量是否超过最大可供应数量（仅在 启动 > 供应 时为超限）。 */
    public boolean isOverCapacity() {
        return TrainTubeHvacRules.isVentOverCapacity(activeVents, totalCapacity);
    }
}
