package dimblend.blocks.power.isotope;

/**
 * 同位素发电机的纯函数规则集：能量常量、工作维度/分带判定、发电与缓冲计算、燃料棒动画相位。
 *
 * <p>只含常量与静态纯函数，不接触世界对象，全部口径可在单测里逐条钉死。</p>
 *
 * <h2>输出模型</h2>
 * <ul>
 *   <li>仅在下界 / 末地 / 虚空维度（或旋转维度对应分带）运行：「下界版/末地版」热源同位素；
 *       任何其它维度（含主世界、天域、暮色等）休眠结冰，不发电；</li>
 *   <li>额定发电 {@code 2000 FE/s = 100 FE/t}，直接入内部 {@code 100,000 FE} 储能缓冲；</li>
 *   <li>4 个侧面端口（北/南/西/东，各行下层的正中一格）每 tick 最多各向外推
 *       {@code 2500 FE/t}（合计上限 10,000 FE/t 远高于发电速率，不会成为瓶颈）；</li>
 *   <li>外部抽取单次上限 {@link #MAX_EXTRACT_PER_CALL} FE。</li>
 * </ul>
 */
public final class IsotopeGeneratorRules {
    /** 额定发电：2000 FE/s。 */
    public static final int RATED_FE_PER_SECOND = 2000;
    /** 额定发电：每 tick 100 FE。 */
    public static final int RATED_FE_PER_TICK = RATED_FE_PER_SECOND / 20;
    /** 内部储能容量（FE）。 */
    public static final int CAPACITY = 100_000;
    /** 外部单次抽取上限（FE）。 */
    public static final int MAX_EXTRACT_PER_CALL = 10_000;
    /** 每个端口每 tick 最大推送量（FE/t）。 */
    public static final int PUSH_PER_PORT_PER_TICK = 2500;
    /** 燃料棒根数（结构内 4 根）。 */
    public static final int ROD_COUNT = 4;
    /** 单根燃料棒下沉用时（0.5 秒 = 10 tick）。 */
    public static final int ROD_SINK_TICKS = 10;
    /** 单根燃料棒底部停顿用时（0.5 秒 = 10 tick）。 */
    public static final int ROD_HOLD_TICKS = 10;
    /** 单根燃料棒缓慢抬起用时（2.0 秒 = 40 tick）。 */
    public static final int ROD_RISE_TICKS = 40;
    /** 单根燃料棒完整一轮时长（下沉 10 + 停顿 10 + 抬起 40 = 60 tick = 3.0 秒）。 */
    public static final int ROD_SLOT_TICKS = ROD_SINK_TICKS + ROD_HOLD_TICKS + ROD_RISE_TICKS;
    /** 四根燃料棒轮流完成一轮的总周期（60 × 4 = 240 tick = 12.0 秒）。 */
    public static final int ROD_CYCLE_TICKS = ROD_SLOT_TICKS * ROD_COUNT;
    /** 燃料棒最大下潜深度（方块单位，1.0 = 整整 1 格 / 16px）。 */
    public static final float ROD_MAX_DIP = 1.0F;
    /** 工作维度/分带判定的刷新间隔（tick）。 */
    public static final int REGION_REFRESH_TICKS = 20;
    /** 能量显示快照的同步间隔（tick）：每秒最多 1 包。 */
    public static final int DISPLAY_SYNC_TICKS = 20;

    /** 燃料棒下沉与抬起阶段的缓动曲线模式。 */
    public enum RodEasing {
        /** 下沉与抬起均采用平滑余弦缓入缓出（0.5 - 0.5 cos(πp)）。 */
        COSINE_EASE_IN_OUT,
        /** 默认（2026-12-30 决策锁定）：重力二次加速下沉 + 余弦平滑液压抬起。 */
        ACCEL_DROP_SMOOTH_LIFT,
        /** 全程严格匀速线性插值。 */
        LINEAR
    }

    /** 当前生效的燃料棒运动缓动模式（2026-12-30 决策页锁定为重力加速下沉 + 平滑抬起）。 */
    public static volatile RodEasing ACTIVE_ROD_EASING = RodEasing.ACCEL_DROP_SMOOTH_LIFT;

    private IsotopeGeneratorRules() {
    }

    /**
     * 原始维度 ID 是否属于工作维度：{@code minecraft:the_nether}、{@code minecraft:the_end}、
     * {@code voidscape:void}。旋转维度 {@code dimblend:rotating} 需要再看分带，不在此列。
     */
    public static boolean isWorkingDimension(String dimensionId) {
        if (dimensionId == null) {
            return false;
        }
        return switch (dimensionId) {
            case "minecraft:the_nether", "minecraft:the_end", "voidscape:void" -> true;
            default -> false;
        };
    }

    /**
     * 旋转维度分带 lane 是否属于工作分带：{@code nether} / {@code end} / {@code voidscape}。
     * 其它（含 {@code surface}、{@code aether}、{@code twilight}、{@code starlight}、{@code unknown}、空串）
     * 都不工作。
     */
    public static boolean isWorkingLane(String lane) {
        if (lane == null) {
            return false;
        }
        return switch (lane) {
            case "nether", "end", "voidscape" -> true;
            default -> false;
        };
    }

    /**
     * 综合维度与分带判定是否处于工作区域：
     * <ul>
     *   <li>{@code dimblend:rotating}：看 lane（{@link #isWorkingLane(String)}）；</li>
     *   <li>其它维度：看维度 ID（{@link #isWorkingDimension(String)}）。</li>
     * </ul>
     */
    public static boolean isWorkingRegion(String dimensionId, String lane) {
        if (dimensionId == null) {
            return false;
        }
        if ("dimblend:rotating".equals(dimensionId)) {
            return isWorkingLane(lane);
        }
        return isWorkingDimension(dimensionId);
    }

