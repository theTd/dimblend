package dimblend.blocks.power;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dimblend.blocks.power.PowerLevelAccess;
import dimblend.blocks.power.solar.SolarPanelBlockEntity;
import dimblend.blocks.power.solar.SolarPanelEnvironment;
import dimblend.blocks.power.solar.SolarPanelRules;
import dimblend.blocks.power.solar.SolarPanelRules.BufferTick;
import dimblend.blocks.power.solar.SolarPanelRules.PrecipitationKind;
import dimblend.blocks.power.solar.SolarPanelRules.ScheduleMode;
import dimblend.blocks.power.solar.SolarPanelRules.SolarRegion;
import net.minecraft.core.BlockPos;

/**
 * 光伏发电板纯规则自检：时刻表（两种口径）、区域表、遮挡/天气合成、小数累计与同层联排 BFS。
 * 只触碰纯函数与 {@link BlockPos}，不启动 Minecraft。
 */
class SolarPanelRulesTest {

    private static final double EPS = 1.0E-9D;

    // ------------------------------------------------------------------ 常量口径

    @Test
    void ratedConstantsMatchDesign() {
        assertEquals(4.0D, SolarPanelRules.FE_PER_SECOND_AT_100, EPS, "额定 4.0 FE/s");
        assertEquals(0.2D, SolarPanelRules.FE_PER_TICK_AT_100, EPS, "额定 0.2 FE/t");
        assertEquals(100, SolarPanelRules.CAPACITY_PER_PANEL, "每块 100 FE");
        assertEquals(100, SolarPanelRules.PUSH_PER_TICK, "向下推送上限 100 FE/t");
        assertEquals(512, SolarPanelRules.MAX_GROUP_PANELS, "联排 BFS 上限 512");
        assertEquals(24000L, SolarPanelRules.TICKS_PER_DAY);
        assertEquals(ScheduleMode.CLOCK_24H_GLASS_OK, SolarPanelRules.DEFAULT_SCHEDULE, "历史默认口径保留");
        assertEquals(ScheduleMode.STRICT_ANY_BLOCK_BLOCKS, SolarPanelRules.ACTIVE_SCHEDULE_MODE,
                "决策 Q6 锁定：生效口径为严格露天（玻璃等任何非空气方块都遮挡）");
    }

    // ------------------------------------------------------------------ 时刻表

    @Test
    void clockScheduleBoundaries() {
        // 批次 1229 N14：600..2600 → 50%，2601..10000 → 100%，10001..12000 → 50%，其余 0
        for (ScheduleMode mode : List.of(ScheduleMode.CLOCK_24H_GLASS_OK, ScheduleMode.STRICT_ANY_BLOCK_BLOCKS)) {
            assertEquals(0.0D, SolarPanelRules.surfaceFactor(0L, mode), EPS, mode + " @0");
            assertEquals(0.0D, SolarPanelRules.surfaceFactor(599L, mode), EPS, mode + " @599");
            assertEquals(0.5D, SolarPanelRules.surfaceFactor(600L, mode), EPS, mode + " @600");
            assertEquals(0.5D, SolarPanelRules.surfaceFactor(2600L, mode), EPS, mode + " @2600");
            assertEquals(1.0D, SolarPanelRules.surfaceFactor(2601L, mode), EPS, mode + " @2601");
            assertEquals(1.0D, SolarPanelRules.surfaceFactor(6000L, mode), EPS, mode + " @6000");
            assertEquals(1.0D, SolarPanelRules.surfaceFactor(10000L, mode), EPS, mode + " @10000");
            assertEquals(0.5D, SolarPanelRules.surfaceFactor(10001L, mode), EPS, mode + " @10001");
            assertEquals(0.5D, SolarPanelRules.surfaceFactor(12000L, mode), EPS, mode + " @12000");
            assertEquals(0.0D, SolarPanelRules.surfaceFactor(12001L, mode), EPS, mode + " @12001");
            assertEquals(0.0D, SolarPanelRules.surfaceFactor(18000L, mode), EPS, mode + " @18000");
            assertEquals(0.0D, SolarPanelRules.surfaceFactor(23999L, mode), EPS, mode + " @23999");
        }
    }

