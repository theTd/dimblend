package dimblend.experience.compat.yat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * 野生流动水纯度继承（M3）。
 *
 * <p>用例里的 {@code amount} 就是 YAT/原版的 {@code LEVEL}：水源与下落列恒为 8，
 * 非下落流动水 1..7，稳态下沿水流方向逐格 -1。测试网格的 {@code y} 同时充当"世界 y"
 * （本算法在 YAT 侧不投影时会原样传入），所以 {@code y<48}/{@code y>100} 出过滤水 1，
 * 中间出脏水 0。</p>
 */
class FlowingWaterPurityRulesTest {

    private static final int MOUNTAINS_Y = 100;
    private static final int CAVES_Y = 48;
    private static final int MIN_BUILD_Y = -64;
    private static final int MAX_BUILD_Y = 320;

    private static final int NOT_FLOWING = FlowingWaterPurityRules.NOT_FLOWING_WATER;

    // ── 基础口径 ────────────────────────────────────────────────────────────

    @Test
    void yBandsMatchYat() {
        assertEquals(1, FlowingWaterPurityRules.sourcePurityAtY(20, MOUNTAINS_Y, CAVES_Y), "深层地下水=过滤");
        assertEquals(1, FlowingWaterPurityRules.sourcePurityAtY(110, MOUNTAINS_Y, CAVES_Y), "高山水=过滤");
        assertEquals(1, FlowingWaterPurityRules.sourcePurityAtY(47, MOUNTAINS_Y, CAVES_Y));
        assertEquals(0, FlowingWaterPurityRules.sourcePurityAtY(48, MOUNTAINS_Y, CAVES_Y), "y=48 已经不算洞");
        assertEquals(0, FlowingWaterPurityRules.sourcePurityAtY(64, MOUNTAINS_Y, CAVES_Y), "地表=脏水");
        assertEquals(0, FlowingWaterPurityRules.sourcePurityAtY(100, MOUNTAINS_Y, CAVES_Y));
        assertEquals(1, FlowingWaterPurityRules.sourcePurityAtY(101, MOUNTAINS_Y, CAVES_Y));
    }

