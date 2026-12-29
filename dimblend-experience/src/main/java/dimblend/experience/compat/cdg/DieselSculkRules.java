package dimblend.experience.compat.cdg;

/**
 * 批次 1229 N6（按玩家决策页确认口径）：三款柴油机运转时周期性随机激活半径内潜声传感器，
 * 以及消音器在三款柴油机上的差异化规则。
 *
 * <ul>
 *   <li>周期：每 8 秒（160 tick）触发一次随机脉冲；</li>
 *   <li>无消音器半径：小型 24 格，模块化 / 大型 48 格；</li>
 *   <li>模块化多方块整组计 1 台（仅主控段计时）；</li>
 *   <li>消音器规则：
 *     <ul>
 *       <li>小型柴油机：可装消音器，装后完全静默（0 格）；</li>
 *       <li>单台模块化柴油机（length == 1）：可装消音器，装后完全静默（0 格）；</li>
 *       <li>连组模块化柴油机（length &gt; 1）：禁止装消音器，已装时连组即弹出；</li>
 *       <li>大型柴油机：可装消音器，装后触发半径减半（48 × 50% = 24 格）。</li>
 *     </ul>
 *   </li>
 * </ul>
 */
public final class DieselSculkRules {

    public static final int INTERVAL_TICKS = 160;
    public static final int SMALL_RADIUS_BLOCKS = 24;
    public static final int LARGE_RADIUS_BLOCKS = 48;
    public static final int HUGE_SILENCED_RADIUS_BLOCKS = 24;

    public static final int ACTIVATE_POWER = 15;
    public static final int ACTIVATE_FREQUENCY = 15;

    public static final int MIN_PARTICLE_TICKS = 20;
    public static final int MAX_PARTICLE_TICKS = 60;

    public static final boolean MODULAR_PER_MULTIBLOCK = true;

    public enum EngineKind {
        SMALL,
        MODULAR,
        HUGE
    }

    private DieselSculkRules() {
    }

    /** 当前引擎在是否装备消音器时的有效潜声触发半径（0 表示完全静默不触发）。 */
    public static int effectiveRadius(EngineKind kind, boolean hasSilencer) {
        return switch (kind) {
            case SMALL -> hasSilencer ? 0 : SMALL_RADIUS_BLOCKS;
            case MODULAR -> hasSilencer ? 0 : LARGE_RADIUS_BLOCKS;
            case HUGE -> hasSilencer ? HUGE_SILENCED_RADIUS_BLOCKS : LARGE_RADIUS_BLOCKS;
        };
    }

    /** 消音器是否允许装备在该引擎上：连组模块化（length &gt; 1）禁止装备。 */
    public static boolean canInstallSilencer(EngineKind kind, int modularLength) {
        if (kind == EngineKind.MODULAR) {
            return modularLength <= 1;
        }
        return true;
    }

    /** 返回本台引擎当前的有效触发半径；{@code <= 0} 表示本次不计时不触发。 */
    public static int activePulseRadius(
            EngineKind kind, boolean running, boolean isControllerSegment, boolean hasSilencer) {
        if (!running) {
            return 0;
        }
        if (kind == EngineKind.MODULAR && MODULAR_PER_MULTIBLOCK && !isControllerSegment) {
            return 0;
        }
        return effectiveRadius(kind, hasSilencer);
    }

    /**
     * 声波粒子抵达时是否允许安全激活目标潜声传感器（不触发主线程阻塞加载区块）：
     * <ul>
     *   <li>无论主世界还是 Sable plot，目标区块必须已加载（{@code getChunkNow != null}）；</li>
     *   <li>主世界传感器额外要求 3×3 邻域区块均已加载；</li>
     *   <li>Sable plot 传感器额外要求所在 {@code ServerSubLevel} 仍存活且未被移除。</li>
     * </ul>
     */
    public static boolean canFireSensorNow(
            boolean mainWorld, boolean chunkLoaded, boolean neighborhoodLoaded, boolean subLevelAlive) {
        if (!chunkLoaded) {
            return false;
        }
        return mainWorld ? neighborhoodLoaded : subLevelAlive;
    }

    /** 声波粒子从引擎飞向传感器的到达刻数（20~60 tick，距离越远越久，肉眼清晰可见）。 */
    public static int particleArrivalTicks(double distanceBlocks) {
        if (!Double.isFinite(distanceBlocks) || distanceBlocks <= 0.0D) {
            return MIN_PARTICLE_TICKS;
        }
        int ticks = (int) Math.round(distanceBlocks * 1.25D);
        return Math.max(MIN_PARTICLE_TICKS, Math.min(MAX_PARTICLE_TICKS, ticks));
    }
}
