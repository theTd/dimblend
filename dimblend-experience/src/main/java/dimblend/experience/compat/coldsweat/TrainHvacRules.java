package dimblend.experience.compat.coldsweat;

import java.util.List;
import java.util.Map;

import net.minecraft.core.Direction;

/**
 * 列车集中供暖/制冷（锅炉 / 冷冻盒 + 高压水泵 + 列车加压管道 + 烟囱）的纯规则与策略常量。
 *
 * <p>决策页 Q4 / Q5 / Q7 的所有可切换项集中在此，默认按推荐方案生效，玩家提交不同选择时只需改常量。</p>
 */
public final class TrainHvacRules {

    /** 决策页 Q4：出风口温控范围与强度档位。 */
    public enum VentProfile {
        /** 默认：沿用锅炉/冷冻盒原版烟囱规格（半径 16、体积 2000、暖意/严寒 V）。 */
        BOILER_ICEBOX_NATIVE(16, 2000, 5, 1200),
        /** 备选 B：壁炉规格（半径 20、体积 12000、暖意/严寒 X）。 */
        HEARTH_GRADE(20, 12000, 10, 1200),
        /** 备选 C：中档折中（半径 16、体积 4000、暖意/严寒 VIII）。 */
        MID_TIER(16, 4000, 8, 1200);

        private final int defaultRange;
        private final int defaultVolume;
        private final int defaultMaxLevel;
        private final int defaultWarmUpTicks;

        VentProfile(int defaultRange, int defaultVolume, int defaultMaxLevel, int defaultWarmUpTicks) {
            this.defaultRange = defaultRange;
            this.defaultVolume = defaultVolume;
            this.defaultMaxLevel = defaultMaxLevel;
            this.defaultWarmUpTicks = defaultWarmUpTicks;
        }

        public int defaultRange() {
            return defaultRange;
        }

        public int defaultVolume() {
            return defaultVolume;
        }

        public int defaultMaxLevel() {
            return defaultMaxLevel;
        }

        public int defaultWarmUpTicks() {
            return defaultWarmUpTicks;
        }
    }

    /** 决策页 Q5：泵驱模式下锅炉/冷冻盒的燃料消耗策略。 */
    public enum FuelPolicy {
        /** 默认：固定单机耗速；水泵 < 64 RPM、管道中和或无工作出风口时待机不耗燃料。 */
        FIXED_STANDBY_WHEN_IDLE,
        /** 备选 B：按实际工作的出风口份额倍增耗燃；无工作出风口时待机不耗。 */
        SCALED_BY_VENTS,
        /** 备选 C：只要给红石且有燃料即按固定单机耗速持续燃烧（含水泵停转/中和）。 */
        FIXED_ALWAYS_ON_REDSTONE
    }

    /** Batch 0101：接入加压管道的烟囱出风口，温暖/凉爽起始等级直接为 VIII（对应放大值 7）。 */
    public static final int MIN_VENT_EFFECT_LEVEL = 8;

    /** 决策页 Q4 开关：是否连直插普通锅炉/冷冻盒的原版烟囱也提升至起始 VIII（默认 false = 仅加压管道出风口）。 */
    public static volatile boolean APPLY_LEVEL_8_TO_ALL_SMOKESTACKS = false;

    /** 决策页 Q4 定稿（2026-12-31）：折中增强（16 格范围 / 4000 格空间 / VIII 级）。 */
    public static volatile VentProfile VENT_PROFILE = VentProfile.MID_TIER;

    /** 决策页 Q5 定稿（2026-12-31）：按实际工作出风口数量倍率耗燃；无工作出风口时待机不烧。 */
    public static volatile FuelPolicy FUEL_POLICY = FuelPolicy.SCALED_BY_VENTS;

    /** 决策页 Q7 定稿（2026-12-31）：6 个面均可背对贴高压水泵。 */
    public static volatile boolean ALLOW_ALL_SIX_PUMP_FACES = true;