    @Test
    void nonFlowingWaterIsHandedBackToYat() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 64, 0, 0).solid(1, 64, 0);

        assertEquals(NOT_FLOWING, purity(grid, 0, 64, 0), "水源格由 YAT 原逻辑处理");
        assertEquals(NOT_FLOWING, purity(grid, 1, 64, 0), "非水方块由 YAT 原逻辑处理");
        assertEquals(NOT_FLOWING, purity(grid, 9, 64, 0), "读不到（区块未加载）也交回 YAT");
    }

    // ── 1/2：纯水平流 ───────────────────────────────────────────────────────

    @Test
    void surfaceStreamKeepsDirtyFromItsSource() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 64, 0, 0)
                .flow(1, 64, 0, 7)
                .flow(2, 64, 0, 6)
                .flow(3, 64, 0, 5)
                .flow(4, 64, 0, 4);

        assertEquals(0, purity(grid, 4, 64, 0), "地表脏水顺流而下还是脏水，不再 +1 变干净");
        assertEquals(0, purity(grid, 1, 64, 0));
    }

    @Test
    void deepCaveStreamKeepsFilteredEvenWithoutBonus() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 20, 0, 1)
                .flow(1, 20, 0, 7)
                .flow(2, 20, 0, 6)
                .flow(3, 20, 0, 5)
                .flow(4, 20, 0, 4);

        assertEquals(1, purity(grid, 4, 20, 0), "过滤水继承 1，不再是 1+1=2");
        assertEquals(1, purity(grid, 1, 20, 0));
    }

    // ── 3/4：瀑布 ───────────────────────────────────────────────────────────

    @Test
    void mountainSpringFallingToSurfaceStaysFiltered() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 110, 0, 1)
                .flow(1, 110, 0, 7)
                .flow(2, 110, 0, 6);
        column(grid, 2, 0, 109, 64);          // 下落列 + 崖底那一格
        grid.flow(3, 64, 0, 7).flow(4, 64, 0, 6);

        assertEquals(1, purity(grid, 4, 64, 0), "高山水一路落到地表仍是过滤水");
    }

    @Test
    void surfaceWaterfallLandingInDeepCaveStaysDirty() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 64, 0, 0)
                .flow(1, 64, 0, 7)
                .flow(2, 64, 0, 6);
        column(grid, 2, 0, 63, 20);
        grid.flow(3, 20, 0, 7).flow(4, 20, 0, 6);

        assertEquals(0, purity(grid, 4, 20, 0), "地表脏水砸进深洞仍然是脏水，不因 y 深就变干净");
    }

    // ── 5：用户的原场景（脏瀑布 + 深洞清水汇流；堵掉瀑布立刻恢复） ──────────

    @Test
    void dirtyWaterfallDrownsCleanCaveStreamUntilPlayerCutsIt() {
        TestGrid grid = new TestGrid();
        // z=0：深处干净水（y=20 < CAVES_Y -> 1）
        grid.spring(0, 20, 0, 1)
                .flow(1, 20, 0, 7)
                .flow(2, 20, 0, 6)
                .flow(3, 20, 0, 5)
                .flow(4, 20, 0, 4);
        // z=1：地表脏水瀑布落在同一个汇流点旁边（x=3）
        grid.spring(0, 64, 1, 0)
                .flow(1, 64, 1, 7)
                .flow(2, 64, 1, 6)
                .flow(3, 64, 1, 5);
        column(grid, 3, 1, 63, 20);

        assertEquals(0, purity(grid, 4, 20, 0), "混入地表脏水后整条深处水流是脏水");
        assertEquals(0, purity(grid, 3, 20, 0), "汇流点本身也是脏水");

        // 玩家把地表那截水堵掉：瀑布列整段消失，只剩深处水源可达。
        for (int y = 20; y <= 64; y++) {
            grid.remove(3, y, 1);
        }
        grid.remove(2, 64, 1);

        assertEquals(1, purity(grid, 4, 20, 0), "断掉脏水后同一格立刻回到过滤水");
        assertEquals(1, purity(grid, 3, 20, 0));
    }

    // ── 6：多级跌水 ─────────────────────────────────────────────────────────

    @Test
    void steppedWaterfallTracesBackToTheTopSource() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 110, 0, 1)
                .flow(1, 110, 0, 7)
                .flow(2, 110, 0, 6);
        column(grid, 2, 0, 109, 80);                 // 第一级跌水
        grid.flow(3, 80, 0, 7)                        // 80 层的横流（崖底摊开）
                .flow(4, 80, 0, 6)
                .flow(5, 80, 0, 5)
                .flow(6, 80, 0, 4)
                .flow(7, 80, 0, 3);
        column(grid, 7, 0, 79, 40);                  // 第二级跌水
        grid.flow(8, 40, 0, 7)
                .flow(9, 40, 0, 6);

        assertEquals(1, purity(grid, 9, 40, 0), "两级跌水也要一路追回山顶泉眼");
    }

    // ── 7：墙 ───────────────────────────────────────────────────────────────

    @Test
    void sealedFaceBlocksPurityBleedBetweenNeighbouringStreams() {
        TestGrid grid = new TestGrid();
        // z=0：地表脏水；z=1：深山干净水。两条水流在 (3,64,*) 处紧挨着（只隔一道"半砖墙"）。
        grid.spring(0, 64, 0, 0)
                .flow(1, 64, 0, 7)
                .flow(2, 64, 0, 6)
                .flow(3, 64, 0, 5);
        grid.spring(7, 64, 1, 1)
                .flow(6, 64, 1, 7)
                .flow(5, 64, 1, 6)
                .flow(4, 64, 1, 5)
                .flow(3, 64, 1, 4);

        assertEquals(0, purity(grid, 3, 64, 1), "没有墙时脏水会横向渗到紧邻的水流（对照组）");

        grid.seal(3, 64, 0, 3, 64, 1);
        assertEquals(1, purity(grid, 3, 64, 1), "隔着一道过不去的墙就不该串味");
    }

    @Test
    void solidWallCellKeepsStreamsApart() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 64, 0, 0)
                .flow(1, 64, 0, 7)
                .flow(2, 64, 0, 6);
        grid.solid(2, 64, 1);
        grid.spring(6, 64, 2, 1)
                .flow(5, 64, 2, 7)
                .flow(4, 64, 2, 6)
                .flow(3, 64, 2, 5)
                .flow(2, 64, 2, 4);

        assertEquals(1, purity(grid, 2, 64, 2), "整格实心墙隔开的两条水流互不影响");
    }

    // ── 8：上限 / 未加载区块 / 回退 ─────────────────────────────────────────

    @Test
    void unreadableUpstreamFallsBackToYBandWithoutRunningBonus() {
        TestGrid deep = new TestGrid();
        deep.flow(0, 20, 0, 7).falling(0, 21, 0);
        assertEquals(1, purity(deep, 0, 20, 0), "孤立水滴按所在高度档回退（深处=1）");

        TestGrid surface = new TestGrid();
        surface.flow(0, 64, 0, 7).falling(0, 65, 0);
        assertEquals(0, purity(surface, 0, 64, 0),
                "表层流动水漏干时不能因为 RUNNING_WATER_PURIFICATION_AMOUNT 变成过滤水");
    }

    @Test
    void nodeCapTerminatesAndFallsBackWhenNoSourceSeen() {
        TestGrid grid = longChain(2000);
        int[] visited = new int[1];

        int resolved = FlowingWaterPurityRules.resolve(grid, 0, 20, 0,
                20, MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, MAX_BUILD_Y, visited);

        assertEquals(1, resolved, "一个水源都没追上 -> 按 y 回退");
        assertEquals(FlowingWaterPurityRules.MAX_VISITED_NODES, visited[0], "展开数正好停在上限");
    }

    @Test
    void nodeCapKeepsWorstSourceAlreadyFound() {
        TestGrid grid = new TestGrid();
        grid.flow(0, 20, 0, 1);
        grid.spring(0, 21, 0, 1);                  // 先被找到的干净水源
        appendChain(grid, 0, 20, 1, 2000);         // 另一条 2000 格的支流（够不到头）
        int[] visited = new int[1];

        int resolved = FlowingWaterPurityRules.resolve(grid, 0, 20, 0,
                20, MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, MAX_BUILD_Y, visited);

        assertEquals(1, resolved, "上限截断时返回已经找到的最脏一档，不抖动");
        assertEquals(FlowingWaterPurityRules.MAX_VISITED_NODES, visited[0]);
    }

    @Test
    void verticalSpanCapStopsTheSearch() {
        // 新的 384 正好等于世界高度，真实 build height（-64..320）里再也撞不到这个上限
        // ——那正是 P1-2 要的效果。这里把 maxBuildHeight 放大到 1024，让 384 格的落差真正越界，
        // 证明守卫还在、而不是"把常量改大等于删掉守卫"。
        TestGrid grid = new TestGrid();
        grid.flow(0, 20, 0, 7);
        for (int y = 21; y <= 405; y++) {
            grid.falling(0, y, 0);
        }
        grid.spring(0, 406, 0, 0);                 // 406 - 20 = 386 格，超出 MAX_VERTICAL_SPAN
        int[] visited = new int[1];

        int resolved = FlowingWaterPurityRules.resolve(grid, 0, 20, 0,
                20, MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, 1024, visited);

        assertEquals(1, resolved, "超出垂直跨度就当追不到，回退到 y 档");
        assertEquals(FlowingWaterPurityRules.MAX_VERTICAL_SPAN + 1, visited[0],
                "只展开到跨度上限那一格（起点 + 384 格下落列）");
    }

    /**
     * P1-2 回归：1.21.1 世界高度是 {@code -64..320}。y=315 的高山泉眼一路落到 y=55
     * （跨 260 格）是原版完全合法的一条瀑布；旧上限 256 会在半途截断，一个水源都追不到，
     * 于是按起点 y=55（48 &lt; y &lt; 100）回退成 0（脏水）——过滤水被误判成脏水。
     */
    @Test
    void fullVanillaHeightWaterfallFrom315To55KeepsMountainPurity() {
        TestGrid grid = new TestGrid();
        grid.spring(0, 315, 0, 1);                 // y=315 > MOUNTAINS_Y -> 过滤水 1
        column(grid, 0, 0, 314, 55);               // 一路下落到 y=55
        int[] visited = new int[1];

        int resolved = FlowingWaterPurityRules.resolve(grid, 0, 55, 0,
                55, MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, MAX_BUILD_Y, visited);

        assertEquals(1, resolved, "整段高山瀑布必须判成过滤水，不能因为跨度截断退化成 0");
        assertTrue(visited[0] > 256,
                "展开格数必须超过旧上限 256，否则这条用例根本没覆盖到截断点，实际=" + visited[0]);
        assertTrue(visited[0] < FlowingWaterPurityRules.MAX_VISITED_NODES,
                "一条 260 格的瀑布不该碰到新的节点上限，实际=" + visited[0]);
    }

    // ── 9：命中 0 立即收手 ─────────────────────────────────────────────────

    @Test
    void dirtySourceShortCircuitsBeforeScanningTheRestOfTheNetwork() {
        TestGrid grid = new TestGrid();
        grid.flow(0, 20, 0, 1);
        grid.falling(0, 21, 0).falling(0, 22, 0).spring(0, 23, 0, 0);
        appendChain(grid, 0, 20, 1, 300);          // 横向一大片干净水，不该被扫到
        int[] visited = new int[1];

        int resolved = FlowingWaterPurityRules.resolve(grid, 0, 20, 0,
                20, MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, MAX_BUILD_Y, visited);

        assertEquals(0, resolved);
        assertTrue(visited[0] <= 8, "碰到脏水源立刻返回，300 格的横向网络一格都不该展开，实际=" + visited[0]);
    }

    // ── helpers ────────────────────────────────────────────────────────────

    @Test
    void sterilizedSpringRecoversAsSoonAsPollutionIsCutOff() {
        TestGrid grid = new TestGrid().spring(0, 47, 0, 2).flow(1, 47, 0, 7);
        assertEquals(2, purity(grid, 1, 47, 0));
        grid.spring(2, 47, 0, 1);
        assertEquals(1, purity(grid, 1, 47, 0));
        grid.spring(2, 47, 0, 0);
        assertEquals(0, purity(grid, 1, 47, 0));
        grid.remove(2, 47, 0);
        assertEquals(2, purity(grid, 1, 47, 0));
    }

    private static int purity(TestGrid grid, int x, int y, int z) {
        return FlowingWaterPurityRules.resolve(grid, x, y, z, y,
                MOUNTAINS_Y, CAVES_Y, MIN_BUILD_Y, MAX_BUILD_Y);
    }

    /** 从 {@code fromY} 一路铺下落列到 {@code toY}（含两端）。 */
    private static void column(TestGrid grid, int x, int z, int fromY, int toY) {
        for (int y = fromY; y >= toY; y--) {
            grid.falling(x, y, z);
        }
    }

    /** 一条直链：起点 amount=1，逐格 +1，够长就会撞上 {@link FlowingWaterPurityRules#MAX_VISITED_NODES}。 */
    private static TestGrid longChain(int length) {
        TestGrid grid = new TestGrid();
        grid.flow(0, 20, 0, 1);
        appendChain(grid, 0, 20, 1, length);
        return grid;
    }

    /** 沿 +z 铺 {@code length} 格，amount 逐个 +1，保证"上游 amount 更大"。 */
    private static void appendChain(TestGrid grid, int x, int y, int fromZ, int length) {
        for (int i = 1; i <= length; i++) {
            grid.flow(x, y, fromZ + i - 1, i + 1);
        }
    }

    /**
     * 纯内存网格：{@code cells} 里没有的位置一律当作"读不到"（等价于区块未加载）。
     */
    private static final class TestGrid implements FlowingWaterPurityRules.Grid {

        private final Map<String, FlowingWaterPurityRules.Cell> cells = new HashMap<>();
        private final Set<String> sealed = new HashSet<>();

        TestGrid spring(int x, int y, int z, int purity) {
            return put(x, y, z, FlowingWaterPurityRules.source(purity));
        }

        TestGrid flow(int x, int y, int z, int amount) {
            return put(x, y, z, FlowingWaterPurityRules.flowing(amount, false));
        }

        TestGrid falling(int x, int y, int z) {
            return put(x, y, z,
                    FlowingWaterPurityRules.flowing(FlowingWaterPurityRules.SOURCE_AMOUNT, true));
        }

        TestGrid solid(int x, int y, int z) {
            return put(x, y, z, FlowingWaterPurityRules.notWater());
        }

        TestGrid remove(int x, int y, int z) {
            this.cells.remove(key(x, y, z));
            return this;
        }

        /** 指定这两个相邻格之间过不去（等价于中间夹了半砖/栅栏那种"墙"）。 */
        TestGrid seal(int ax, int ay, int az, int bx, int by, int bz) {
            this.sealed.add(pair(ax, ay, az, bx, by, bz));
            return this;
        }

        private TestGrid put(int x, int y, int z, FlowingWaterPurityRules.Cell cell) {
            this.cells.put(key(x, y, z), cell);
            return this;
        }

        @Override
        public FlowingWaterPurityRules.Cell cell(int x, int y, int z) {
            return this.cells.get(key(x, y, z));
        }

        @Override
        public boolean canPass(int fromX, int fromY, int fromZ, int toX, int toY, int toZ) {
            return !this.sealed.contains(pair(fromX, fromY, fromZ, toX, toY, toZ));
        }

        private static String key(int x, int y, int z) {
            return x + "," + y + "," + z;
        }

        private static String pair(int ax, int ay, int az, int bx, int by, int bz) {
            String a = key(ax, ay, az);
            String b = key(bx, by, bz);
            return a.compareTo(b) <= 0 ? a + "|" + b : b + "|" + a;
        }
    }
}