    /** 单 tick 发电量：仅工作区域且处于运行状态时产出 {@link #RATED_FE_PER_TICK}，否则 0。 */
    public static int generatePerTick(boolean active, boolean workingRegion) {
        return active && workingRegion ? RATED_FE_PER_TICK : 0;
    }

    /** 下一 tick 的储能值：加上产出后封顶在 {@link #CAPACITY}（不清负、不溢出）。 */
    public static int nextStored(int stored, boolean active, boolean workingRegion) {
        long next = (long) clampStored(stored) + generatePerTick(active, workingRegion);
        return (int) Math.min(CAPACITY, next);
    }

    /** 把任意值夹回 {@code [0, CAPACITY]}。 */
    public static int clampStored(int stored) {
        return Math.max(0, Math.min(CAPACITY, stored));
    }

    /** 当前储能最多能抽出多少：{@code min(stored, min(maxExtract, MAX_EXTRACT_PER_CALL))}。 */
    public static int extractable(int stored, int maxExtract) {
        int storedSafe = clampStored(stored);
        int request = Math.max(0, Math.min(maxExtract, MAX_EXTRACT_PER_CALL));
        return Math.min(storedSafe, request);
    }

    /** 储能折算成每秒可对外输出的速率（FE/s）：{@code stored / 20 * 20 = stored}？——按「储备可供全速输出的秒数」口径：单位 FE/s。 */
    public static double outputPerSecond(int stored) {
        // 显示口径：瞬时对外输出上限取「当前储备按 1 秒能放出的量」与额定 2000 FE/s 的较小者。
        int storedSafe = clampStored(stored);
        return Math.min((double) RATED_FE_PER_SECOND, storedSafe * 20.0D);
    }

    /**
     * 第 {@code rodIndex} 根燃料棒在某时刻的下潜偏移（方块单位，非正数：静止 0、最深 {@code -ROD_MAX_DIP = -1.0}）。
     *
     * <p>四根能量棒依次轮流运动，整轮 {@link #ROD_CYCLE_TICKS} = 240 tick（12 秒），每根占
     * {@link #ROD_SLOT_TICKS} = 60 tick（3 秒）：
     * <ul>
     *   <li>{@code [0, 10)}（0.5 秒）：下沉 1 格（0 → -1.0）；</li>
     *   <li>{@code [10, 20)}（0.5 秒）：底部停顿（恒定 -1.0）；</li>
     *   <li>{@code [20, 60)}（2.0 秒）：缓慢抬起回顶（-1.0 → 0），随后无缝切下一根。</li>
     * </ul>
     * 非运行状态（{@code active == false}）渲染静止模型，返回值恒为 0。</p>
     */
    public static float rodDip(int rodIndex, long gameTime, float partialTick, boolean active, RodEasing easing) {
        if (!active) {
            return 0.0F;
        }
        RodEasing mode = easing == null ? ACTIVE_ROD_EASING : easing;
        double cyclePos = (double) Math.floorMod(gameTime, (long) ROD_CYCLE_TICKS) + partialTick;
        double local = cyclePos - (double) rodIndex * ROD_SLOT_TICKS;
        while (local < 0.0D) {
            local += ROD_CYCLE_TICKS;
        }
        while (local >= ROD_CYCLE_TICKS) {
            local -= ROD_CYCLE_TICKS;
        }
        if (local >= ROD_SLOT_TICKS) {
            return 0.0F;
        }
        if (local < ROD_SINK_TICKS) {
            double p = local / (double) ROD_SINK_TICKS;
            return (float) (-ROD_MAX_DIP * sinkProgress(p, mode));
        }
        if (local < ROD_SINK_TICKS + ROD_HOLD_TICKS) {
            return -ROD_MAX_DIP;
        }
        double p = (local - (ROD_SINK_TICKS + ROD_HOLD_TICKS)) / (double) ROD_RISE_TICKS;
        return (float) (-ROD_MAX_DIP * (1.0D - riseProgress(p, mode)));
    }

    private static double sinkProgress(double p, RodEasing mode) {
        double clamped = Math.max(0.0D, Math.min(1.0D, p));
        return switch (mode) {
            case COSINE_EASE_IN_OUT -> 0.5D - 0.5D * Math.cos(Math.PI * clamped);
            case ACCEL_DROP_SMOOTH_LIFT -> clamped * clamped;
            case LINEAR -> clamped;
        };
    }

    private static double riseProgress(double p, RodEasing mode) {
        double clamped = Math.max(0.0D, Math.min(1.0D, p));
        return switch (mode) {
            case COSINE_EASE_IN_OUT, ACCEL_DROP_SMOOTH_LIFT -> 0.5D - 0.5D * Math.cos(Math.PI * clamped);
            case LINEAR -> clamped;
        };
    }

    /** 便捷重载：使用当前生效的 {@link #ACTIVE_ROD_EASING}。 */
    public static float rodDip(int rodIndex, long gameTime, float partialTick, boolean active) {
        return rodDip(rodIndex, gameTime, partialTick, active, ACTIVE_ROD_EASING);
    }

    /** 便捷重载：仅整数 tick（不需要 partialTick 时）。 */
    public static float rodDip(int rodIndex, long gameTime, boolean active) {
        return rodDip(rodIndex, gameTime, 0.0F, active, ACTIVE_ROD_EASING);
    }
}