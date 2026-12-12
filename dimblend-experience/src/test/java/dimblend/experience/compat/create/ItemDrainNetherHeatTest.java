package dimblend.experience.compat.create;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 分液池「下界太热」附加规则的纯函数口径（见 {@link ItemDrainNetherHeat}）。 */
class ItemDrainNetherHeatTest {

    @Test
    void coversIs2r1SquareOnDrainLayerAndTheLayerAbove() {
        // 默认 r=3：覆盖 7x7，层高取分液池自身 y 与其上一层（与 N2 催熟的 y/y+1 扫描同口径）
        assertTrue(ItemDrainNetherHeat.covers(100, 64, -40, 3, 100, 64, -40), "池子自身格");
        assertTrue(ItemDrainNetherHeat.covers(100, 64, -40, 3, 103, 64, -37), "同层四角边界（含）");
        assertTrue(ItemDrainNetherHeat.covers(100, 64, -40, 3, 97, 65, -43), "上一层同角");
        assertTrue(ItemDrainNetherHeat.covers(100, 64, -40, 3, 100, 65, -40), "正上方一层（作物所在格）");
        assertFalse(ItemDrainNetherHeat.covers(100, 64, -40, 3, 104, 64, -40), "X 超出一格");
        assertFalse(ItemDrainNetherHeat.covers(100, 64, -40, 3, 103, 64, -36), "Z 超出一格");
        assertFalse(ItemDrainNetherHeat.covers(100, 64, -40, 3, 100, 66, -40), "上两层不算覆盖");
        assertFalse(ItemDrainNetherHeat.covers(100, 64, -40, 3, 100, 63, -40), "下层不算覆盖");
    }

    @Test
    void coversHandlesNegativeCoordinatesAndRadiusBounds() {
        assertTrue(ItemDrainNetherHeat.covers(-10, 70, -20, 1, -9, 70, -19));
        assertFalse(ItemDrainNetherHeat.covers(-10, 70, -20, 1, -8, 70, -20));
        assertFalse(ItemDrainNetherHeat.covers(-10, 70, -20, 1, -10, 70, -18));
        // 半径下限 0 / 上限 8（Config 允许范围）
        assertTrue(ItemDrainNetherHeat.covers(0, 0, 0, 0, 0, 0, 0));
        assertFalse(ItemDrainNetherHeat.covers(0, 0, 0, 0, 1, 0, 0));
        assertTrue(ItemDrainNetherHeat.covers(0, 0, 0, 8, 8, 0, -8));
        assertFalse(ItemDrainNetherHeat.covers(0, 0, 0, 8, 9, 0, -8));
    }

    @Test
    void coversFootprintMatchesIrrigationCoverageCells() {
        // 与 N1/N2 共用同一覆盖口径：同层格子集合必须与 IrrigationMath.coverageCells 完全一致
        int[] cells = IrrigationMath.coverageCells(100, 64, -40, 3);
        for (int x = cells[0] - 1; x <= cells[3] + 1; x++) {
            for (int z = cells[2] - 1; z <= cells[4] + 1; z++) {
                boolean inCells = x >= cells[0] && x <= cells[3] && z >= cells[2] && z <= cells[4];
                assertEquals(inCells, ItemDrainNetherHeat.covers(100, 64, -40, 3, x, 64, z),
                        "同层格 (" + x + "," + z + ")");
                assertTrue(ItemDrainNetherHeat.covers(100, 64, -40, 3, x, 65, z) == inCells,
                        "上一层格 (" + x + ",65," + z + ")");
            }
        }
    }

    @Test
    void growthIsSuppressedOnlyWhenAllThreeHold() {
        // ② 自然生长封禁 = 下界 且 在覆盖内 且 属于作物族（作物/茎/下界疣）
        assertTrue(ItemDrainNetherHeat.suppressesGrowth(true, true, true));
        assertFalse(ItemDrainNetherHeat.suppressesGrowth(false, true, true), "主世界照常生长");
        assertFalse(ItemDrainNetherHeat.suppressesGrowth(true, false, true), "覆盖半径外照常生长");
        assertFalse(ItemDrainNetherHeat.suppressesGrowth(true, true, false), "非作物族（仙人掌/甘蔗等）不拦");
    }

