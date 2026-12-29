package dimblend.experience.compat.sable;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 批次 1229 N7/N8：列车远程尖啸反馈与监守者安全地面召唤的纯几何与阈值规则。
 */
public final class TrainSculkShriekerRules {

    /** 原版 levelEvent(3007) 仅 64 格，超过 60 格补发尖啸音效给车上归属/同编组乘客。 */
    public static final double REMOTE_SHRIEK_SOUND_DISTANCE = 60.0D;
    /** 原版 Warden.applyDarknessAround 仅 40 格，超过 38 格补发 260 tick 黑暗。 */
    public static final double REMOTE_DARKNESS_DISTANCE = 38.0D;
    /** 原版 playWardenReplySound (vol 5.0) 仅 80 格，超过 72 格补发回复音。 */
    public static final double REMOTE_REPLY_SOUND_DISTANCE = 72.0D;
    /** 与原版 Warden.applyDarknessAround 一致的黑暗持续时长（13 秒）。 */
    public static final int DARKNESS_DURATION_TICKS = 260;
    /** 已有剩余黑暗超过此值时不重复刷新（与原版 MobEffectUtil 200 tick 阈值一致）。 */
    public static final int DARKNESS_REFRESH_THRESHOLD_TICKS = 200;

    /** 监守者水平外扩排斥边距（格）：确保不会贴车壁、卡车底或刷在车顶。 */
    public static final double TRAIN_EXCLUSION_XZ_MARGIN = 1.8D;
    /** 监守者下方排斥深度（格）：车底以下 3 格内同样禁止生成，杜绝 2.9 格高的监守者钻进车底。 */
    public static final double TRAIN_EXCLUSION_BELOW_MARGIN = 3.5D;
    /** 监守者上方排斥高度（格）：车顶上方同样禁止生成。 */
    public static final double TRAIN_EXCLUSION_ABOVE_MARGIN = 3.0D;

    /** 列车周围地面安全环最小/最大水平搜索距离（格）。 */
    public static final int RING_MIN_RADIUS = 5;
    public static final int RING_MAX_RADIUS = 18;
    /** 监守者实体碰撞箱尺寸（与原版 EntityType.WARDEN 0.9×2.9 一致）。 */
    public static final double WARDEN_HALF_WIDTH = 0.45D;
    public static final double WARDEN_HEIGHT = 2.9D;

    private TrainSculkShriekerRules() {
    }

    public static boolean needsRemoteShriekSound(double distanceBlocks) {
        return Double.isFinite(distanceBlocks) && distanceBlocks > REMOTE_SHRIEK_SOUND_DISTANCE;
    }

    public static boolean needsRemoteDarkness(double distanceBlocks) {
        return Double.isFinite(distanceBlocks) && distanceBlocks > REMOTE_DARKNESS_DISTANCE;
    }

    public static boolean needsRemoteReplySound(double distanceBlocks) {
        return Double.isFinite(distanceBlocks) && distanceBlocks > REMOTE_REPLY_SOUND_DISTANCE;
    }

    /** 把车厢原始世界包围盒扩展成监守者禁区（覆盖车顶、车内与车底）。 */
    public static AABB expandTrainExclusion(AABB subLevelWorldBounds) {
        return new AABB(
                subLevelWorldBounds.minX - TRAIN_EXCLUSION_XZ_MARGIN,
                subLevelWorldBounds.minY - TRAIN_EXCLUSION_BELOW_MARGIN,
                subLevelWorldBounds.minZ - TRAIN_EXCLUSION_XZ_MARGIN,
                subLevelWorldBounds.maxX + TRAIN_EXCLUSION_XZ_MARGIN,
                subLevelWorldBounds.maxY + TRAIN_EXCLUSION_ABOVE_MARGIN,
                subLevelWorldBounds.maxZ + TRAIN_EXCLUSION_XZ_MARGIN);
    }

    /**
     * 解析监守者地面搜索原点：尖啸器位于主世界时直接以其自身为原点；
     * 若尖啸器本身位于 Sable 列车 plot 网格内，则以其投影到主世界的坐标为搜索原点，
     * 使车上尖啸器同样能在列车附近主世界安全地面召唤监守者。
     */
    public static BlockPos resolveSummonSearchOrigin(
            boolean shriekerInPlotGrid, BlockPos shriekerPos, Vec3 projectedWorld) {
        if (shriekerInPlotGrid && projectedWorld != null) {
            return BlockPos.containing(projectedWorld);
        }
        return shriekerPos;
    }

    /**
     * 当 Sable 监守者安全召唤路径发生运行期异常时：一旦确认本次召唤与列车相关（{@code trainOwned}），
     * 必须闭环失败（{@code Optional.of(false)}），严禁回退原版无列车排斥的生成逻辑。
     */
    public static Optional<Boolean> fallbackOnSpawnerFailure(boolean trainOwned) {
        return trainOwned ? Optional.of(false) : Optional.empty();
    }

    /**
     * 判断候选落脚点 {@code (blockX + 0.5, blockY, blockZ + 0.5)} 是否安全脱离全部列车禁区：
     * 既不落入任何列车的水平投影（杜绝车底/车内/车顶），监守者完整碰撞箱也不与任何列车禁区相交。
     */
    public static boolean isClearOfAllTrains(int blockX, int blockY, int blockZ, List<AABB> expandedTrainBoxes) {
        double cx = blockX + 0.5D;
        double cz = blockZ + 0.5D;
        AABB wardenBox = new AABB(
                cx - WARDEN_HALF_WIDTH, blockY, cz - WARDEN_HALF_WIDTH,
                cx + WARDEN_HALF_WIDTH, blockY + WARDEN_HEIGHT, cz + WARDEN_HALF_WIDTH);
        for (AABB train : expandedTrainBoxes) {
            if (cx + WARDEN_HALF_WIDTH > train.minX && cx - WARDEN_HALF_WIDTH < train.maxX
                    && cz + WARDEN_HALF_WIDTH > train.minZ && cz - WARDEN_HALF_WIDTH < train.maxZ) {
                return false;
            }
            if (wardenBox.intersects(train)) {
                return false;
            }
        }
        return true;
    }
}
