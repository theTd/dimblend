package dimblend.experience.compat.yat;

/**
 * 野生"流动水"纯度继承算法（M3）：<b>纯函数、零 Minecraft 依赖</b>，便于单测
 * （{@code FlowingWaterPurityRulesTest}）。
 *
 * <h2>需求</h2>
 * 野外的流动水不再按"所在格子的 y 值 + {@code RUNNING_WATER_PURIFICATION_AMOUNT}"判纯度，
 * 而是<b>继承上游所有可达水源里最脏的那一档</b>（取 {@code min}，即"向下兼容"），
 * 并且玩家截断脏水流后立刻回到干净档。水源格（含含水方块、海带、海草、气泡柱——它们
 * 的 {@code FluidState#isSource()} 都为 {@code true}）、炼药锅、非水方块一律不走本算法，
 * 水源由区块覆盖或高度带判定，炼药锅与非水交回 YAT。
 *
 * <h2>为什么取 min</h2>
 * 用户给的原场景：深处（{@code y=20}）的过滤水（纯度 1）被地表（{@code y=64}）脏水瀑布（纯度 0）
 * 汇入后必须是脏水（0）；把地表瀑布堵掉后，同一格深处流水必须<b>立刻</b>变回 1。
 * {@code min} 同时满足两条：脏水只会把水弄脏；上游一断，脏源头就从可达集合里消失。
 *
 * <h2>上游图 = 原版 {@code FlowingFluid#getNewLiquid} 的精确逆</h2>
 * 证据：{@code E:\misc\mcsrc-1.21.1\net\minecraft\world\level\material\FlowingFluid.java}
 * <ul>
 *   <li>{@code :183-190}：只要 {@code p.above()} 是同类流体、且
 *       {@code canPassThroughWall(Direction.UP, level, p, pState, above, aboveState)} 通过，
 *       {@code p} 一律变成 {@code getFlowing(8, true)}（{@code FALLING} 列）——<b>与水平邻居无关</b>。
 *       所以下落格子的上游<b>只有正上方</b>。</li>
 *   <li>{@code :191-192}：否则 {@code amount = max(四个水平邻居的 amount) - dropOff}。所以非下落格子的
 *       上游是"水平邻居中 amount 严格更大者"。稳态是 {@code amount + 1}；用严格大于还能顺带覆盖
 *       跨 tick 的退水波，以及 {@code 7 -> 8}（水源 / 下落列）的衔接，整张图仍是严格单调的 DAG。</li>
 *   <li>{@code :128-130}：瀑布底 {@code spreadToSides} 把 {@code FALLING} 列按 {@code i = 7} 向侧面摊开，
 *       所以"崖底横流"依旧是"水平邻居 amount 更大"这一条，不需要额外特判。</li>
 * </ul>
 *
 * <h2>算法</h2>
 * 从起点沿上游做 BFS；水源是<b>终点节点</b>（不再向外扩张），优先读取锁定档，缺省按
 * {@link #sourcePurityAtY(int, int, int)} 现算（Sable plot 里的水源由调用方先投影到世界 y）。
 * 一旦遇到纯度 {@link WaterSourcePurityRules#MIN_PURITY}（0）立即返回 0；BFS 结束仍一个水源都没
 * 遇上时回退到 {@link #sourcePurityAtY(int, int, int)}，且<b>不加</b>
 * {@code RUNNING_WATER_PURIFICATION_AMOUNT}——否则"正在漏干的表层脏水"会凭空变成过滤水。
 *
 * <p>两个硬约束：单次最多展开 {@link #MAX_VISITED_NODES} 个格子（覆盖一条整个世界高度的瀑布
 * 再加几片横向支流）、垂直跨度不超过 {@link #MAX_VERTICAL_SPAN}（等于整个世界高度，同时再夹到
 * 世界 build height）。到达上限时<b>不抖动</b>：
 * 已经找到水源就返回当前最脏的那一档，一个都没找到才回退。</p>
 */
public final class FlowingWaterPurityRules {

    /** {@link #resolve} 的哨兵：起点不是"野生流动水"，调用方应把请求原样交回 YAT。 */
    public static final int NOT_FLOWING_WATER = -1;