    @Test
    void plantingIsSuppressedOnlyWhenAllThreeHold() {
        // ③ 种植封禁 = 下界 且 在覆盖内 且 目标是可承载植物的土壤
        assertTrue(ItemDrainNetherHeat.suppressesPlanting(true, true, true));
        assertFalse(ItemDrainNetherHeat.suppressesPlanting(false, true, true), "主世界照常种植");
        assertFalse(ItemDrainNetherHeat.suppressesPlanting(true, false, true), "覆盖半径外照常种植");
        assertFalse(ItemDrainNetherHeat.suppressesPlanting(true, true, false), "非土壤方块（如池壁）不拦");
    }

    @Test
    void growthBoostRunsOnlyOutsideNether() {
        // ② 的 N2 侧：下界内不做骨粉也不再抽水；下界外维持原逻辑
        assertTrue(ItemDrainNetherHeat.growthBoostAllowed(false));
        assertFalse(ItemDrainNetherHeat.growthBoostAllowed(true));
    }

    /**
     * ② 的全局口径（W7，2026-12-12）：<b>整个下界群系</b>里作物族都不长，与分液池覆盖无关。
     * 覆盖参数一旦进了这条规则，没池子的下界就又能种地了——那是本次要修回的行为。
     */
    @Test
    void globalNetherGrowthNeedsNoCoverageButExemptsNativeCrops() {
        assertTrue(ItemDrainNetherHeat.suppressesGrowthEverywhere(true, true, false),
                "下界 + 作物族 + 非下界原生 → 封（哪怕一个分液池都没有）");
        assertFalse(ItemDrainNetherHeat.suppressesGrowthEverywhere(true, true, true),
                "下界疣 / 深红·诡异葡萄是下界原生的，豁免");
        assertFalse(ItemDrainNetherHeat.suppressesGrowthEverywhere(false, true, false),
                "主世界/末地/虚空照常生长");
        assertFalse(ItemDrainNetherHeat.suppressesGrowthEverywhere(true, false, false),
                "非作物族（仙人掌/甘蔗/紫颂花）不拦");
    }

    /**
     * ③ 的全局口径（W7）：下界里「在耕地上种作物」一律拦下并提示太热了；
     * 灵魂沙种下界疣、泥土种浆果、往池壁放箱子都不在判定内。
     */
    @Test
    void globalNetherPlantingNeedsFarmlandAndAPlantableTarget() {
        assertTrue(ItemDrainNetherHeat.suppressesPlantingEverywhere(true, true, true),
                "下界 + 下方是耕地 + 能活 → 拦（哪怕一个分液池都没有）");
        assertFalse(ItemDrainNetherHeat.suppressesPlantingEverywhere(true, false, true),
                "下方不是耕地（灵魂沙/泥土/池壁）→ 不拦");
        assertFalse(ItemDrainNetherHeat.suppressesPlantingEverywhere(true, true, false),
                "植物自己长不活（如把树苗点在耕地上）→ 原版本来也种不上，不重复拦");
        assertFalse(ItemDrainNetherHeat.suppressesPlantingEverywhere(false, true, true),
                "主世界/末地/虚空照常种植");
    }

    /** 旧覆盖口径在覆盖内必须与全局口径同结论，避免两套规则互相打架。 */
    @Test
    void coverageRuleAgreesWithGlobalRuleInsideCoverage() {
        for (boolean nether : new boolean[]{true, false}) {
            for (boolean crop : new boolean[]{true, false}) {
                assertEquals(
                        ItemDrainNetherHeat.suppressesGrowthEverywhere(nether, crop, false),
                        ItemDrainNetherHeat.suppressesGrowth(nether, true, crop),
                        "nether=" + nether + " crop=" + crop);
                assertEquals(
                        ItemDrainNetherHeat.suppressesPlantingEverywhere(nether, true, true),
                        ItemDrainNetherHeat.suppressesPlanting(nether, true, true),
                        "nether=" + nether);
            }
        }
    }
}
