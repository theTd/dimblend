package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class BandLaneAssignerTest {
    private static final byte[] PRODUCTION_KINDS = {
        BandLaneAssigner.SURFACE,
        BandLaneAssigner.UNDERGROUND,
        BandLaneAssigner.NETHER,
        BandLaneAssigner.END,
        BandLaneAssigner.AETHER,
        BandLaneAssigner.TWILIGHT,
        BandLaneAssigner.STARLIGHT,
        BandLaneAssigner.OTHERSIDE,
        BandLaneAssigner.VOIDSCAPE
    };

    @Test
    void fixedRegionsMatchNorthStar() {
        BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, 1L);
        int[] expected = {
            0, 0, 1, 0, 0, 1, 1, 2,
            0, 0, 1, 2, 2, 1, 0, 0,
            4, 5, 6, 7, 0, 0
        };
        for (int region = 0; region <= 21; region++) {
            assertEquals(expected[region], assigner.delegateIndex(region), "region " + region);
            assertEquals(expected[region], assigner.delegateIndex(-region), "region -" + region);
        }
        assertEquals(BandLaneAssigner.SURFACE, BandLaneAssigner.fixedKind(21));
        assertEquals(BandLaneAssigner.SURFACE, BandLaneAssigner.fixedKind(20));
        assertEquals(-1, BandLaneAssigner.fixedKind(22), "22 起为随机区（中窗 22..31）");
        assertEquals(3, assigner.delegateIndex(32));
        assertEquals(3, assigner.delegateIndex(-32));
        assertEquals(8, assigner.delegateIndex(33));
        assertEquals(8, assigner.delegateIndex(-33));
    }

    @Test
    void sameSeedIsDeterministic() {
        BandLaneAssigner a = new BandLaneAssigner(PRODUCTION_KINDS, 99L);
        BandLaneAssigner b = new BandLaneAssigner(PRODUCTION_KINDS, 99L);
        assertArrayEquals(range(a, -80, 80), range(b, -80, 80));
    }

    @Test
    void coverageAndAdjacencyHoldAcrossSeeds() {
        for (long seed = 0; seed < 1000; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, seed);
            assertFixedSurfacePairAt20And21(assigner, PRODUCTION_KINDS, seed);
            assertSurfaceRunsAndDistinctOthers(assigner, PRODUCTION_KINDS, 22, 81, seed);
            assertSurfaceRunsAndDistinctOthers(assigner, PRODUCTION_KINDS, -81, -22, seed);
            assertFixedEndBoundariesDistinct(assigner, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, 22, 31, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, -31, -22, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, 34, 49, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, 50, 65, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, 66, 81, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, -49, -34, seed);
            assertWindowCoverage(assigner, PRODUCTION_KINDS, -65, -50, seed);
            assertPool(assigner, 22, 31, BandLaneAssigner.pool(22), seed);
            assertPool(assigner, 34, 49, BandLaneAssigner.pool(34), seed);
            // 中窗 22..31 里地表必须出现（且只能是两连），22 本身永远不是地表
            assertTrue(hasSurfaceInRange(assigner, PRODUCTION_KINDS, 22, 31), "mid window missing surface, seed " + seed);
            assertTrue(hasSurfaceInRange(assigner, PRODUCTION_KINDS, -31, -22), "negative mid window missing surface, seed " + seed);
        }
    }

    /** 20|21 固定地表两连（含负侧），22 必须被 cap 掉、永远不是地表。 */
    private static void assertFixedSurfacePairAt20And21(BandLaneAssigner assigner, byte[] kinds, long seed) {
        for (int region : new int[] {20, 21, -20, -21}) {
            assertEquals(BandLaneAssigner.SURFACE, kinds[assigner.delegateIndex(region)],
                    "fixed surface expected at region " + region + " seed " + seed);
        }
        for (int region : new int[] {22, -22}) {
            assertNotEquals(BandLaneAssigner.SURFACE, kinds[assigner.delegateIndex(region)],
                    "region " + region + " must not extend the fixed 20|21 surface pair, seed " + seed);
        }
    }

    private static boolean hasSurfaceInRange(BandLaneAssigner assigner, byte[] kinds, int from, int to) {
        for (int region = from; region <= to; region++) {
            if (kinds[assigner.delegateIndex(region)] == BandLaneAssigner.SURFACE) {
                return true;
            }
        }
        return false;
    }

    /**
     * 地表连段硬上限两格。旧的 {@code sawLongSurfaceRun} 断言方向是反的（要求样本里出现 ≥3 连），
     * 现在逐 seed 逐格压死：出生点固定剧本 {@code -1, 0, 1} 之外，任何三连都不许出现。
     * 1000 个种子 × [-200, 200] 覆盖中窗 22..31、七个 far 窗口、固定 32/33 和两侧对称面，
     * 固定 20|21 两连 + 随机 22 这种最容易长成三连的位置自然也在里面。
     */
    @Test
    void surfaceRunsNeverExceedTwoOutsideTheFixedSpawn() {
        for (long seed = 0; seed < 1000; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, seed);
            assertMaxSurfaceRun(assigner, PRODUCTION_KINDS, -200, 200, 2, seed);
        }
    }

    /** 20|21 已固定为地表两连，22 永远不能是地表——旧实现（21 随机可附着）会在这里长出 20-21-22 三连。 */
    @Test
    void fixedSurfacePairAt20And21NeverGrowsATriple() {
        for (long seed = 0; seed < 1000; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, seed);
            boolean triple = PRODUCTION_KINDS[assigner.delegateIndex(20)] == BandLaneAssigner.SURFACE
                    && PRODUCTION_KINDS[assigner.delegateIndex(21)] == BandLaneAssigner.SURFACE
                    && PRODUCTION_KINDS[assigner.delegateIndex(22)] == BandLaneAssigner.SURFACE;
            assertFalse(triple, "20-21-22 must not all be surface, seed " + seed);
            boolean negTriple = PRODUCTION_KINDS[assigner.delegateIndex(-20)] == BandLaneAssigner.SURFACE
                    && PRODUCTION_KINDS[assigner.delegateIndex(-21)] == BandLaneAssigner.SURFACE
                    && PRODUCTION_KINDS[assigner.delegateIndex(-22)] == BandLaneAssigner.SURFACE;
            assertFalse(negTriple, "-20--21--22 must not all be surface, seed " + seed);
        }
    }

    @Test
    void midWindowExcludesEndAndVoidscape() {
        for (long seed = 0; seed < 64; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, seed);
            for (int region = 22; region <= 31; region++) {
                int kind = PRODUCTION_KINDS[assigner.delegateIndex(region)];
                assertNotEquals(BandLaneAssigner.END, kind, "end leaked into mid window seed " + seed);
                assertNotEquals(BandLaneAssigner.VOIDSCAPE, kind, "voidscape leaked into mid window seed " + seed);
            }
        }
    }

    @Test
    void scriptedOutwardFollowsFixedScriptOnBothSides() {
        BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, 7L);
        // 0 → 1（固定地表）；19 → 20 → 21（固定地表两连用同一个 delegate）；31 → 32（固定末地，delegate 3）；32 → 33（固定虚空，delegate 8）
        assertEquals(assigner.delegateIndex(1), assigner.scriptedOutwardDelegate(0));
        assertEquals(assigner.delegateIndex(20), assigner.scriptedOutwardDelegate(19));
        assertEquals(assigner.delegateIndex(21), assigner.scriptedOutwardDelegate(20));
        assertEquals(assigner.delegateIndex(20), assigner.delegateIndex(21), "20|21 固定地表同一 delegate");
        assertEquals(3, assigner.scriptedOutwardDelegate(31));
        assertEquals(8, assigner.scriptedOutwardDelegate(32));
        // 负侧镜像同一剧本：-19 → -20 → -21；-31 → -32；-32 → -33
        assertEquals(assigner.delegateIndex(-20), assigner.scriptedOutwardDelegate(-19));
        assertEquals(assigner.delegateIndex(-21), assigner.scriptedOutwardDelegate(-20));
        assertEquals(assigner.delegateIndex(-20), assigner.delegateIndex(-21), "-20|-21 固定地表同一 delegate");
        assertEquals(3, assigner.scriptedOutwardDelegate(-31));
        assertEquals(8, assigner.scriptedOutwardDelegate(-32));
    }

    @Test
    void scriptedOutwardIsMinusOneForRandomDraws() {
        // 固定地表 20|21 两连之后，22 起为随机抽选：站在 21 时前方是随机 → -1（HUD 显示「未知」）
        BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, 7L);
        assertEquals(-1, assigner.scriptedOutwardDelegate(21));
        assertEquals(-1, assigner.scriptedOutwardDelegate(-21));
    }

    @Test
    void scriptedOutwardFollowsFreshSurfaceRunsAcrossSeeds() {
        for (long seed = 0; seed < 64; seed++) {
            assertFreshSurfaceRunsCloseOutward(new BandLaneAssigner(PRODUCTION_KINDS, seed), 22, 30, seed);
            assertFreshSurfaceRunsCloseOutward(new BandLaneAssigner(PRODUCTION_KINDS, seed), -22, -30, seed);
        }
    }

    /** 正侧 from=22,to=30；负侧 from=-22,to=-30（22 被 20|21 上限锁死，不会成为开段格）。开段格 = 本地表且靠出生点侧邻居非地表。 */
    private static void assertFreshSurfaceRunsCloseOutward(BandLaneAssigner assigner, int from, int to, long seed) {
        int step = from < 0 ? -1 : 1;
        for (int region = from; ; region += step) {
            int here = assigner.delegateIndex(region);
            int inward = assigner.delegateIndex(region - step);
            int outward = assigner.scriptedOutwardDelegate(region);
            if (PRODUCTION_KINDS[here] == BandLaneAssigner.SURFACE
                    && PRODUCTION_KINDS[inward] != BandLaneAssigner.SURFACE) {
                // 刚开的地表连段第一格：向外一格被强制收尾为同一地表 delegate
                assertEquals(here, outward, "seed " + seed + " region " + region);
            } else {
                // 其余随机格（含连段延续格）向外都是抽选 → -1
                assertEquals(-1, outward, "seed " + seed + " region " + region);
            }
            if (region == to) {
                return;
            }
        }
    }

    @Test
    void missingOptionalModFallsBackAndStillCoversRemaining() {
        byte[] kinds = {
            BandLaneAssigner.SURFACE,
            BandLaneAssigner.UNDERGROUND,
            BandLaneAssigner.NETHER,
            BandLaneAssigner.END,
            BandLaneAssigner.TWILIGHT,
            BandLaneAssigner.STARLIGHT,
            BandLaneAssigner.OTHERSIDE,
            BandLaneAssigner.VOIDSCAPE
        };
        for (long seed = 0; seed < 64; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(kinds, seed);
            assertEquals(0, assigner.delegateIndex(16), "region 16 without aether seed " + seed);
            assertEquals(0, assigner.delegateIndex(-16), "region -16 without aether seed " + seed);
            assertEquals(4, assigner.delegateIndex(17), "twilight still present seed " + seed);
            assertSurfaceRunsAndDistinctOthers(assigner, kinds, 22, 48, seed);
            assertWindowCoverage(assigner, kinds, 22, 31, seed);
            assertWindowCoverage(assigner, kinds, 34, 49, seed);
        }
    }

    @Test
    void modDelegateExcludedFromMidButCoveredInFar() {
        byte[] kinds = {
            BandLaneAssigner.SURFACE,
            BandLaneAssigner.UNDERGROUND,
            BandLaneAssigner.NETHER,
            BandLaneAssigner.END,
            BandLaneAssigner.AETHER,
            BandLaneAssigner.TWILIGHT,
            BandLaneAssigner.STARLIGHT,
            BandLaneAssigner.OTHERSIDE,
            BandLaneAssigner.VOIDSCAPE,
            BandLaneAssigner.MOD
        };
        for (byte kind : BandLaneAssigner.pool(22)) {
            assertNotEquals(BandLaneAssigner.MOD, kind, "MOD must stay out of the mid pool");
        }
        for (long seed = 0; seed < 64; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(kinds, seed);
            for (int region = 22; region <= 31; region++) {
                assertNotEquals(
                        BandLaneAssigner.MOD, kinds[assigner.delegateIndex(region)],
                        "MOD leaked into mid window seed " + seed);
            }
            assertWindowCoverage(assigner, kinds, 34, 49, seed);
            assertSurfaceRunsAndDistinctOthers(assigner, kinds, 22, 49, seed);
        }
    }

    @Test
    void positiveAndNegativeRandomSidesAreIndependent() {
        boolean differed = false;
        for (long seed = 0; seed < 256; seed++) {
            BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, seed);
            if (assigner.delegateIndex(22) != assigner.delegateIndex(-22)) {
                differed = true;
                break;
            }
        }
        assertTrue(differed, "signed-region mix should let +22 and -22 diverge on some seeds");
    }

    @Test
    void delegateIndexNeverNegative() {
        BandLaneAssigner assigner = new BandLaneAssigner(PRODUCTION_KINDS, 7L);
        for (int region = -80; region <= 80; region++) {
            int index = assigner.delegateIndex(region);
            assertTrue(index >= 0 && index < PRODUCTION_KINDS.length, "region " + region);
        }
    }

    private static int[] range(BandLaneAssigner assigner, int from, int to) {
        int[] out = new int[to - from + 1];
        for (int i = 0; i < out.length; i++) {
            out[i] = assigner.delegateIndex(from + i);
        }
        return out;
    }

    private static void assertFixedEndBoundariesDistinct(BandLaneAssigner assigner, long seed) {
        int[][] boundaries = {{31, 32}, {33, 34}};
        for (int[] boundary : boundaries) {
            assertNotEquals(
                    assigner.delegateIndex(boundary[0]), assigner.delegateIndex(boundary[1]),
                    "fixed/random boundary matched at seed " + seed + " region " + boundary[1]);
            assertNotEquals(
                    assigner.delegateIndex(-boundary[0]), assigner.delegateIndex(-boundary[1]),
                    "fixed/random boundary matched at seed " + seed + " region -" + boundary[1]);
        }
    }

    private static void assertSurfaceRunsAndDistinctOthers(
            BandLaneAssigner assigner, byte[] kinds, int from, int to, long seed) {
        for (int region = from; region <= to; region++) {
            if (BandLaneAssigner.fixedKind(Math.abs(region)) >= 0) {
                continue;
            }
            int index = assigner.delegateIndex(region);
            int left = assigner.delegateIndex(region - 1);
            int right = assigner.delegateIndex(region + 1);
            if (kinds[index] == BandLaneAssigner.SURFACE) {
                boolean besideSurface = kinds[left] == BandLaneAssigner.SURFACE
                        || kinds[right] == BandLaneAssigner.SURFACE;
                assertTrue(besideSurface, "isolated surface at seed " + seed + " region " + region);
            } else {
                assertNotEquals(index, left, "adjacent delegates matched at seed " + seed + " region " + region);
                assertNotEquals(index, right, "adjacent delegates matched at seed " + seed + " region " + region);
            }
        }
    }

    /**
     * 逐格数地表连段，出生点固定三连 {@code -1, 0, 1} 处清零跳过——那是北星剧本写死的，cap 不管它。
     * 其余每一格都不许把连段推过 {@code max}。
     */
    private static void assertMaxSurfaceRun(
            BandLaneAssigner assigner, byte[] kinds, int from, int to, int max, long seed) {
        int run = 0;
        for (int region = from; region <= to; region++) {
            if (region >= -1 && region <= 1) {
                run = 0;
                continue;
            }
            if (kinds[assigner.delegateIndex(region)] == BandLaneAssigner.SURFACE) {
                run++;
                assertTrue(
                        run <= max,
                        "surface run longer than " + max + " at seed " + seed + " region " + region);
            } else {
                run = 0;
            }
        }
    }

    private static void assertWindowCoverage(BandLaneAssigner assigner, byte[] kinds, int from, int to, long seed) {
        int sample = Math.abs(from) >= Math.abs(to) ? from : to;
        byte[] wanted = BandLaneAssigner.pool(Math.abs(sample));
        boolean[] seen = new boolean[kinds.length];
        for (int region = from; region <= to; region++) {
            seen[assigner.delegateIndex(region)] = true;
        }
        for (int i = 0; i < kinds.length; i++) {
            if (!contains(wanted, kinds[i])) {
                continue;
            }
            assertTrue(seen[i], "missing delegate " + i + " in " + from + ".." + to + " seed " + seed);
        }
    }

    private static void assertPool(BandLaneAssigner assigner, int from, int to, byte[] wanted, long seed) {
        for (int region = from; region <= to; region++) {
            byte kind = PRODUCTION_KINDS[assigner.delegateIndex(region)];
            assertTrue(contains(wanted, kind), "out-of-pool kind " + kind + " at " + region + " seed " + seed);
        }
    }

    private static boolean contains(byte[] wanted, byte kind) {
        for (byte value : wanted) {
            if (value == kind) {
                return true;
            }
        }
        return false;
    }
}
