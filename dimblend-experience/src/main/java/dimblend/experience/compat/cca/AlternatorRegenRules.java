package dimblend.experience.compat.cca;

/**
 * 交流发电机（{@code createaddition:alternator}）在物理转向架上的再生制动规则
 * （2026-12-28，Item 8）。
 *
 * <p>贴装条件：交流发电机 {@code FACING == DOWN} 且正下方方块为
 * {@code simurail:physics_bogey}。贴装时始终 {@code calculateStressApplied() == 0}
 * （不触发过载 / 过载锁存），由转向架速度与制动力直接驱动转速并按原版 CCA 公式产能。</p>
 */
public final class AlternatorRegenRules {

    /** 无机械输入时内部储电的漏电策略（默认 HOLD_ABOVE_2MS_DRAIN_BELOW）。 */
    public enum DrainMode {
        /** 贴装且车速 >= 2.0 m/s 时豁免漏电；降到 2.0 m/s 以下且未发电时照旧每 tick 扣 250 FE。 */
        HOLD_ABOVE_2MS_DRAIN_BELOW,
        /** 贴装即永久豁免漏电（仅发电衰减，不扣存量）。 */
        NO_DRAIN_ONLY_GEN_DECAY,
        /** 只要本 tick 没有再生发电（regenRpm == 0）就照旧漏电，哪怕车速仍高。 */
        ALWAYS_IDLE_DRAIN_ON_COAST
    }

    /** 再生转速/产能档位（默认 NATIVE_RPM_256_MAX）。 */
    public enum PowerMode {
        /** 原生转速上限 256 RPM，按原版 CCA 公式产电。 */
        NATIVE_RPM_256_MAX,
        /** 视觉转速仍 <= 256 RPM，但额外按质量×减速度放大 FE 输出，上限 1500 FE/t（30,000 FE/s）。 */
        HIGH_BURST_MASS_SCALED,
        /** 温和辅助档：转速上限 128 RPM。 */
        GENTLE_AUX_128_MAX
    }

    public static volatile DrainMode drainMode = DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW;
    public static volatile PowerMode powerMode = PowerMode.NATIVE_RPM_256_MAX;

    /** 低于该车速不进入再生发电（m/s）。 */
    public static final double MIN_ABS_SPEED_MS = 0.05D;
    /** 低速线性衰减拐点：absSpeed < 2.0 m/s 时转速乘 absSpeed / 2.0。 */
    public static final double LOW_SPEED_KNEE_MS = 2.0D;
    public static final float MAX_RPM = 256.0F;
    public static final float GENTLE_MAX_RPM = 128.0F;
    /** 判定"正在减速"的最小速度差（m/s per tick）：放宽至 0.001 以免重载/弱刹在单步微抖动下断档。 */
    public static final double DECEL_THRESHOLD_MS = 0.001D;
    /** HIGH_BURST_MASS_SCALED 单 tick 额外产能上限（FE/t，= 30,000 FE/s）。 */
    public static final double BURST_FE_PER_TICK_CAP = 1500.0D;
    /** 漏电豁免阈值（m/s）。 */
    public static final double DRAIN_HOLD_SPEED_MS = 2.0D;

    /**
     * 是否处于再生制动状态：必须同时满足制动信号有效、车速高于下限、且本 tick 实际在减速
     * （满制动但匀速或加速时不产电，避免与动力对抗白嫖发电）。
     */
    public static boolean isBraking(double previousAbsSpeedMs, double absSpeedMs, double brakeStrength,
            boolean fullBrakeApplied) {
        if (!(brakeStrength > 0.0D) || !(absSpeedMs > MIN_ABS_SPEED_MS)) {
            return false;
        }
        return previousAbsSpeedMs - absSpeedMs > DECEL_THRESHOLD_MS;
    }

