package dimblend.experience.compat.propulsion;

/**
 * 燃料电池（{@code createpropulsion:coral_generator}）重做的纯规则（2026-12-28，Item 7）。
 *
 * <p>所有公式参数都从外部实时传入（CCA {@code CommonConfig} 的 fe_at_max_rpm / max_stress /
 * generator_efficiency、dimblend 配置 {@code fuel_cell_extra_loss}、CDG {@code FuelType} 的
 * 组合式 strength/speed），本类不硬编码任何 CCA 数值，只提供安全默认值兜底。</p>
 *
 * <p>玩家拍板锁定（2026-12-28）：{@link #formulaMode} 默认 {@code FULL_STRESS_X10}，最终输出再乘
 * {@link #BALANCE_MULTIPLIER} = 0.50（默认 CCA 配置 480 FE@256rpm / 16384 max_stress / 0.75 efficiency /
 * extraLoss 0.8）：柴油 14,400 FE/s（720 FE/t）、生物柴油与汽油 10,800 FE/s（540 FE/t）、乙醇
 * 5,400 FE/s（270 FE/t）、植物油 4,500 FE/s（225 FE/t）。</p>
 */
public final class FuelCellRules {

    /** 公式档位（可通过 {@link #formulaMode} 切换，默认 FULL_STRESS_X10）。 */
    public enum FormulaMode {
        /** 默认：effectiveRpm = modularStrength / (maxStress / 256)，产能 ×10 燃烧倍率。 */
        FULL_STRESS_X10,
        /** effectiveRpm = min(modularSpeed, modularStrength / (maxStress / 256))，×10。 */
        DIRECT_RPM_CAP_X10,
        /** 与 FULL_STRESS_X10 同，但 modularStrength × 1.5。 */
        WITH_TURBO_X10,
        /** effectiveRpm 同 FULL_STRESS_X10，但取消 ×10 燃烧倍率（只 ×1）。 */
        NO_X10_POWER
    }

    /** 面拓扑档位（默认 KEEP_BASE_FACES：保留珊瑚发电机原版顶/底面出电、侧面进液）。 */
    public enum FaceMode {
        /** 默认：出电面 = FACING 轴两端，进液面 = 其余四面。 */
        KEEP_BASE_FACES,
        /** 六面均可进液/出电（全能面）。 */
        ALL_FACES_OMNI
    }

    public static volatile FormulaMode formulaMode = FormulaMode.FULL_STRESS_X10;
    public static volatile FaceMode faceMode = FaceMode.KEEP_BASE_FACES;

    /** CCA 配置未加载时的安全兜底（与 TrainTripWorld createaddition-common.toml 当前值一致）。 */
    public static final double DEFAULT_FE_AT_MAX_RPM = 480.0D;
    public static final double DEFAULT_MAX_STRESS = 16384.0D;
    public static final double DEFAULT_EFFICIENCY = 0.75D;
    public static final double DEFAULT_EXTRA_LOSS = 0.8D;

    public static final double NOMINAL_RPM = 256.0D;
    public static final int TICKS_PER_SECOND = 20;
    public static final double TURBO_STRENGTH_MULTIPLIER = 1.5D;
    public static final double X10_BURN_MULTIPLIER = 10.0D;
    /** 玩家拍板平衡系数：最终 FE/s（含折损）再乘 0.50。 */
    public static final double BALANCE_MULTIPLIER = 0.5D;

    /** 油箱容量 1000 mB（原版 8000 的 1/8）。 */
    public static final int TANK_CAPACITY_MB = 1000;
    /** 内部储电上限 1,000,000 FE（原样保留）；超出部分直接丢弃。 */
    public static final int ENERGY_CAPACITY_FE = 1_000_000;
    /** 燃料消耗 10 mB/s = 0.5 mB/t（预扣 1 mB 兑换恰好 2 tick 燃烧额度，杜绝抽液/读档白嫖）。 */
    public static final double CONSUMPTION_MB_PER_SECOND = 10.0D;
    public static final double CONSUMPTION_MB_PER_TICK = 0.5D;
    public static final int TICKS_PER_MILLIBUCKET = 2;

    /** 原版珊瑚燃料流体 id，重做后必须拒绝。 */
    public static final String REJECTED_CORAL_FLUID_ID = "createpropulsion:coral";

    /** 每 RPM 对应应力（maxStress / 256；默认 64）。 */
    public static double stressPerRpm(double maxStress) {
        double effective = maxStress > 0 && Double.isFinite(maxStress) ? maxStress : DEFAULT_MAX_STRESS;
        return effective / NOMINAL_RPM;
    }

    /** 按档位把 CDG 组合式引擎的 strength/speed 换算成燃料电池的等效 RPM。 */
    public static double effectiveRpm(float modularStrength, float modularSpeed, double maxStress,
            FormulaMode mode) {
        if (!(modularStrength > 0.0F) || !(modularSpeed > 0.0F)) {
            return 0.0D;
        }
        if (mode == null) {
            mode = FormulaMode.FULL_STRESS_X10;
        }
        FormulaMode effectiveMode = mode;
        double stressPerRpm = stressPerRpm(maxStress);
        if (!(stressPerRpm > 0.0D)) {
            return 0.0D;
        }
        return switch (effectiveMode) {
            case FULL_STRESS_X10, NO_X10_POWER -> modularStrength / stressPerRpm;
            case WITH_TURBO_X10 -> (modularStrength * TURBO_STRENGTH_MULTIPLIER) / stressPerRpm;
            case DIRECT_RPM_CAP_X10 -> Math.min(modularSpeed, modularStrength / stressPerRpm);
        };
    }

