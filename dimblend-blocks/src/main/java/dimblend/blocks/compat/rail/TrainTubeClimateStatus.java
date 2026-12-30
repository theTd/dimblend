package dimblend.blocks.compat.rail;

/**
 * 单个管道节点（或分量）的温控供应快照。
 *
 * @param mode          热气 / 冷气 / 中和 / 无
 * @param activeVents   当前实际排放中的出风口（烟囱）数量
 * @param totalCapacity 本管网所有有效高压水泵叠加后的可供应出风口上限
 */
public record TrainTubeClimateStatus(TrainTubeClimateMode mode, int activeVents, int totalCapacity) {

    public static final TrainTubeClimateStatus NONE = new TrainTubeClimateStatus(TrainTubeClimateMode.NONE, 0, 0);

    public TrainTubeClimateStatus {
        mode = mode == null ? TrainTubeClimateMode.NONE : mode;
        activeVents = Math.max(0, activeVents);
        totalCapacity = Math.max(0, totalCapacity);
    }

    public boolean isActive() {
        return mode != TrainTubeClimateMode.NONE;
    }
}