    /**
     * 再生目标转速（RPM）：raw = absSpeed * 4.0 * (0.5 + 1.5 * max(brakeStrength, decelFactor))，
     * 钳到 [0, 256]（GENTLE_AUX_128_MAX 钳到 128），absSpeed < 2.0 时再线性乘 absSpeed / 2.0。
     */
    public static float regenRpm(double absSpeedMs, double brakeStrength, double decelFactor, PowerMode mode) {
        if (!(absSpeedMs > MIN_ABS_SPEED_MS)) {
            return 0.0F;
        }
        PowerMode effectiveMode = mode == null ? PowerMode.NATIVE_RPM_256_MAX : mode;
        double cap = effectiveMode == PowerMode.GENTLE_AUX_128_MAX ? GENTLE_MAX_RPM : MAX_RPM;
        double effectiveness = Math.max(Math.max(0.0D, brakeStrength), Math.max(0.0D, decelFactor));
        double raw = absSpeedMs * 4.0D * (0.5D + 1.5D * effectiveness);
        double rpm = Math.min(cap, Math.max(0.0D, raw));
        if (absSpeedMs < LOW_SPEED_KNEE_MS) {
            rpm *= absSpeedMs / LOW_SPEED_KNEE_MS;
        }
        return (float) Math.max(0.0D, rpm);
    }

    public static float regenRpm(double absSpeedMs, double brakeStrength, double decelFactor) {
        return regenRpm(absSpeedMs, brakeStrength, decelFactor, powerMode);
    }

    /**
     * HIGH_BURST_MASS_SCALED 额外产能（FE/t）：massKg * 减速度 * 0.25，钳到 [0, 1500]。
     * 质量缺省时按 0 处理（不额外产出）。
     */
    public static int burstFePerTick(double absSpeedMs, double massKg, double decelMs2) {
        if (!(absSpeedMs > MIN_ABS_SPEED_MS) || !(massKg > 0.0D) || !(decelMs2 > 0.0D)) {
            return 0;
        }
        double fe = massKg * decelMs2 * 0.25D;
        return (int) Math.round(Math.max(0.0D, Math.min(BURST_FE_PER_TICK_CAP, fe)));
    }

    /**
     * 贴装于物理转向架的交流发电机本 tick 是否执行 250 FE/t 储能衰减（独立于普通交流发电机的产电判定）。
     *
     * <ul>
     *   <li>{@link DrainMode#HOLD_ABOVE_2MS_DRAIN_BELOW}：车速 &lt; 2.0 m/s 时恒执行衰减（含低速制动段），
     *       &gt;= 2.0 m/s 时保电不漏；</li>
     *   <li>{@link DrainMode#NO_DRAIN_ONLY_GEN_DECAY}：不扣存量；</li>
     *   <li>{@link DrainMode#ALWAYS_IDLE_DRAIN_ON_COAST}：未处于再生发电时即扣存量。</li>
     * </ul>
     */
    public static boolean shouldDrainWhenBogeyMounted(DrainMode mode, double bogeySpeedMs, boolean regenActive) {
        DrainMode effectiveMode = mode == null ? DrainMode.HOLD_ABOVE_2MS_DRAIN_BELOW : mode;
        return switch (effectiveMode) {
            case HOLD_ABOVE_2MS_DRAIN_BELOW -> bogeySpeedMs < DRAIN_HOLD_SPEED_MS;
            case NO_DRAIN_ONLY_GEN_DECAY -> false;
            case ALWAYS_IDLE_DRAIN_ON_COAST -> !regenActive;
        };
    }

    /** 贴装交流发电机是否跳过本 tick 的无输入漏电（兼容旧调用方，等价于 {@code !shouldDrainWhenBogeyMounted}）。 */
    public static boolean shouldSkipIdleDrain(DrainMode mode, boolean bogeyMounted, double bogeySpeedMs,
            boolean regenActive) {
        if (!bogeyMounted) {
            return false;
        }
        return !shouldDrainWhenBogeyMounted(mode, bogeySpeedMs, regenActive);
    }

    /**
     * R2-2：上一 tick 由转向架再生接管、本 tick 脱离转向架且没有真实外部动力源时，
     * 必须立即清零残留的模拟转速，避免在 Create 周期动力校验（60 tick）前继续白嫖发电。
     */
    public static boolean shouldClearResidualSpeed(boolean wasRegenControlled, boolean nowMounted,
            boolean hasExternalSource) {
        return wasRegenControlled && !nowMounted && !hasExternalSource;
    }

    private AlternatorRegenRules() {
    }
}