    public static double burnMultiplier(FormulaMode mode) {
        return mode == FormulaMode.NO_X10_POWER ? 1.0D : X10_BURN_MULTIPLIER;
    }

    /** 燃料电池每秒产电（四舍五入到整数 FE/s）。 */
    public static double fePerSec(double feAtMaxRpm, double maxStress, double efficiency,
            double extraLoss, float modularStrength, float modularSpeed, FormulaMode mode) {
        if (mode == null) {
            mode = FormulaMode.FULL_STRESS_X10;
        }
        double feMax = feAtMaxRpm > 0 && Double.isFinite(feAtMaxRpm) ? feAtMaxRpm : DEFAULT_FE_AT_MAX_RPM;
        double eff = efficiency > 0 && Double.isFinite(efficiency) ? efficiency : DEFAULT_EFFICIENCY;
        double loss = extraLoss > 0 && Double.isFinite(extraLoss) ? extraLoss : DEFAULT_EXTRA_LOSS;
        double rpm = effectiveRpm(modularStrength, modularSpeed, maxStress, mode);
        double baseFePerTick = feMax * (rpm / NOMINAL_RPM) * eff;
        double baseFePerSec = baseFePerTick * TICKS_PER_SECOND;
        return Math.round(baseFePerSec * burnMultiplier(mode) * loss * BALANCE_MULTIPLIER);
    }

    public static double fePerSec(double feAtMaxRpm, double maxStress, double efficiency,
            double extraLoss, float modularStrength, float modularSpeed) {
        return fePerSec(feAtMaxRpm, maxStress, efficiency, extraLoss, modularStrength, modularSpeed, formulaMode);
    }

    /** 每 tick 产电（= 取整后的 FE/s ÷ 20，可为小数，调用方用小数累加器取整入账）。 */
    public static double fePerTick(double fePerSec) {
        return fePerSec / TICKS_PER_SECOND;
    }

    /** 有合法 CDG 燃料（≥1 mB）就持续燃烧产电。 */
    public static boolean isBurning(int tankMb, boolean validFuel) {
        return validFuel && tankMb > 0;
    }

    /** 存量超容的旧存档读档钳定（1000 mB）。 */
    public static int clampTankAmount(int amount) {
        if (amount < 0) {
            return 0;
        }
        return Math.min(amount, TANK_CAPACITY_MB);
    }

    /** 产电入账一步：小数累加器 + 1,000,000 FE 上限（溢出丢弃）。 */
    public record EnergyStep(int stored, double remainder) {
    }

    /** 预扣燃料单 tick 燃烧结算状态（用于无头单测验证抽液/读档零白嫖与 20 tick 精确产电）。 */
    public record BurnStep(int creditTicks, double creditFePerTick, int energyStored, double energyRemainder,
            boolean burned, int mbDrained) {
    }

    /**
     * 先扣油、再发电的单 tick 状态推进：无剩余燃烧额度时先实扣 1 mB 换取 2 tick 燃烧额度，
     * 额度耗尽前不再扣油；未实扣到 1 mB 则绝不产电。
     */
    public static BurnStep stepBurn(int creditTicks, double creditFePerTick, int energyStored,
            double energyRemainder, int tankMb, boolean validFuel, double currentFePerSec) {
        int clampedStored = Math.max(0, Math.min(ENERGY_CAPACITY_FE, energyStored));
        double safeRemainder = Double.isFinite(energyRemainder) && energyRemainder > 0.0D ? energyRemainder : 0.0D;
        int credits = Math.max(0, creditTicks);
        double rate = credits > 0 && Double.isFinite(creditFePerTick) && creditFePerTick > 0.0D
                ? creditFePerTick : 0.0D;
        if (credits > 0 && rate <= 0.0D) {
            credits = 0;
        }
        int drained = 0;
        if (credits == 0 && isBurning(tankMb, validFuel)
                && Double.isFinite(currentFePerSec) && currentFePerSec > 0.0D) {
            drained = 1;
            credits = TICKS_PER_MILLIBUCKET;
            rate = fePerTick(currentFePerSec);
        }
        if (credits > 0) {
            credits--;
            EnergyStep energyStep = stepEnergy(clampedStored, safeRemainder, rate);
            return new BurnStep(credits, credits > 0 ? rate : 0.0D, energyStep.stored(), energyStep.remainder(),
                    true, drained);
        }
        return new BurnStep(0, 0.0D, clampedStored, safeRemainder, false, 0);
    }

    public static EnergyStep stepEnergy(int stored, double remainder, double fePerTick) {
        if (!(fePerTick > 0.0D) || !Double.isFinite(fePerTick)) {
            return new EnergyStep(Math.max(0, Math.min(ENERGY_CAPACITY_FE, stored)), 0.0D);
        }
        double total = remainder + fePerTick;
        int whole = (int) Math.floor(total);
        double rest = total - whole;
        long sum = (long) stored + whole;
        int clamped = (int) Math.max(0L, Math.min(ENERGY_CAPACITY_FE, sum));
        return new EnergyStep(clamped, rest);
    }

    private FuelCellRules() {
    }
}