    /** 决策页 Q7 定稿（2026-12-31）：每台锅炉/冷冻盒最多同时供 1 台高压水泵。 */
    public static volatile boolean ALLOW_MULTI_PUMP_PER_MACHINE = false;

    /** 决策页 Q5 补充要求：车厢上仅在存在活跃（非旁观、未坐在坐垫上挂机）玩家时该车厢出风口才出风。 */
    public static boolean isPlayerActiveForVent(boolean alive, boolean spectator, boolean sittingOnCreateSeat) {
        return alive && !spectator && !sittingOnCreateSeat;
    }

    private TrainHvacRules() {
    }

    /** 检查从锅炉/冷冻盒指向高压水泵的方向是否属于允许贴泵的面。 */
    public static boolean isAllowedPumpFace(Direction fromMachineToPump) {
        if (fromMachineToPump == null) {
            return false;
        }
        return ALLOW_ALL_SIX_PUMP_FACES || fromMachineToPump.getAxis().isHorizontal();
    }

    /**
     * 判断位于 {@code candidateDir}（从机器指向该泵）的背对高压水泵是否被允许作为该机器的有效供气泵。
     * <ul>
     *   <li>{@code ALLOW_MULTI_PUMP_PER_MACHINE == true}：所有处于允许面上的背对水泵全部有效；</li>
     *   <li>{@code false}：仅选转速最高的一台（同转速按 {@link Direction#ordinal()} 稳定打破平局）。</li>
     * </ul>
     */
    public static boolean isAuthorizedMachinePump(Direction candidateDir,
            List<Direction> allOutwardPumpDirs, Map<Direction, Float> absRpmByDir) {
        if (!isAllowedPumpFace(candidateDir) || allOutwardPumpDirs == null || !allOutwardPumpDirs.contains(candidateDir)) {
            return false;
        }
        if (ALLOW_MULTI_PUMP_PER_MACHINE) {
            return true;
        }
        Direction best = null;
        float bestRpm = -1.0f;
        for (Direction dir : allOutwardPumpDirs) {
            if (!isAllowedPumpFace(dir)) {
                continue;
            }
            float rpm = absRpmByDir.getOrDefault(dir, 0.0f);
            if (best == null || rpm > bestRpm || (rpm == bestRpm && dir.ordinal() < best.ordinal())) {
                best = dir;
                bestRpm = rpm;
            }
        }
        return candidateDir == best;
    }

    /**
     * 计算单次燃料消耗周期内应当扣除的燃料单位数（0 = 本周期不耗燃 / 待机）。
     */
    public static int fuelDrainAmountForTick(FuelPolicy policy, boolean redstoneOn, int currentFuel,
            int servedVents) {
        if (!redstoneOn || currentFuel <= 0) {
            return 0;
        }
        return switch (policy) {
            case FIXED_STANDBY_WHEN_IDLE -> servedVents > 0 ? 1 : 0;
            case SCALED_BY_VENTS -> servedVents > 0 ? servedVents : 0;
            case FIXED_ALWAYS_ON_REDSTONE -> 1;
        };
    }

    /**
     * 按冷汗公式折算当前温暖/凉爽药水放大等级：起始等级固定为 {@link #MIN_VENT_EFFECT_LEVEL}（VIII 级，放大值 7），
     * 随预热进度线性平滑升至 {@code maxLevel}（例如 VIII 级，放大值 7）。
     */
    public static int effectAmplifier(int warmUpProgressTicks, int warmUpDurationTicks, int maxLevel) {
        int maxAmp = Math.max(0, maxLevel - 1);
        int minAmp = Math.min(maxAmp, Math.max(0, MIN_VENT_EFFECT_LEVEL - 1));
        if (warmUpDurationTicks <= 0 || minAmp >= maxAmp) {
            return maxAmp;
        }
        double ratio = Math.max(0.0, Math.min(1.0, (double) warmUpProgressTicks / (double) warmUpDurationTicks));
        return Math.min(maxAmp, minAmp + (int) Math.floor(ratio * (maxAmp - minAmp)));
    }
}
