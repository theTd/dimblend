package dimblend.blocks.power.solar;

import dimblend.blocks.power.PowerCompat;
import dimblend.blocks.power.PowerLevelAccess;
import dimblend.blocks.power.PowerSky;
import dimblend.blocks.power.solar.SolarPanelRules.PrecipitationKind;
import dimblend.blocks.power.solar.SolarPanelRules.ScheduleMode;
import dimblend.blocks.power.solar.SolarPanelRules.SolarRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;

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
        return SolarPanelRules.combine(true, regionFactor, isRaining(level, worldPos));
    }

    /**
     * 是否处于降雨/降雪/雷暴衰减。
     *
     * <p>原版 {@code Level#isRainingAt} 只认 {@code Biome.Precipitation.RAIN}，雪地下雪会误判为晴天。
     * 这里在全局天气处于雨/雪/雷暴态时，按投影位置的本地群系 {@code getPrecipitationAt(above)} 同时接受
     * {@code RAIN} 与 {@code SNOW}、排除 {@code NONE}（沙漠/恶地等无降水群系）；区块未加载时不触发同步加载。</p>
     */
    public static boolean isRaining(Level level, BlockPos worldPos) {
        boolean weatherActive = level.isRaining() || level.isThundering();
        if (!weatherActive) {
            return false;
        }
        BlockPos above = worldPos.above();
        Biome biome = PowerLevelAccess.biomeNow(level, above);
        if (biome == null) {
            return !level.dimension().equals(Level.OVERWORLD);
        }
        Biome.Precipitation mcPrecip = biome.getPrecipitationAt(above);
        PrecipitationKind kind = switch (mcPrecip) {
            case RAIN -> PrecipitationKind.RAIN;
            case SNOW -> PrecipitationKind.SNOW;
            case NONE -> PrecipitationKind.NONE;
        };
        return SolarPanelRules.isWeatherDampening(true, kind);
    }
}