    /** 单次解析最多展开（入队 + 查邻居）的格子数。 */
    public static final int MAX_VISITED_NODES = 1024;

    /**
     * 起点与任一被检查格子的垂直跨度上限。
     *
     * <p>{@code 384} 正好是 {@code -64..320} 的整个世界高度：原版合法的 y=315 高山瀑布一路落到
     * y=55 的跨度是 260，旧的 256 会在半途截断、把这条瀑布误判成"追不到水源"。现在哪怕从世界底
     * 追到世界顶也不会被这个上限挡住，它只在世界高度之外的合成场景/异常数据里兜底。
     */
    public static final int MAX_VERTICAL_SPAN = 384;

    /**
     * YAT {@code LEVEL} 属性上限：水源的 {@code amount} 与 {@code FALLING} 列的 {@code amount} 都是 8
     * （{@code WaterFluid.java:137-157}：{@code Source#getAmount} 恒返回 8，{@code Flowing#getAmount}
     * 返回 {@code getValue(LEVEL)}，而下落列被写成 {@code getFlowing(8, true)}）。
     */
    public static final int SOURCE_AMOUNT = 8;

    /** 高山泉眼 / 深层地下水（YAT 高度带给出的 1，模组里是"过滤"档）。 */
    public static final int MOUNTAIN_AND_CAVE_PURITY = 1;

    /** 地表水源（YAT 高度带给出的 0，脏水）。 */
    public static final int SURFACE_PURITY = 0;

    /** 流体格子的三态。 */
    public enum WaterKind {
        /** 不是水（空气、石头、岩浆……），也不是任何"水源"。 */
        NOT_WATER,
        /** 水源（含含水方块/海带/气泡柱）：BFS 的终点节点。 */
        SOURCE,
        /** 非水源的水：流动水或下落列，需要继续向上游追。 */
        FLOWING
    }

    /**
     * 一格流体的快照。
     *
     * @param kind    三态
     * @param amount  流体量；{@link WaterKind#SOURCE} 恒为 {@link #SOURCE_AMOUNT}，
     *                {@link WaterKind#FLOWING} 是 {@code LEVEL}（1..8，下落列为 8）
     * @param falling 是否为下落列（{@code FlowingFluid.FALLING}）；只有 {@link WaterKind#FLOWING} 有意义
     * @param purity  水源纯度；只有 {@link WaterKind#SOURCE} 有意义，流动格子填 {@code -1}
     */
    public record Cell(WaterKind kind, int amount, boolean falling, int purity) {
    }

    /**
     * 上游图的只读视图。实现方负责"只读已加载区块、绝不触发同步加载"。
     */
    public interface Grid {

        /**
         * 读一格流体。
         *
         * @return {@code null} 表示这一格<b>读不到</b>（区块未加载 / 超出 build height），
         *         视作不可达；非 null 时才参与判定
         */
        Cell cell(int x, int y, int z);

        /**
         * 两个相邻格之间水能不能穿过那道墙（对应
         * {@code FlowingFluid#canPassThroughWall}，{@code FlowingFluid.java:196-227}）。
         * 只有水-水之间才需要问，实现方可以对非水格直接返回 {@code false}。
         */
        boolean canPass(int fromX, int fromY, int fromZ, int toX, int toY, int toZ);
    }

    private static final Cell NOT_WATER_CELL =
            new Cell(WaterKind.NOT_WATER, 0, false, -1);

    /** 固定顺序：北(-z) -> 南(+z) -> 西(-x) -> 东(+x)，保证同一世界状态下结果可复现。 */
    private static final int[] NEIGHBOR_DX = {0, 0, -1, 1};
    private static final int[] NEIGHBOR_DZ = {-1, 1, 0, 0};

    /** 不是水的格子。 */
    public static Cell notWater() {
        return NOT_WATER_CELL;
    }

    /** 水源格。 */
    public static Cell source(int purity) {
        return new Cell(WaterKind.SOURCE, SOURCE_AMOUNT, false,
                WaterSourcePurityRules.clampPurity(purity));
    }

    /** 流动格（非水源水）。{@code amount} 原样保留：单测要造长链时需要非物理的 amount 序列。 */
    public static Cell flowing(int amount, boolean falling) {
        return new Cell(WaterKind.FLOWING, amount, falling, -1);
    }