    @Test
    void fullDaylightScheduleBoundaries() {
        // [0,4000] 50%，[4001,8000] 100%，[8001,12000] 50%，其它 0
        ScheduleMode mode = ScheduleMode.FULL_DAYLIGHT_06_18;
        assertEquals(0.5D, SolarPanelRules.surfaceFactor(0L, mode), EPS);
        assertEquals(0.5D, SolarPanelRules.surfaceFactor(4000L, mode), EPS);
        assertEquals(1.0D, SolarPanelRules.surfaceFactor(4001L, mode), EPS);
        assertEquals(1.0D, SolarPanelRules.surfaceFactor(8000L, mode), EPS);
        assertEquals(0.5D, SolarPanelRules.surfaceFactor(8001L, mode), EPS);
        assertEquals(0.5D, SolarPanelRules.surfaceFactor(12000L, mode), EPS);
        assertEquals(0.0D, SolarPanelRules.surfaceFactor(12001L, mode), EPS);
        assertEquals(0.0D, SolarPanelRules.surfaceFactor(23999L, mode), EPS);
    }

    @Test
    void dayTimeWrapsWithFloorMod() {
        for (ScheduleMode mode : ScheduleMode.values()) {
            assertEquals(SolarPanelRules.surfaceFactor(6000L, mode),
                    SolarPanelRules.surfaceFactor(6000L + 24000L, mode), EPS, "跨日 +24000 同值: " + mode);
            assertEquals(SolarPanelRules.surfaceFactor(23999L, mode),
                    SolarPanelRules.surfaceFactor(-1L, mode), EPS, "负数按 floorMod 折返: " + mode);
            assertEquals(SolarPanelRules.surfaceFactor(1000L, mode),
                    SolarPanelRules.surfaceFactor(-23000L, mode), EPS, "多日负值也折返: " + mode);
        }
    }

    // ------------------------------------------------------------------ 区域

