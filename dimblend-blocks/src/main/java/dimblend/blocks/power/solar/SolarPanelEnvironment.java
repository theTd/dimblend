package dimblend.blocks.power.solar;

import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.PowerSky;
import dimblend.blocks.power.solar.SolarPanelRules.ScheduleMode;
import dimblend.blocks.power.solar.SolarPanelRules.SolarRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * 服务端世界侧的光伏环境采集：把「投影后的世界坐标 / 所在分区 / 遮挡 / 天气 / 时间」
 * 采集出来交给 {@link SolarPanelRules} 的纯函数算最终倍率。
 *
 * <p>投影：{@code dimblend} 在场走 {@code WorldPositions.projectToWorld}（旋转维度/子层级），
 * 否则 Sable 在场走 {@code SableCompanion}，都不在时位置原样使用。遮挡同时检查
 * 投影后的世界列（世界地形/屋顶）与（位于 Sable 子层级时的）plot 列（车厢顶棚）。</p>
 */
public final class SolarPanelEnvironment {
    private SolarPanelEnvironment() {
    }

    /** 当前生效的时刻表/遮挡口径（决策 Q6 锁定：{@code STRICT_ANY_BLOCK_BLOCKS} 严格露天）。 */
    public static ScheduleMode scheduleMode() {
        return SolarPanelRules.ACTIVE_SCHEDULE_MODE;
    }

    /** 计算某块光伏发电板此刻的最终发电倍率（0.0 表示停发）。 */
    public static double factor(ServerLevel level, BlockPos panelPos) {
        ScheduleMode mode = scheduleMode();
        BlockPos worldPos = PowerCompat.projectToWorldPos(level, panelPos);
        String dimensionId = level.dimension().location().toString();
        String lane = PowerCompat.laneAt(level, worldPos.getX());
        SolarRegion region = SolarPanelRules.regionKind(dimensionId, lane);
        if (region == SolarRegion.OTHER) {
            return 0.0D;
        }
        boolean strict = mode == ScheduleMode.STRICT_ANY_BLOCK_BLOCKS;
        boolean unobstructed = !PowerSky.obstructedWorld(level, worldPos, strict)
                && !PowerSky.obstructedSubLevel(level, panelPos, strict);
        if (!unobstructed) {
            return 0.0D;
        }
        long dayTime = region == SolarRegion.SURFACE ? PowerCompat.dayTimeAt(level, worldPos) : 0L;
        double regionFactor = SolarPanelRules.regionFactor(region, dayTime, mode);
        if (regionFactor <= 0.0D) {
            return 0.0D;
        }
        boolean weatherDampened = isRegionWeatherDampening(level, dimensionId, lane);
        return SolarPanelRules.combine(true, regionFactor, weatherDampened);
    }

    /**
     * 所在区域整体天气是否处于雨/雪/雷暴衰减（不以面板所在格群系降水为准，沙漠/恶地阴天同样降功率）。
     *
     * <p>旋转维度 {@code dimblend:rotating} 仅地表带 {@code surface} 受原版全局雨/雷影响，
     * 其余分带强加载时不受地表雨天连坐；原生维度直接以该维度 {@code isRaining || isThundering} 为准。</p>
     */
    public static boolean isRegionWeatherDampening(Level level, String dimensionId, String lane) {
        if (level == null) {
            return false;
        }
        boolean weatherActive = level.isRaining() || level.isThundering();
        return SolarPanelRules.isRegionWeatherDampening(dimensionId, lane, weatherActive);
    }

    /** 便捷重载：根据投影坐标解析维度/分带并判定所在区域整体天气是否降功率（绝不查询或加载群系区块）。 */
    public static boolean isRaining(Level level, BlockPos worldPos) {
        if (level == null) {
            return false;
        }
        String dimensionId = level.dimension().location().toString();
        String lane = level instanceof ServerLevel serverLevel && worldPos != null
                ? PowerCompat.laneAt(serverLevel, worldPos.getX())
                : "";
        return isRegionWeatherDampening(level, dimensionId, lane);
    }
}