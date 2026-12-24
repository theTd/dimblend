package dimblend.experience.compat.sable;

/**
 * G6 岩浆熔毁的纯计算：硬度 → 熔毁进度速率。
 *
 * <p>用户拍板口径（2026-10-11）：熔毁速度默认 = 徒手挖掘的
 * {@value #DEFAULT_SPEED_MULTIPLIER} 倍（徒手 16 秒的方块被岩浆浇 4 秒熔掉），
 * 2026-10-14 起经 {@code sableLavaMeltSpeed} 配置 / /dbx 调参面板可调（倍率由调用方
 * 逐次扫描读入并传入，运行中改值即时生效——已累进度不变、后续按新速率累计，与徒手
 * 挖掘中途换工具同型）。徒手每 tick 进度沿用原版公式
 * {@code 1 / (hardness × divisor)}：不需要正确工具时 divisor=30、需要时 divisor=100
 * （Player#getDigSpeed 的 1/30 与 1/100 分支），熔毁速率同式乘倍率。硬度决定时间，
 * 无阈值——黑曜石级硬度（50）在默认 4 倍下需约 62.5 秒持续浇淋，等效抗岩浆；硬度
 * -1（基岩、structure_void）不可熔。</p>
 *
 * <p>3 秒硬下限（2026-12-24，需求 7）：任何方块单次熔毁都不得快于
 * {@value #MIN_MELT_TICKS} tick（3 秒）——每 tick 进度硬钳制在
 * {@link #MAX_PER_TICK_PROGRESS}（{@code 1/60}）以内，且<b>不受倍率突破</b>（即使
 * {@code sableLavaMeltSpeed} 调到上限 64.0，铁块等中等硬度也至少浇满 60 tick）。
 * 硬度 0 的瞬破方块（红石线、红石火把、中继器等）不再按 {@code 1/0} 即熔：同样从
 * 0 起累计、每 tick {@code 1/60}、满 60 tick 才熔毁。下限之上仍按原版公式与倍率缩放
 * （铁块 125 tick、黑曜石 1250 tick、黑曜石 @64 倍 78.125 tick 均不受影响；只有原始
 * 耗时不足 60 tick 的方块被钳到 60）。</p>
 */
public final class LavaMeltMath {

    /** 默认熔毁速度倍率（相对徒手）；运行值见配置 sableLavaMeltSpeed。 */
    public static final double DEFAULT_SPEED_MULTIPLIER = 4.0D;
    /** 单方块熔毁硬下限：3 秒 = 60 tick（任何倍率、任何硬度都不得快于此）。 */
    public static final int MIN_MELT_TICKS = 60;
    /** 每 tick 进度上限 = 1 / {@link #MIN_MELT_TICKS}（硬钳制，不受倍率突破）。 */
    public static final double MAX_PER_TICK_PROGRESS = 1.0D / MIN_MELT_TICKS;
    /** 接触容差：熔岩格与方块投影体积的 AABB 距离不超过该值即视为"被岩浆浇着"。 */
    public static final double CONTACT_TOLERANCE = 0.25D;

    /** 是否可被岩浆熔毁：硬度负（基岩、structure_void、屏障等）免疫。 */
    public static boolean meltable(float destroySpeed) {
        return destroySpeed >= 0.0F;
    }

    /**
     * 每 tick 熔毁进度（累计到 1.0 熔毁）。
     *
     * <p>硬度负或倍率 {@code <= 0} 返回 0（不累计）；硬度 0（红石线、火把、草丛类）
     * 返回 {@link #MAX_PER_TICK_PROGRESS}（满 60 tick 才熔，不再瞬熔）；其余正硬度按
     * {@code speedMultiplier / (destroySpeed × divisor)} 计算后与
     * {@link #MAX_PER_TICK_PROGRESS} 取小——这是硬下限，倍率再高也突破不了。</p>
     */
    public static double perTickProgress(float destroySpeed, boolean requiresCorrectToolForDrops,
            double speedMultiplier) {
        if (destroySpeed < 0.0F || !(speedMultiplier > 0.0D)) {
            return 0.0D;
        }
        if (destroySpeed == 0.0F) {
            return MAX_PER_TICK_PROGRESS;
        }
        double divisor = requiresCorrectToolForDrops ? 100.0D : 30.0D;
        double rawRate = speedMultiplier / (destroySpeed * divisor);
        return Math.min(rawRate, MAX_PER_TICK_PROGRESS);
    }

    /** 默认倍率（{@link #DEFAULT_SPEED_MULTIPLIER}）下的每 tick 熔毁进度。 */
    public static double perTickProgress(float destroySpeed, boolean requiresCorrectToolForDrops) {
        return perTickProgress(destroySpeed, requiresCorrectToolForDrops, DEFAULT_SPEED_MULTIPLIER);
    }

    /**
     * 熔毁所需 tick 数：{@code 1 / perTickProgress}。可熔方块恒 {@code >= 60}
     * （{@link #MIN_MELT_TICKS}，硬度 0 恰为 60）；硬度负为无穷大；倍率 {@code <= 0} 为无穷大。
     */
    public static double ticksToMelt(float destroySpeed, boolean requiresCorrectToolForDrops,
            double speedMultiplier) {
        double perTick = perTickProgress(destroySpeed, requiresCorrectToolForDrops, speedMultiplier);
        return 1.0D / perTick;
    }

    /** 默认倍率（{@link #DEFAULT_SPEED_MULTIPLIER}）下的熔毁所需 tick 数。 */
    public static double ticksToMelt(float destroySpeed, boolean requiresCorrectToolForDrops) {
        return ticksToMelt(destroySpeed, requiresCorrectToolForDrops, DEFAULT_SPEED_MULTIPLIER);
    }

    private LavaMeltMath() {
    }
}
