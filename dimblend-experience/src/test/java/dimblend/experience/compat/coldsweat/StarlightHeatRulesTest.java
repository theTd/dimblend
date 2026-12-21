package dimblend.experience.compat.coldsweat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dimblend.experience.compat.bowls.BowlTestBootstrap;
import dimblend.experience.compat.coldsweat.StarlightHeatRules.WaterKind;
import dimblend.experience.compat.coldsweat.StarlightHeatRules.WaterProximityMode;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 批次 1221 永恒星光（Eternal Starlight）方块热源：篝火等价数值、目标方块 id 清单、
 * 热泉石「附近有水」三口径纯判定（含未加载邻格安全）与源码注册契约。
 *
 * <p>纯规则 {@link StarlightHeatRules} 零 Minecraft 依赖；只有 {@link StarlightWaterGate#sample}
 * 的流体分类需要 {@code Bootstrap.bootStrap()} 起方块注册表并临时绑定 {@code FluidTags.WATER}。</p>
 */
class StarlightHeatRulesTest {

    private static final double EPSILON = 1.0E-12;
    private static final int X = 10;
    private static final int Y = 64;
    private static final int Z = 10;

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    // ---------------------------------------------------------------- 篝火等价数值

    /**
     * {@link ColdSweatHeatSources#CAMPFIRE_EQUIVALENT} 与 {@code coldsweat/world.toml:244} 的
     * {@code ["#minecraft:campfires", 25, 7, "f", 50, "lit=true", " ", 400]} 同参：
     * 温度 25 °F（相对）= 25/45 MC、range 7、maxEffect 50 °F = 50/45 MC、minEffect −50/45、
     * minTemp −∞、maxTemp 400 °F（绝对）= (400−32)/45 MC、fade true、logarithmic false。
     */
    @Test
    void campfireEquivalentProfileMatchesColdSweatCampfireEntry() {
        ColdSweatHeatSources.HeatProfile campfire = ColdSweatHeatSources.CAMPFIRE_EQUIVALENT;

        assertEquals(25.0 / 45.0, campfire.temperatureMc(), EPSILON, "temperature = 25 F");
        assertEquals(7.0, campfire.range(), EPSILON, "range = 7");
        assertEquals(-50.0 / 45.0, campfire.minEffectMc(), EPSILON, "minEffect = -50 F");
        assertEquals(50.0 / 45.0, campfire.maxEffectMc(), EPSILON, "maxEffect = +50 F");
        assertEquals(Double.NEGATIVE_INFINITY, campfire.minTemperatureMc(), "minTemp = -infinity");
        assertEquals((400.0 - 32.0) / 45.0, campfire.maxTemperatureMc(), EPSILON,
                "maxTemp = 400 F absolute = (400-32)/45");
        assertTrue(campfire.fade(), "fade = true（距离线性衰减）");
        assertFalse(campfire.logarithmic(), "营火条目没有第九位 true：logarithmic = false");
        // 与 Fahrenheit 换算函数同源
        assertEquals(ColdSweatHeatSources.fahrenheitToMc(25.0, false), campfire.temperatureMc(), EPSILON);
        assertEquals(-ColdSweatHeatSources.fahrenheitToMc(50.0, false), campfire.minEffectMc(), EPSILON);
        assertEquals(ColdSweatHeatSources.fahrenheitToMc(50.0, false), campfire.maxEffectMc(), EPSILON);
        assertEquals(ColdSweatHeatSources.fahrenheitToMc(400.0, true), campfire.maxTemperatureMc(), EPSILON);
    }

    /** 若本机装着开发整合包，直接拿 {@code world.toml} 的 {@code #minecraft:campfires} 原行复算。 */
    @Test
    void campfireEquivalentAgreesWithInstalledWorldTomlWhenAvailable() throws IOException {
        Path toml = Path.of("E:/misc/TrainTripWorld/config/coldsweat/world.toml");
        assumeTrue(Files.exists(toml), "本机没有开发整合包，跳过 world.toml 比对");

        String campfireRow = null;
        for (String line : Files.readAllLines(toml, StandardCharsets.UTF_8)) {
            if (line.contains("\"#minecraft:campfires\",")) {
                campfireRow = line;
                break;
            }
        }
        assertNotNull(campfireRow, "world.toml 里找不到 #minecraft:campfires 条目");

        int open = campfireRow.indexOf('[');
        int close = campfireRow.lastIndexOf(']');
        assertTrue(open >= 0 && close > open, "campfires 行格式异常: " + campfireRow);
        String[] cells = campfireRow.substring(open + 1, close).split(",");
        assertEquals(8, cells.length, "campfires 行应为 8 列（无第九位 logarithmic）: " + campfireRow);

        assertEquals("f", cells[3].trim().replace("\"", ""));
        assertEquals("lit=true", cells[5].trim().replace("\"", ""));
        ColdSweatHeatSources.HeatProfile campfire = ColdSweatHeatSources.CAMPFIRE_EQUIVALENT;
        assertEquals(Double.parseDouble(cells[1].trim()) / 45.0, campfire.temperatureMc(), EPSILON);
        assertEquals(Double.parseDouble(cells[2].trim()), campfire.range(), EPSILON);
        assertEquals(Double.parseDouble(cells[4].trim()) / 45.0, campfire.maxEffectMc(), EPSILON);
        assertEquals(-Double.parseDouble(cells[4].trim()) / 45.0, campfire.minEffectMc(), EPSILON);
        assertEquals((Double.parseDouble(cells[7].trim()) - 32.0) / 45.0,
                campfire.maxTemperatureMc(), EPSILON);
        assertTrue(campfire.fade());
        assertFalse(campfire.logarithmic());
    }

    // ---------------------------------------------------------------- 目标方块 id 清单

    /** 熔融星泉岩：本体 + 3 个同源 Stellagmite 变体，恰好 4 个 id。 */
    @Test
    void moltenStellagmiteTargetListIsExact() {
        assertEquals(List.of(
                "eternal_starlight:molten_stellagmite",
                "eternal_starlight:molten_stellagmite_slab",
                "eternal_starlight:molten_stellagmite_stairs",
                "eternal_starlight:molten_stellagmite_wall"), StarlightHeatRules.MOLTEN_STELLAGMITE_IDS);
        assertEquals("eternal_starlight:molten_stellagmite", StarlightHeatRules.MOLTEN_STELLAGMITE_ID);
    }

    /** 热泉石：只注册本体 {@code thermal_springstone}，一个不多。 */
    @Test
    void thermalSpringstoneOnlyRegistersTheBaseBlock() {
        assertEquals(List.of("eternal_starlight:thermal_springstone"), StarlightHeatRules.THERMAL_SPRINGSTONE_IDS);
        assertEquals(1, StarlightHeatRules.THERMAL_SPRINGSTONE_IDS.size());
        assertTrue(StarlightHeatRules.THERMAL_SPRINGSTONE_IDS.contains(StarlightHeatRules.THERMAL_SPRINGSTONE_ID));
    }

    /** 热泉石建筑砖/台阶/楼梯/墙（共 7 个变体）必须全部排除出所有热源清单。 */
    @Test
    void thermalSpringstoneVariantsAndBricksAreExcludedEverywhere() {
        List<String> excluded = List.of(
                "eternal_starlight:thermal_springstone_slab",
                "eternal_starlight:thermal_springstone_stairs",
                "eternal_starlight:thermal_springstone_wall",
                "eternal_starlight:thermal_springstone_bricks",
                "eternal_starlight:thermal_springstone_brick_slab",
                "eternal_starlight:thermal_springstone_brick_stairs",
                "eternal_starlight:thermal_springstone_brick_wall");
        assertEquals(excluded, StarlightHeatRules.EXCLUDED_THERMAL_SPRINGSTONE_IDS,
                "排除清单必须与决策口径逐项一致");

        List<String> allHeatTargets = new ArrayList<>();
        allHeatTargets.addAll(StarlightHeatRules.MOLTEN_STELLAGMITE_IDS);
        allHeatTargets.addAll(StarlightHeatRules.THERMAL_SPRINGSTONE_IDS);
        allHeatTargets.addAll(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS);
        for (String id : excluded) {
            assertFalse(allHeatTargets.contains(id), "排除的热泉石变体不得进入任何热源清单: " + id);
        }

        // 同族里只要以 thermal_springstone 开头、不是本体的，一律不得出现。
        for (String id : allHeatTargets) {
            if (id.startsWith("eternal_starlight:thermal_springstone")) {
                assertEquals("eternal_starlight:thermal_springstone", id,
                        "热泉石族只允许本体发热，发现: " + id);
            }
        }
        // 非熔融星泉岩（stellagmite / polished_stellagmite 系列）也不得混入。
        for (String id : allHeatTargets) {
            assertFalse(id.contains("polished_stellagmite"), "磨制星泉岩不是热源: " + id);
            if (id.contains("stellagmite")) {
                assertTrue(id.startsWith("eternal_starlight:molten_stellagmite"), "只允许熔融变体: " + id);
            }
        }
    }

    /**
     * 星核矿石（决策 #5）：生效清单只有 2 种石头类（阴沉石 + 虚空石）；
     * 恒冰/霾冰里的 2 种冰类星核矿石明确排除，不得进入任何生效热源清单。
     */
    @Test
    void starcoreOreDefaultListIsOnlyTheTwoStoneOres() {
        assertEquals(List.of(
                "eternal_starlight:grimstone_starcore_ore",
                "eternal_starlight:voidstone_starcore_ore"), StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS);
        assertSame(StarlightHeatRules.STARCORE_ORES_STONE_IDS, StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS,
                "决策 #5 生效清单必须就是 2 种石头类星核矿石");
        assertEquals(2, StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS.size());

        assertTrue(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS.contains("eternal_starlight:grimstone_starcore_ore"),
                "阴沉石星核矿石必须发热");
        assertTrue(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS.contains("eternal_starlight:voidstone_starcore_ore"),
                "虚空石星核矿石必须发热");

        assertEquals(List.of(
                "eternal_starlight:eternal_ice_starcore_ore",
                "eternal_starlight:haze_ice_starcore_ore"), StarlightHeatRules.EXCLUDED_STARCORE_IDS,
                "明确排除的冰类星核矿石清单必须逐项一致");
        for (String excluded : List.of(
                "eternal_starlight:eternal_ice_starcore_ore",
                "eternal_starlight:haze_ice_starcore_ore")) {
            assertFalse(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS.contains(excluded),
                    "恒冰/霾冰星核矿石不得进入生效热源清单: " + excluded);
            assertTrue(StarlightHeatRules.EXCLUDED_STARCORE_IDS.contains(excluded),
                    "恒冰/霾冰星核矿石必须在排除清单里: " + excluded);
        }

        // 全部 4 种（含冰类）与存储块口径只作为数据记录保留，不能被误接进生效清单。
        assertEquals(List.of(
                "eternal_starlight:grimstone_starcore_ore",
                "eternal_starlight:voidstone_starcore_ore",
                "eternal_starlight:eternal_ice_starcore_ore",
                "eternal_starlight:haze_ice_starcore_ore"), StarlightHeatRules.STARCORE_ORES_ALL_IDS);
        assertFalse(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS == StarlightHeatRules.STARCORE_ORES_ALL_IDS,
                "生效清单不得再指向 4 种全集");
        assertEquals(List.of(
                "eternal_starlight:grimstone_starcore_ore",
                "eternal_starlight:voidstone_starcore_ore"), StarlightHeatRules.STARCORE_ORES_STONE_IDS);
        assertEquals(List.of(
                "eternal_starlight:starcore_block",
                "eternal_starlight:blazing_starcore_block"), StarlightHeatRules.STARCORE_STORAGE_BLOCK_IDS);

        // 复核：所有生效热源目标里都不含 2 种冰类星核矿石。
        List<String> allActiveTargets = new ArrayList<>();
        allActiveTargets.addAll(StarlightHeatRules.MOLTEN_STELLAGMITE_IDS);
        allActiveTargets.addAll(StarlightHeatRules.THERMAL_SPRINGSTONE_IDS);
        allActiveTargets.addAll(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS);
        for (String excluded : StarlightHeatRules.EXCLUDED_STARCORE_IDS) {
            assertFalse(allActiveTargets.contains(excluded), "排除的星核矿石不得进入任何生效热源清单: " + excluded);
        }
    }

    /** 所有目标 id 都在 eternal_starlight 命名空间下。 */
    @Test
    void everyTargetIdLivesInTheEternalStarlightNamespace() {
        List<String> all = new ArrayList<>();
        all.addAll(StarlightHeatRules.MOLTEN_STELLAGMITE_IDS);
        all.addAll(StarlightHeatRules.THERMAL_SPRINGSTONE_IDS);
        all.addAll(StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS);
        all.addAll(StarlightHeatRules.EXCLUDED_THERMAL_SPRINGSTONE_IDS);
        all.addAll(StarlightHeatRules.EXCLUDED_STARCORE_IDS);
        all.addAll(StarlightHeatRules.STARCORE_ORES_STONE_IDS);
        all.addAll(StarlightHeatRules.STARCORE_ORES_ALL_IDS);
        all.addAll(StarlightHeatRules.STARCORE_STORAGE_BLOCK_IDS);
        for (String id : all) {
            assertTrue(id.startsWith(StarlightHeatRules.NAMESPACE + ":"),
                    "id 必须以 eternal_starlight: 开头: " + id);
        }
    }

    // ---------------------------------------------------------------- 热泉石「附近有水」纯判定

    /** 默认口径必须是决策页默认项：6 面相邻（或自身含水）。 */
    @Test
    void defaultWaterProximityModeIsAdjacentSix() {
        assertEquals(WaterProximityMode.ADJACENT_6, StarlightHeatRules.WATER_PROXIMITY_MODE);
        assertEquals(List.of(
                WaterProximityMode.ADJACENT_6,
                WaterProximityMode.ABOVE_WATER_SOURCE,
                WaterProximityMode.CUBE_3X3X3), List.of(WaterProximityMode.values()));
    }

    /** ADJACENT_6：东/西/上/下/南/北任一格有水（水源或流动水都算）即成立。 */
    @Test
    void adjacentSixDetectsWaterOnAnyOfTheSixFaces() {
        int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] face : faces) {
            FakeWorld source = new FakeWorld().put(X + face[0], Y + face[1], Z + face[2], WaterKind.SOURCE);
            assertTrue(source.nearby(WaterProximityMode.ADJACENT_6, X, Y, Z),
                    "水源在相邻面 " + cell(face) + " 时必须成立");

            FakeWorld flowing = new FakeWorld().put(X + face[0], Y + face[1], Z + face[2], WaterKind.FLOWING);
            assertTrue(flowing.nearby(WaterProximityMode.ADJACENT_6, X, Y, Z),
                    "流动水在相邻面 " + cell(face) + " 时也算附近有水");
        }
    }

    /** ADJACENT_6：斜角、隔一格的水与自身格的水都不算；第一格命中后立即短路。 */
    @Test
    void adjacentSixIgnoresDiagonalAndDistantWater() {
        int[][] notAdjacent = {
                {1, 1, 0}, {1, 0, 1}, {0, 1, 1}, {1, 1, 1}, {-1, 1, -1}, {2, 0, 0}, {0, 0, 2}, {0, 2, 0}, {0, 0, 0}
        };
        for (int[] offset : notAdjacent) {
            FakeWorld world = new FakeWorld().put(X + offset[0], Y + offset[1], Z + offset[2], WaterKind.SOURCE);
            assertFalse(world.nearby(WaterProximityMode.ADJACENT_6, X, Y, Z),
                    "非 6 面相邻格 " + cell(offset) + " 不应让 ADJACENT_6 成立");
        }
        assertFalse(new FakeWorld().nearby(WaterProximityMode.ADJACENT_6, X, Y, Z), "周围无水 → 不成立");

        FakeWorld shortCircuit = new FakeWorld()
                .put(X + 1, Y, Z, WaterKind.SOURCE)
                .put(X - 1, Y, Z, WaterKind.SOURCE);
        assertTrue(shortCircuit.nearby(WaterProximityMode.ADJACENT_6, X, Y, Z));
        assertEquals(List.of(new Cell(X + 1, Y, Z)), shortCircuit.sampled,
                "命中第一格后必须短路，不再采样后面的邻格");
        assertEquals(1, shortCircuit.chunkQueries.size(), "短路后不应再为后续邻格查区块");
    }

    /** ABOVE_WATER_SOURCE：只认正上方一格的水源；流动水/侧面/下方/上方第二格都不算。 */
    @Test
    void aboveWaterSourceOnlyAcceptsSourceDirectlyAbove() {
        FakeWorld aboveSource = new FakeWorld().put(X, Y + 1, Z, WaterKind.SOURCE);
        assertTrue(aboveSource.nearby(WaterProximityMode.ABOVE_WATER_SOURCE, X, Y, Z));
        assertEquals(List.of(new Cell(X, Y + 1, Z)), aboveSource.sampled, "只查询正上方一格");

        FakeWorld aboveFlowing = new FakeWorld().put(X, Y + 1, Z, WaterKind.FLOWING);
        assertFalse(aboveFlowing.nearby(WaterProximityMode.ABOVE_WATER_SOURCE, X, Y, Z),
                "正上方是流动水（非水源）不成立——与 ES 原版冒泡柱口径一致");
        assertEquals(List.of(new Cell(X, Y + 1, Z)), aboveFlowing.sampled);

        int[][] elsewhere = {{0, -1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 2, 0}};
        for (int[] offset : elsewhere) {
            FakeWorld world = new FakeWorld().put(X + offset[0], Y + offset[1], Z + offset[2], WaterKind.SOURCE);
            assertFalse(world.nearby(WaterProximityMode.ABOVE_WATER_SOURCE, X, Y, Z),
                    "ABOVE_WATER_SOURCE 不认 " + cell(offset));
        }
    }

    /** CUBE_3X3X3：除自身外 26 格任意一格有水（含斜角/正上正下）即成立；再远一格不算。 */
    @Test
    void cube3x3x3DetectsWaterAtEveryOneOfThe26Neighbors() {
        int checked = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    checked++;
                    FakeWorld world = new FakeWorld().put(X + dx, Y + dy, Z + dz, WaterKind.SOURCE);
                    assertTrue(world.nearby(WaterProximityMode.CUBE_3X3X3, X, Y, Z),
                            "3x3x3 邻格 (" + dx + "," + dy + "," + dz + ") 有水时必须成立");
                    assertTrue(world.sampled.contains(new Cell(X + dx, Y + dy, Z + dz)));
                }
            }
        }
        assertEquals(26, checked);

        FakeWorld flowingCorner = new FakeWorld().put(X + 1, Y + 1, Z + 1, WaterKind.FLOWING);
        assertTrue(flowingCorner.nearby(WaterProximityMode.CUBE_3X3X3, X, Y, Z), "斜角流动水也算");

        int[][] outside = {{2, 0, 0}, {-2, 0, 0}, {0, 2, 0}, {0, -2, 0}, {0, 0, 2}, {0, 0, -2}};
        for (int[] offset : outside) {
            FakeWorld world = new FakeWorld().put(X + offset[0], Y + offset[1], Z + offset[2], WaterKind.SOURCE);
            assertFalse(world.nearby(WaterProximityMode.CUBE_3X3X3, X, Y, Z),
                    "3x3x3 之外的 " + cell(offset) + " 不应让 CUBE_3X3X3 成立");
        }
    }

    /** 自身含水（FluidTags.WATER）时三种口径都直接成立，且不触发任何邻格查询。 */
    @Test
    void selfWaterShortCircuitsEveryMode() {
        for (WaterProximityMode mode : WaterProximityMode.values()) {
            FakeWorld world = new FakeWorld();
            assertTrue(world.nearby(mode, true, X, Y, Z), "selfWater=true 时 " + mode + " 必须直接成立");
            assertTrue(world.chunkQueries.isEmpty(), "自身含水时不该查区块");
            assertTrue(world.sampled.isEmpty(), "自身含水时不该读邻格");
        }
    }

    /** mode 传 null 时回退到默认口径（ADJACENT_6）。 */
    @Test
    void nullModeFallsBackToDefaultMode() {
        FakeWorld adjacent = new FakeWorld().put(X + 1, Y, Z, WaterKind.SOURCE);
        assertTrue(adjacent.nearby(null, false, X, Y, Z), "null 口径按默认 ADJACENT_6 判定");

        FakeWorld diagonal = new FakeWorld().put(X + 1, Y + 1, Z + 1, WaterKind.SOURCE);
        assertFalse(diagonal.nearby(null, false, X, Y, Z), "默认口径不认斜角水");
    }

    /** waterAt 返回 null 按无水处理（防御性）。 */
    @Test
    void nullWaterSampleIsTreatedAsNoWater() {
        boolean result = StarlightHeatRules.hasNearbyWater(
                WaterProximityMode.ADJACENT_6, false, X, Y, Z,
                (chunkX, chunkZ) -> true,
                (blockX, blockY, blockZ) -> null);
        assertFalse(result);
    }

    // ---------------------------------------------------------------- 未加载邻格安全

    /**
     * 跨区块边界时：{@code nx >> 4, nz >> 4} 指向未加载的邻区块 → 绝不能调用 {@code waterAt}
     * （FakeWorld 一旦读到未加载区块就抛 AssertionError），整体按无水处理。
     */
    @Test
    void unloadedNeighborChunkIsSkippedBeforeAnyBlockStateRead() {
        // 原点 (15,64,15)：东邻 x=16 落在区块 (1,0)。
        FakeWorld world = new FakeWorld()
                .unload(1, 0)
                .put(16, Y, 15, WaterKind.SOURCE);
        assertFalse(world.nearby(WaterProximityMode.ADJACENT_6, 15, Y, 15),
                "唯一的水在未加载区块 (1,0) 里，必须按无水处理");
        assertFalse(world.sampled.contains(new Cell(16, Y, 15)), "未加载区块的邻格绝不能进入流体采样");
        assertTrue(world.chunkQueries.contains(new Chunk(1, 0)), "必须先询问区块 (1,0) 是否已加载");

        // 同一格：把区块 (1,0) 标为已加载后，东邻的水立刻生效。
        FakeWorld loaded = new FakeWorld().put(16, Y, 15, WaterKind.SOURCE);
        assertTrue(loaded.nearby(WaterProximityMode.ADJACENT_6, 15, Y, 15));
        assertTrue(loaded.sampled.contains(new Cell(16, Y, 15)));
    }

    /** 南邻跨 z 边界（z=15 → 16 落区块 (0,1)）与负坐标（x=-1 → -2 落区块 (-1,0)）同口径。 */
    @Test
    void unloadedNeighborGuardUsesArithmeticShiftForPositiveAndNegativeCoordinates() {
        // 南邻：origin (15,64,15)，(15,64,16) 在区块 (0,1)。
        FakeWorld southUnloaded = new FakeWorld()
                .unload(0, 1)
                .put(15, Y, 16, WaterKind.SOURCE);
        assertFalse(southUnloaded.nearby(WaterProximityMode.ADJACENT_6, 15, Y, 15));
        assertFalse(southUnloaded.sampled.contains(new Cell(15, Y, 16)));
        assertTrue(southUnloaded.chunkQueries.contains(new Chunk(0, 1)));

        // 负坐标：origin x=-1，西邻 x=-2 在区块 (-1,0)。
        FakeWorld westUnloaded = new FakeWorld()
                .unload(-1, 0)
                .put(-2, Y, 0, WaterKind.SOURCE);
        assertFalse(westUnloaded.nearby(WaterProximityMode.ADJACENT_6, -1, Y, 0));
        assertFalse(westUnloaded.sampled.contains(new Cell(-2, Y, 0)));
        assertTrue(westUnloaded.chunkQueries.contains(new Chunk(-1, 0)));

        FakeWorld westLoaded = new FakeWorld().put(-2, Y, 0, WaterKind.SOURCE);
        assertTrue(westLoaded.nearby(WaterProximityMode.ADJACENT_6, -1, Y, 0));
        assertTrue(westLoaded.sampled.contains(new Cell(-2, Y, 0)));
    }

    /** 负坐标边界 chunk 映射：-16 >> 4 = -1，-17 >> 4 = -2（算术右移，不是截断）。 */
    @Test
    void negativeBlockCoordinatesMapToFloorChunks() {
        FakeWorld world = new FakeWorld();
        assertFalse(world.nearby(WaterProximityMode.ADJACENT_6, -16, Y, -16), "周围无水");
        assertTrue(world.chunkQueries.contains(new Chunk(-1, -1)), "原点 (-16,-16) 应在区块 (-1,-1)");
        assertTrue(world.chunkQueries.contains(new Chunk(-2, -1)), "西邻 (-17) 应在区块 (-2,-1)");
        assertTrue(world.chunkQueries.contains(new Chunk(-1, -2)), "北邻 (-17) 应在区块 (-1,-2)");
    }

    /** CUBE_3X3X3 跨边界：未加载区块里的斜角水被跳过；已加载区块里的水仍能被发现。 */
    @Test
    void cubeModeSkipsUnloadedCornerChunksButKeepsLoadedNeighbors() {
        // origin (15,64,15)：x=16 / z=16 伸进区块 (1,0)/(0,1)/(1,1)。
        FakeWorld world = new FakeWorld()
                .unload(1, 0)
                .unload(0, 1)
                .unload(1, 1)
                .put(16, Y, 16, WaterKind.SOURCE);
        assertFalse(world.nearby(WaterProximityMode.CUBE_3X3X3, 15, Y, 15),
                "唯一的水在未加载的斜角区块 (1,1) 里，必须按无水处理");
        assertFalse(world.sampled.contains(new Cell(16, Y, 16)), "未加载区块的角落格不能被采样");
        for (Cell sampled : world.sampled) {
            assertFalse(world.unloadedChunks.contains(new Chunk(sampled.x() >> 4, sampled.z() >> 4)),
                    "任何未加载区块的格子都不该被采样: " + sampled);
        }

        // 同区块 (0,0) 内 (14,64,14) 有水 → 成立；未加载区块的 (16,64,16) 仍不可被采样。
        world.put(14, Y, 14, WaterKind.SOURCE);
        assertTrue(world.nearby(WaterProximityMode.CUBE_3X3X3, 15, Y, 15));
        assertTrue(world.sampled.contains(new Cell(14, Y, 14)));
        assertFalse(world.sampled.contains(new Cell(16, Y, 16)));
    }

    /** ABOVE_WATER_SOURCE 同样先过区块守卫：连原点区块报告未加载时也不读任何状态。 */
    @Test
    void aboveModeAlsoGuardsChunkBeforeReadingState() {
        FakeWorld world = new FakeWorld()
                .unload(0, 0)
                .put(5, Y + 1, 5, WaterKind.SOURCE);
        assertFalse(world.nearby(WaterProximityMode.ABOVE_WATER_SOURCE, 5, Y, 5));
        assertTrue(world.sampled.isEmpty());
        assertTrue(world.chunkQueries.contains(new Chunk(0, 0)));
    }

    // ---------------------------------------------------------------- 流体采样（StarlightWaterGate）

    /**
     * {@link StarlightWaterGate#sample}：水源 → SOURCE；流动水 → FLOWING；含水台阶 → SOURCE；
     * 干方块/岩浆/空气 → NONE。需要 {@code FluidTags.WATER} 绑定（纯单测只跑 Bootstrap，
     * 标签通常在数据包加载时才绑定，这里临时绑上再还原）。
     */
    @Test
    void starlightWaterGateClassifiesFluidStates() {
        withWaterTagBound(() -> {
            assertEquals(WaterKind.SOURCE, StarlightWaterGate.sample(Blocks.WATER.defaultBlockState()),
                    "water[level=0] 是水源");
            assertEquals(WaterKind.FLOWING, StarlightWaterGate.sample(
                    Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 4)), "LEVEL>0 是流动水");
            BlockState waterlogged = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
            assertEquals(WaterKind.SOURCE, StarlightWaterGate.sample(waterlogged),
                    "含水方块 = FluidTags.WATER 水源");
            assertTrue(StarlightWaterGate.selfContainsWater(waterlogged));
            assertFalse(StarlightWaterGate.selfContainsWater(Blocks.OAK_SLAB.defaultBlockState()));

            assertEquals(WaterKind.NONE, StarlightWaterGate.sample(Blocks.OAK_SLAB.defaultBlockState()));
            assertEquals(WaterKind.NONE, StarlightWaterGate.sample(Blocks.STONE.defaultBlockState()));
            assertEquals(WaterKind.NONE, StarlightWaterGate.sample(Blocks.AIR.defaultBlockState()));
            assertEquals(WaterKind.NONE, StarlightWaterGate.sample(Blocks.LAVA.defaultBlockState()),
                    "岩浆不是 FluidTags.WATER");
            assertEquals(WaterKind.NONE, StarlightWaterGate.sample(null));
        });
    }

    // ---------------------------------------------------------------- 源码契约

    /** 注册入口：{@code eternal_starlight} 在场才加载内部类；三条清单都走 {@code CAMPFIRE_EQUIVALENT}。 */
    @Test
    void registrationIsGatedOnEternalStarlightAndUsesCampfireProfile() throws IOException {
        String source = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/ColdSweatHeatSources.java");

        String dispatch = slice(source, "private static void onRegisterBlockTemps", "private static void registerStoves");
        assertTrue(dispatch.contains("isLoaded(\"eternal_starlight\")"),
                "eternal_starlight 缺席时必须早退，内部类不能被加载");
        assertTrue(dispatch.contains("Starlight.register(event)"));

        String starlight = slice(source, "private static final class Starlight", "private static final class Propulsion");
        assertTrue(starlight.contains("ColdSweatHeatSources.CAMPFIRE_EQUIVALENT"));
        assertTrue(starlight.contains("ColdSweatHeatBlockTemps.ambient("), "熔融星泉岩/星核矿石走无条件 entry");
        assertTrue(starlight.contains("ColdSweatHeatBlockTemps.campfire("), "热泉石走带门控的篝火 entry");
        assertTrue(starlight.contains("StarlightWaterGate::isActive"), "热泉石门控必须接 StarlightWaterGate");
        assertTrue(starlight.contains("StarlightHeatRules.MOLTEN_STELLAGMITE_IDS"));
        assertTrue(starlight.contains("StarlightHeatRules.THERMAL_SPRINGSTONE_IDS"));
        assertTrue(starlight.contains("StarlightHeatRules.STARCORE_HEAT_SOURCE_IDS"));
        assertTrue(starlight.contains("event.register("), "ES 方块原本零热值，追加注册即可");
        assertFalse(starlight.contains("registerFirst("), "ES 方块无需抢占下标 0");
        for (String excluded : StarlightHeatRules.EXCLUDED_THERMAL_SPRINGSTONE_IDS) {
            assertFalse(starlight.contains(excluded), "Starlight 不得硬编码被排除的热泉石变体: " + excluded);
        }

        String campfireFactory = slice(source, "static BlockTemp campfire(", "private static final class Gated");
        assertTrue(campfireFactory.contains("new Gated(ColdSweatHeatSources.CAMPFIRE_EQUIVALENT"));
    }

    /** 区块守卫必须先于任何方块状态读取：纯规则里只有一处 {@code waterAt.waterAt} 调用且位于 isLoaded 之后。 */
    @Test
    void waterRuleChecksChunkLoadedBeforeSamplingAndStaysMinecraftFree() throws IOException {
        String rules = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/StarlightHeatRules.java");
        assertFalse(rules.contains("import net.minecraft"), "StarlightHeatRules 必须零 Minecraft 依赖");
        assertFalse(rules.contains("import com.momosoftworks"), "StarlightHeatRules 必须零 ColdSweat 依赖");
        assertEquals(1, occurrences(rules, "waterAt.waterAt("), "全类只能有一处流体采样入口");
        String sampleLoaded = slice(rules, "private static WaterKind sampleLoaded", "private static boolean isWater(");
        int guard = sampleLoaded.indexOf("chunkLoaded.isLoaded(");
        int read = sampleLoaded.indexOf("waterAt.waterAt(");
        assertTrue(guard >= 0, "sampleLoaded 必须先做区块已加载守卫");
        assertTrue(read > guard, "区块守卫必须在流体采样之前");
    }

    /**
     * 生产门控：传入 {@code level::hasChunk} 做第一道守卫，随后只用非阻塞
     * {@code getChunkSource().getChunkNow(nx >> 4, nz >> 4)} 取已就绪 FULL 区块并直接读
     * {@code chunk.getFluidState(neighborPos)}；绝不调用会 managedBlock 等区块的
     * {@code level.getBlockState} / {@code level.getChunk}（Blocking #4）。
     */
    @Test
    void waterGateWiresChunkGuardAndUsesFluidTagsWater() throws IOException {
        String gate = moduleSource("src/main/java/dimblend/experience/compat/coldsweat/StarlightWaterGate.java");
        assertTrue(gate.contains("level::hasChunk"), "必须把 level::hasChunk 作为区块守卫传给纯规则");
        assertTrue(gate.contains("StarlightHeatRules.WATER_PROXIMITY_MODE"), "口径必须读 StarlightHeatRules 的常量");
        assertTrue(gate.contains("FluidTags.WATER"), "水的口径是 FluidTags.WATER");
        assertTrue(gate.contains("LevelChunk chunk = level.getChunkSource().getChunkNow(nx >> 4, nz >> 4)"),
                "必须用 ChunkSource#getChunkNow 非阻塞取已就绪 FULL 区块（不等待未完成 future）");
        assertTrue(gate.contains("chunk.getFluidState(new BlockPos(nx, ny, nz))"),
                "就绪后必须直接读 LevelChunk 的流体状态");
        assertTrue(gate.contains("if (chunk == null)"), "getChunkNow 返回 null（未就绪）必须跳过该面");
        assertFalse(gate.contains("level.getBlockState("),
                "绝不调用 Level#getBlockState（会经加载式 getChunk 同步阻塞等区块）");
        assertFalse(gate.contains("getChunk("), "禁止任何可能加载区块的 getChunk 调用");
        assertFalse(gate.contains("net.minecraft.client"), "专用服务器安全：不得引用客户端类");
    }

    // ---------------------------------------------------------------- 工具

    private record Cell(int x, int y, int z) {
    }

    private record Chunk(int x, int z) {
    }

    private static String cell(int[] offset) {
        return "(" + offset[0] + "," + offset[1] + "," + offset[2] + ")";
    }

    /** 假世界：记录每次区块询问与流体采样；读到未加载区块直接 AssertionError。 */
    private static final class FakeWorld {

        private final Map<Cell, WaterKind> water = new HashMap<>();
        private final Set<Chunk> unloadedChunks = new HashSet<>();
        private final List<Chunk> chunkQueries = new ArrayList<>();
        private final List<Cell> sampled = new ArrayList<>();

        private FakeWorld put(int x, int y, int z, WaterKind kind) {
            water.put(new Cell(x, y, z), kind);
            return this;
        }

        private FakeWorld unload(int chunkX, int chunkZ) {
            unloadedChunks.add(new Chunk(chunkX, chunkZ));
            return this;
        }

        private boolean isLoaded(int chunkX, int chunkZ) {
            Chunk chunk = new Chunk(chunkX, chunkZ);
            chunkQueries.add(chunk);
            return !unloadedChunks.contains(chunk);
        }

        private WaterKind waterAt(int x, int y, int z) {
            Cell cell = new Cell(x, y, z);
            if (unloadedChunks.contains(new Chunk(x >> 4, z >> 4))) {
                throw new AssertionError("温度扫描读了未加载区块里的方块状态: " + cell);
            }
            sampled.add(cell);
            return water.getOrDefault(cell, WaterKind.NONE);
        }

        private boolean nearby(WaterProximityMode mode, int x, int y, int z) {
            return nearby(mode, false, x, y, z);
        }

        private boolean nearby(WaterProximityMode mode, boolean selfWater, int x, int y, int z) {
            return StarlightHeatRules.hasNearbyWater(mode, selfWater, x, y, z, this::isLoaded, this::waterAt);
        }
    }

    /** 临时绑定 {@code FluidTags.WATER}（Bootstrap 本身不绑数据包标签），结束后还原。 */
    private static void withWaterTagBound(Runnable assertions) {
        var registry = BuiltInRegistries.FLUID;
        Map<TagKey<Fluid>, List<Holder<Fluid>>> previous = new HashMap<>();
        registry.getTags().forEach(pair -> previous.put(pair.getFirst(), pair.getSecond().stream().toList()));
        previous.putIfAbsent(FluidTags.WATER, List.of());
        Map<TagKey<Fluid>, List<Holder<Fluid>>> tags = new HashMap<>(previous);
        tags.put(FluidTags.WATER, List.of(
                Fluids.WATER.builtInRegistryHolder(),
                Fluids.FLOWING_WATER.builtInRegistryHolder()));
        try {
            registry.bindTags(tags);
            assertions.run();
        } finally {
            registry.bindTags(previous);
        }
    }

    /** 模块内源码文本（从测试工作目录逐级向上找，与 PropulsionHeatCompatTest 同口径）。 */
    private static String moduleSource(String relative) throws IOException {
        Path start = Path.of("").toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path direct = dir.resolve(relative);
            if (Files.exists(direct)) {
                return Files.readString(direct, StandardCharsets.UTF_8);
            }
            Path inModule = dir.resolve("dimblend-experience").resolve(relative);
            if (Files.exists(inModule)) {
                return Files.readString(inModule, StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("找不到 " + relative + "（从 " + start + " 逐级向上都没找到）");
    }

    private static String slice(String source, String fromMarker, String toMarker) {
        int from = source.indexOf(fromMarker);
        assertTrue(from >= 0, "源码里找不到起始标记: " + fromMarker);
        int to = source.indexOf(toMarker, from + fromMarker.length());
        assertTrue(to > from, "源码里找不到结束标记: " + toMarker);
        return source.substring(from, to);
    }

    private static int occurrences(String source, String token) {
        int count = 0;
        int index = source.indexOf(token);
        while (index >= 0) {
            count++;
            index = source.indexOf(token, index + token.length());
        }
        return count;
    }
}