package dimblend.blocks.compat.rail;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * 正在通过列车加压管道排放热气/冷气的一处烟囱出风口。
 *
 * @param smokestackPos 出风口所在的烟囱方块位置
 * @param outletFace    出风方向（从烟囱指向出风侧空气格）
 * @param airPos        紧邻出风口的第一格空气位置（扩散起点）
 * @param mode          {@link TrainTubeClimateMode#HOT} 或 {@link TrainTubeClimateMode#COLD}
 */
public record TrainTubeActiveVent(BlockPos smokestackPos, Direction outletFace, BlockPos airPos,
        TrainTubeClimateMode mode) {

    public TrainTubeActiveVent {
        smokestackPos = smokestackPos.immutable();
        airPos = airPos.immutable();
    }
}