    /**
     * YAT 对"世界水源"的基准纯度（{@code WaterPurity.java:396-398}，另一处内联副本同式）：
     * <pre>
     * purity = (y &gt; mountainsY || (y &lt; cavesY &amp;&amp; y &lt; mountainsY - 32)) ? 1 : 0;
     * </pre>
     * 整合包默认 {@code MOUNTAINS_Y = 100, CAVES_Y = 48}：{@code y<48} 与 {@code y>100} 是 1（过滤），
     * 中间是 0（脏水）。这里只算基准值，<b>不含</b> {@code RUNNING_WATER_PURIFICATION_AMOUNT}。
     *
     * @param worldY 已投影到世界坐标的 y（Sable 子层级必须先投影，见 §M3.6）
     */
    public static int sourcePurityAtY(int worldY, int mountainsY, int cavesY) {
        if (worldY > mountainsY || (worldY < cavesY && worldY < mountainsY - 32)) {
            return MOUNTAIN_AND_CAVE_PURITY;
        }
        return SURFACE_PURITY;
    }

    /**
     * 解析一格野生流动水的纯度。
     *
     * @param startWorldY 起点投影到世界坐标后的 y（用于"零水源可达"的回退）
     * @return 纯度 {@code 0..3}；起点不是流动水时返回 {@link #NOT_FLOWING_WATER}
     */
    public static int resolve(Grid grid, int startX, int startY, int startZ,
                              int startWorldY, int mountainsY, int cavesY,
                              int minBuildHeight, int maxBuildHeight) {
        return resolve(grid, startX, startY, startZ, startWorldY, mountainsY, cavesY,
                minBuildHeight, maxBuildHeight, null);
    }

