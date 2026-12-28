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
    /** 燃料棒下潜动画周期（tick）。 */
    public static final int ROD_CYCLE_TICKS = 80;
    /** 燃料棒最大下潜深度（方块单位，0.375 = 3/8 格）。 */
    public static final float ROD_MAX_DIP = 0.375F;
    /** 工作维度/分带判定的刷新间隔（tick）。 */
    public static final int REGION_REFRESH_TICKS = 20;
    /** 能量显示快照的同步间隔（tick）：每秒最多 1 包。 */
    public static final int DISPLAY_SYNC_TICKS = 20;
    /** 燃料棒根数（结构内 4 根）。 */
    public static final int ROD_COUNT = 4;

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
     * 第 {@code rodIndex} 根燃料棒在某时刻的下潜偏移（方块单位，非正数：静止 0、最深 {@code -ROD_MAX_DIP}）。
     *
     * <p>每根棒以 {@link #ROD_CYCLE_TICKS} tick 为周期，彼此错开 {@code ROD_CYCLE_TICKS / ROD_COUNT} = 20 tick：
     * {@code local = floorMod(gameTime, 80) + partialTick - index * 20}，负数时加回 80；
     * {@code local ∈ [0, 20)} 区间内 {@code dy = -0.375 × sin(π × local / 20)}，其余时间为 0。
     * 非运行状态（{@code active == false}）渲染静止模型，返回值恒为 0。</p>
     */
    public static float rodDip(int rodIndex, long gameTime, float partialTick, boolean active) {
        if (!active) {
            return 0.0F;
        }
        int spacing = ROD_CYCLE_TICKS / ROD_COUNT; // 20
        double local = (double) Math.floorMod(gameTime, (long) ROD_CYCLE_TICKS) + partialTick - rodIndex * spacing;
        if (local < 0.0D) {
            local += ROD_CYCLE_TICKS;
        }
        if (local < 0.0D || local >= spacing) {
            return 0.0F;
        }
        double phase = Math.PI * local / (double) spacing;
        return (float) (-ROD_MAX_DIP * Math.sin(phase));
    }

    /** 便捷重载：仅整数 tick（不需要 partialTick 时）。 */
    public static float rodDip(int rodIndex, long gameTime, boolean active) {
        return rodDip(rodIndex, gameTime, 0.0F, active);
    }
}