    @Test
    void regionTable() {
        assertEquals(SolarRegion.SURFACE, SolarPanelRules.regionKind("minecraft:overworld", "unknown"));
        assertEquals(SolarRegion.AETHER, SolarPanelRules.regionKind("aether:the_aether", ""));
        assertEquals(SolarRegion.TWILIGHT_STARLIGHT, SolarPanelRules.regionKind("twilightforest:twilight_forest", ""));
        assertEquals(SolarRegion.TWILIGHT_STARLIGHT, SolarPanelRules.regionKind("eternal_starlight:starlight", ""));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("minecraft:the_nether", ""));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("minecraft:the_end", ""));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("voidscape:void", ""));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind(null, "surface"));
    }

    @Test
    void rotatingRegionUsesLaneNotDimensionId() {
        assertEquals(SolarRegion.SURFACE, SolarPanelRules.regionKind("dimblend:rotating", "surface"));
        assertEquals(SolarRegion.AETHER, SolarPanelRules.regionKind("dimblend:rotating", "aether"));
        assertEquals(SolarRegion.TWILIGHT_STARLIGHT, SolarPanelRules.regionKind("dimblend:rotating", "twilight"));
        assertEquals(SolarRegion.TWILIGHT_STARLIGHT, SolarPanelRules.regionKind("dimblend:rotating", "starlight"));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", "nether"));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", "end"));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", "voidscape"));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", "unknown"));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", ""));
        assertEquals(SolarRegion.OTHER, SolarPanelRules.regionKind("dimblend:rotating", null));
    }

    @Test
    void regionFactors() {
        assertEquals(1.0D, SolarPanelRules.regionFactor(SolarRegion.SURFACE, 6000L, SolarPanelRules.DEFAULT_SCHEDULE), EPS);
        assertEquals(0.0D, SolarPanelRules.regionFactor(SolarRegion.SURFACE, 15000L, SolarPanelRules.DEFAULT_SCHEDULE), EPS);
        assertEquals(1.5D, SolarPanelRules.regionFactor(SolarRegion.AETHER, 15000L, SolarPanelRules.DEFAULT_SCHEDULE), EPS,
                "天域 150% 全天有效");
        assertEquals(0.25D, SolarPanelRules.regionFactor(SolarRegion.TWILIGHT_STARLIGHT, 15000L,
                SolarPanelRules.DEFAULT_SCHEDULE), EPS, "暮色/星光 25% 全天有效");
        assertEquals(0.0D, SolarPanelRules.regionFactor(SolarRegion.OTHER, 6000L, SolarPanelRules.DEFAULT_SCHEDULE), EPS);
        assertEquals(0.0D, SolarPanelRules.regionFactor(null, 6000L, SolarPanelRules.DEFAULT_SCHEDULE), EPS);
    }

    // ------------------------------------------------------------------ 合成 / 天气 / 速率

    @Test
    void combineHandlesOcclusionAndRain() {
        assertEquals(0.0D, SolarPanelRules.combine(false, 1.0D, false), EPS, "遮挡直接 0");
        assertEquals(0.0D, SolarPanelRules.combine(false, 1.5D, false), EPS, "遮挡无论倍率多高都 0");
        assertEquals(0.0D, SolarPanelRules.combine(true, 0.0D, false), EPS);
        assertEquals(1.0D, SolarPanelRules.combine(true, 1.0D, false), EPS);
        assertEquals(0.5D, SolarPanelRules.combine(true, 1.0D, true), EPS, "雨 ×50%");
        assertEquals(0.75D, SolarPanelRules.combine(true, 1.5D, true), EPS, "天域雨天 75%");
        assertEquals(0.125D, SolarPanelRules.combine(true, 0.25D, true), EPS, "暮色雨天 12.5%");
    }

    @Test
    void regionWeatherDampeningIgnoresLocalBiomeAndIsolatesNonSurfaceRotatingLanes() {
        // 批次 1230：按区域整体天气降功率（沙漠/恶地阴天同样 ×50%），旋转维度非地表带不受地表雨天连坐
        assertFalse(SolarPanelRules.isRegionWeatherDampening("minecraft:overworld", "", false));
        assertTrue(SolarPanelRules.isRegionWeatherDampening("minecraft:overworld", "", true));
        assertTrue(SolarPanelRules.isRegionWeatherDampening("aether:the_aether", "", true));
        assertTrue(SolarPanelRules.isRegionWeatherDampening("twilightforest:twilight_forest", "", true));
        assertTrue(SolarPanelRules.isRegionWeatherDampening("eternal_starlight:starlight", "", true));

        assertTrue(SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "surface", true),
                "旋转维度地表带整体雨天（含沙漠阴天）降功率 ×50%");
        assertFalse(SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "surface", false));
        assertFalse(SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "aether", true),
                "旋转维度天域带不受地表全局雨天连坐");
        assertFalse(SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "twilight", true),
                "旋转维度暮色带不受地表全局雨天连坐");
        assertFalse(SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "starlight", true),
                "旋转维度星光带不受地表全局雨天连坐");

        // 沙漠阴天（无局部降水，但区域整体下雨）同样产出 2.0 FE/s
        assertEquals(2.0D, SolarPanelRules.perSecondRate(SolarPanelRules.effectiveFactor(
                SolarRegion.SURFACE, 6000L, SolarPanelRules.ACTIVE_SCHEDULE_MODE, true,
                SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "surface", true))), EPS);
        assertEquals(6.0D, SolarPanelRules.perSecondRate(SolarPanelRules.effectiveFactor(
                SolarRegion.AETHER, 6000L, SolarPanelRules.ACTIVE_SCHEDULE_MODE, true,
                SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "aether", true))), EPS);
        assertEquals(0.0D, SolarPanelRules.perSecondRate(SolarPanelRules.effectiveFactor(
                SolarRegion.SURFACE, 6000L, SolarPanelRules.ACTIVE_SCHEDULE_MODE, false,
                SolarPanelRules.isRegionWeatherDampening("dimblend:rotating", "surface", true))), EPS);

        // 保留旧辅助方法单测覆盖
        assertFalse(SolarPanelRules.isWeatherDampening(false, PrecipitationKind.RAIN));
        assertFalse(SolarPanelRules.isWeatherDampening(true, PrecipitationKind.NONE));
        assertTrue(SolarPanelRules.isWeatherDampening(true, PrecipitationKind.RAIN));
        assertTrue(SolarPanelRules.isWeatherDampening(true, PrecipitationKind.SNOW));
    }

    @Test
    void solarPanelBlockEntityOverridesGetUpdatePacket() throws NoSuchMethodException {
        // B2 回归：覆写 getUpdatePacket() 才会在 sendBlockUpdated 时向客户端广播实时护目镜快照
        var method = SolarPanelBlockEntity.class.getDeclaredMethod("getUpdatePacket");
        assertEquals(SolarPanelBlockEntity.class, method.getDeclaringClass());
    }

    @Test
    void solarPanelWeatherUsesRegionWideCheckWithoutBiomeLookup() throws Exception {
        // 批次 1230：按区域整体天气降功率，SolarPanelEnvironment 走 isRegionWeatherDampening 且绝不调用 getBiome
        var biomeNow = PowerLevelAccess.class.getDeclaredMethod(
                "biomeNow", net.minecraft.world.level.Level.class, BlockPos.class);
        assertEquals(net.minecraft.world.level.biome.Biome.class, biomeNow.getReturnType());
        try (var in = SolarPanelEnvironment.class.getClassLoader()
                .getResourceAsStream("dimblend/blocks/power/solar/SolarPanelEnvironment.class")) {
            assertTrue(in != null, "SolarPanelEnvironment.class must exist");
            var cn = new org.objectweb.asm.tree.ClassNode();
            new org.objectweb.asm.ClassReader(in).accept(cn, org.objectweb.asm.ClassReader.SKIP_DEBUG);
            boolean callsRegionWeather = false;
            boolean callsBlockingGetBiome = false;
            for (var m : cn.methods) {
                for (var insn : m.instructions) {
                    if (insn instanceof org.objectweb.asm.tree.MethodInsnNode mi) {
                        if ("dimblend/blocks/power/solar/SolarPanelRules".equals(mi.owner)
                                && "isRegionWeatherDampening".equals(mi.name)) {
                            callsRegionWeather = true;
                        }
                        if ("getBiome".equals(mi.name) || "biomeNow".equals(mi.name)) {
                            callsBlockingGetBiome = true;
                        }
                    }
                }
            }
            assertTrue(callsRegionWeather, "SolarPanelEnvironment 必须调用 SolarPanelRules#isRegionWeatherDampening");
            assertFalse(callsBlockingGetBiome, "SolarPanelEnvironment 不得按本地群系查降水或调用 getBiome/biomeNow");
        }
    }

    @Test
    void effectiveFactorCombinesEverything() {
        assertEquals(1.0D, SolarPanelRules.effectiveFactor(SolarRegion.SURFACE, 6000L,
                SolarPanelRules.DEFAULT_SCHEDULE, true, false), EPS);
        assertEquals(0.5D, SolarPanelRules.effectiveFactor(SolarRegion.SURFACE, 6000L,
                SolarPanelRules.DEFAULT_SCHEDULE, true, true), EPS);
        assertEquals(0.0D, SolarPanelRules.effectiveFactor(SolarRegion.SURFACE, 6000L,
                SolarPanelRules.DEFAULT_SCHEDULE, false, false), EPS);
        assertEquals(1.5D, SolarPanelRules.effectiveFactor(SolarRegion.AETHER, 0L,
                ScheduleMode.FULL_DAYLIGHT_06_18, true, false), EPS);
    }

    @Test
    void perSecondRateScalesRatedOutput() {
        assertEquals(4.0D, SolarPanelRules.perSecondRate(1.0D), EPS);
        assertEquals(2.0D, SolarPanelRules.perSecondRate(0.5D), EPS);
        assertEquals(6.0D, SolarPanelRules.perSecondRate(1.5D), EPS);
        assertEquals(1.0D, SolarPanelRules.perSecondRate(0.25D), EPS);
        assertEquals(0.5D, SolarPanelRules.perSecondRate(0.125D), EPS);
        assertEquals(0.0D, SolarPanelRules.perSecondRate(0.0D), EPS);
        assertEquals(0.0D, SolarPanelRules.perSecondRate(-1.0D), EPS);
        assertEquals(0.0D, SolarPanelRules.perSecondRate(Double.NaN), EPS);
        assertEquals(0.0D, SolarPanelRules.perSecondRate(Double.POSITIVE_INFINITY), EPS);
    }

    // ------------------------------------------------------------------ 小数累计

    @Test
    void bufferProducesExactIntegerFeWithoutTruncationLoss() {
        // 100%：每 5 tick 正好 1 FE
        double buffer = 0.0D;
        int total = 0;
        for (int tick = 0; tick < 5; tick++) {
            BufferTick result = SolarPanelRules.advance(buffer, 1.0D);
            buffer = result.buffer();
            total += result.generatedFe();
        }
        assertEquals(1, total, "100% 下 5 tick 应正好产出 1 FE（浮点 0.9999999 也要进位）");
        assertEquals(0.0D, buffer, 1.0E-6D, "5 tick 后小数缓冲应基本归零");

        // 50%：每 10 tick 正好 1 FE
        buffer = 0.0D;
        total = 0;
        for (int tick = 0; tick < 10; tick++) {
            BufferTick result = SolarPanelRules.advance(buffer, 0.5D);
            buffer = result.buffer();
            total += result.generatedFe();
        }
        assertEquals(1, total, "50% 下 10 tick 应正好产出 1 FE");

        // 25%：每 20 tick 正好 1 FE
        buffer = 0.0D;
        total = 0;
        for (int tick = 0; tick < 20; tick++) {
            BufferTick result = SolarPanelRules.advance(buffer, 0.25D);
            buffer = result.buffer();
            total += result.generatedFe();
        }
        assertEquals(1, total, "25% 下 20 tick 应正好产出 1 FE");

        // 150%：每 10 tick 正好 3 FE
        buffer = 0.0D;
        total = 0;
        for (int tick = 0; tick < 10; tick++) {
            BufferTick result = SolarPanelRules.advance(buffer, 1.5D);
            buffer = result.buffer();
            total += result.generatedFe();
        }
        assertEquals(3, total, "150% 下 10 tick 应正好产出 3 FE");
    }

    @Test
    void bufferZeroFactorKeepsBufferAndGeneratesNothing() {
        BufferTick result = SolarPanelRules.advance(0.75D, 0.0D);
        assertEquals(0, result.generatedFe());
        assertEquals(0.75D, result.buffer(), EPS, "停发时小数缓冲原样保留");

        BufferTick negative = SolarPanelRules.advance(-3.0D, 1.0D);
        assertEquals(0, negative.generatedFe(), "非法负数缓冲按 0 起算，单 tick 不产 FE");
        assertEquals(0.2D, negative.buffer(), EPS);
    }

    // ------------------------------------------------------------------ 联排 BFS

    @Test
    void collectConnectedOnlyFollowsSameLayerFourNeighbors() {
        // 同 Y 的 L 形 4 块：origin + 东 + 东东 + 东东北
        Set<BlockPos> panels = new HashSet<>(List.of(
                new BlockPos(0, 64, 0),
                new BlockPos(1, 64, 0),
                new BlockPos(2, 64, 0),
                new BlockPos(2, 64, 1),
                // 干扰项：上方一层、隔一格的斜角（(4,64,1) 与 (2,64,1) 中间隔着 (3,64,1) 非面板）
                new BlockPos(0, 65, 0),
                new BlockPos(4, 64, 1)));
        List<BlockPos> group = SolarPanelRules.collectConnected(new BlockPos(0, 64, 0), 512, panels::contains);
        assertEquals(4, group.size(), "只收同 Y 四邻连通域，不含上层与不相邻块");
        assertEquals(new BlockPos(0, 64, 0), group.get(0), "起点必须排在首位");
        assertTrue(group.containsAll(List.of(new BlockPos(1, 64, 0), new BlockPos(2, 64, 0), new BlockPos(2, 64, 1))));
        assertFalse(group.contains(new BlockPos(0, 65, 0)));
        assertFalse(group.contains(new BlockPos(4, 64, 1)));
    }

    @Test
    void collectConnectedRespectsMaxPanelsAndInvalidOrigin() {
        Set<BlockPos> line = new HashSet<>();
        for (int x = 0; x < 20; x++) {
            line.add(new BlockPos(x, 64, 0));
        }
        List<BlockPos> capped = SolarPanelRules.collectConnected(new BlockPos(0, 64, 0), 5, line::contains);
        assertEquals(5, capped.size(), "maxPanels 封顶");
        assertEquals(5, new HashSet<>(capped).size(), "结果不能有重复");

        assertEquals(0, SolarPanelRules.collectConnected(new BlockPos(100, 64, 0), 512, line::contains).size(),
                "原点不是面板 → 空表");
        assertEquals(0, SolarPanelRules.collectConnected(new BlockPos(0, 64, 0), 0, line::contains).size(), "maxPanels<=0 → 空表");
        assertEquals(1, SolarPanelRules.collectConnected(new BlockPos(0, 64, 0), 1, line::contains).size(), "maxPanels=1 只剩原点");
    }
}