    /**
     * 同 {@link #resolve}，额外带一个单测用的探针。
     *
     * @param visitedOut 非 null 时写入实际展开的格子数（下标 0），用来断言提前退出/上限真的生效
     */
    static int resolve(Grid grid, int startX, int startY, int startZ,
                       int startWorldY, int mountainsY, int cavesY,
                       int minBuildHeight, int maxBuildHeight, int[] visitedOut) {
        Cell root = grid.cell(startX, startY, startZ);
        if (root == null || root.kind() != WaterKind.FLOWING) {
            if (visitedOut != null) {
                visitedOut[0] = 0;
            }
            return NOT_FLOWING_WATER;
        }

        int lowestY = Math.max(minBuildHeight, startY - MAX_VERTICAL_SPAN);
        int highestY = Math.min(maxBuildHeight - 1, startY + MAX_VERTICAL_SPAN);

        LongSet visited = new LongSet(MAX_VISITED_NODES);
        Cell[] queueCells = new Cell[MAX_VISITED_NODES + 1];
        int[] queueX = new int[MAX_VISITED_NODES + 1];
        int[] queueY = new int[MAX_VISITED_NODES + 1];
        int[] queueZ = new int[MAX_VISITED_NODES + 1];
        // 单个格子最多 5 个上游候选（1 上 + 4 水平），循环内复用，避免每个节点都在堆上开数组。
        Cell[] candidates = new Cell[5];
        int[] candidateX = new int[5];
        int[] candidateY = new int[5];
        int[] candidateZ = new int[5];

        int head = 0;
        int tail = 0;
        visited.add(pack(startX, startY, startZ));
        queueCells[tail] = root;
        queueX[tail] = startX;
        queueY[tail] = startY;
        queueZ[tail] = startZ;
        tail++;
        int expanded = 1;

        int best = Integer.MAX_VALUE;
        boolean dirty = false;

        while (head < tail && !dirty) {
            Cell current = queueCells[head];
            int curX = queueX[head];
            int curY = queueY[head];
            int curZ = queueZ[head];
            head++;

            int candidateCount = 0;

            // 上游 1：正上方。原版对"上面是水且能穿过那道墙"无条件把本格写成 FALLING，不看水平邻居，
            // 所以这里的候选不受 amount 约束（含非下落格子的 1 tick 瞬态）。
            if (curY < highestY) {
                int upY = curY + 1;
                Cell up = grid.cell(curX, upY, curZ);
                if (up != null && up.kind() != WaterKind.NOT_WATER
                        && grid.canPass(curX, curY, curZ, curX, upY, curZ)) {
                    candidates[candidateCount] = up;
                    candidateX[candidateCount] = curX;
                    candidateY[candidateCount] = upY;
                    candidateZ[candidateCount] = curZ;
                    candidateCount++;
                }
            }

            // 上游 2：水平邻居里 amount 严格更大者。下落列的 amount 恒为 8，"更大"永远不成立，
            // 等价于"下落列只有上面一个上游"，与 FlowingFluid.java:183-190 一致。
            if (!current.falling()) {
                for (int i = 0; i < NEIGHBOR_DX.length; i++) {
                    int nx = curX + NEIGHBOR_DX[i];
                    int nz = curZ + NEIGHBOR_DZ[i];
                    Cell neighbor = grid.cell(nx, curY, nz);
                    if (neighbor == null || neighbor.kind() == WaterKind.NOT_WATER) {
                        continue;
                    }
                    if (neighbor.amount() <= current.amount()) {
                        continue;
                    }
                    if (!grid.canPass(curX, curY, curZ, nx, curY, nz)) {
                        continue;
                    }
                    candidates[candidateCount] = neighbor;
                    candidateX[candidateCount] = nx;
                    candidateY[candidateCount] = curY;
                    candidateZ[candidateCount] = nz;
                    candidateCount++;
                }
            }

            for (int i = 0; i < candidateCount; i++) {
                Cell candidate = candidates[i];
                if (candidate.kind() == WaterKind.SOURCE) {
                    best = Math.min(best, candidate.purity());
                    if (best <= WaterSourcePurityRules.MIN_PURITY) {
                        best = WaterSourcePurityRules.MIN_PURITY;
                        dirty = true;
                        break;
                    }
                    // 水源是终点节点：不越过它继续扩张。
                    continue;
                }
                if (expanded >= MAX_VISITED_NODES) {
                    continue;
                }
                int cy = candidateY[i];
                if (cy < lowestY || cy > highestY) {
                    continue;
                }
                long key = pack(candidateX[i], cy, candidateZ[i]);
                if (!visited.add(key)) {
                    continue;
                }
                queueCells[tail] = candidate;
                queueX[tail] = candidateX[i];
                queueY[tail] = cy;
                queueZ[tail] = candidateZ[i];
                tail++;
                expanded++;
            }
        }

        if (visitedOut != null) {
            visitedOut[0] = expanded;
        }
        if (best != Integer.MAX_VALUE) {
            return best;
        }
        // 一个水源都没追上（孤立的水滴 / 上游被未加载区块或上限截断）：
        // 回退到 Y 基准，但不加 RUNNING_WATER_PURIFICATION_AMOUNT。
        return sourcePurityAtY(startWorldY, mountainsY, cavesY);
    }

    /** BlockPos 同款打包（x/z 各 26 bit、y 12 bit），只在本类内部做 visited 键。 */
    static long pack(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFFL);
    }

    /**
     * {@code MAX_VISITED_NODES} 级别的开放寻址 long 集合。刻意不引第三方集合库：本类要和单测一起
     * 跑在没有 Minecraft 运行时的 JVM 上，也不值得为 1024 个元素拉 fastutil。
     */
    private static final class LongSet {

        private final long[] keys;
        private final boolean[] used;
        private final int mask;

        LongSet(int expected) {
            int capacity = 8;
            while (capacity < expected * 2) {
                capacity <<= 1;
            }
            this.keys = new long[capacity];
            this.used = new boolean[capacity];
            this.mask = capacity - 1;
        }

        /** @return true 表示首次加入 */
        boolean add(long key) {
            int slot = mix(key) & this.mask;
            while (this.used[slot]) {
                if (this.keys[slot] == key) {
                    return false;
                }
                slot = (slot + 1) & this.mask;
            }
            this.used[slot] = true;
            this.keys[slot] = key;
            return true;
        }

        private static int mix(long key) {
            long hash = key * 0x9E3779B97F4A7C15L;
            return (int) (hash ^ (hash >>> 32));
        }
    }

    private FlowingWaterPurityRules() {
    }
}
