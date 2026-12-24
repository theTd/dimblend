package dimblend.experience.compat.copyfox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import net.minecraft.SharedConstants;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 需求 5（CopyFox 切边棱柱 / 居中切边棱柱扳手拆除修复）的纯逻辑单测。
 *
 * <p>钉死两件事：① 清空判据必须是「任意一边归零即清空」（旧实现要两边同时归零，
 * 单边归零会写入退化空形状状态）；② 旧存档退化态兜底薄片的几何：6 个朝向 × 厚度 1/4/8 ×
 * 普通/居中 共 36 组，全部非空、坐标落在 [0,1]、沿朝向轴的厚度恰为 {@code thickness * 2 / 16}，
 * 居中版对称于 0.5。</p>
 */
class CopyfoxPrismRulesTest {

    private static final double EPS = 1e-9;

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    // ---------------------------------------------------------------- isProfileCleared

    @Test
    void profileIsClearedWhenEitherPointReachesZero() {
        assertTrue(CopyfoxPrismRules.isProfileCleared(0, 0), "(0,0) 两面都归零");
        assertTrue(CopyfoxPrismRules.isProfileCleared(0, 1), "(0,1) 只有 U 归零也必须算清空");
        assertTrue(CopyfoxPrismRules.isProfileCleared(1, 0), "(1,0) 只有 V 归零也必须算清空");
        assertTrue(CopyfoxPrismRules.isProfileCleared(0, 8), "(0,8) U 归零");
        assertTrue(CopyfoxPrismRules.isProfileCleared(8, 0), "(8,0) V 归零");
        assertFalse(CopyfoxPrismRules.isProfileCleared(1, 1), "(1,1) 两边都还有轮廓");
        assertFalse(CopyfoxPrismRules.isProfileCleared(4, 4), "(4,4) 两边都还有轮廓");
        assertFalse(CopyfoxPrismRules.isProfileCleared(8, 8), "(8,8) 满轮廓");
    }

    @Test
    void profileIsNeverClearedWhileBothSidesStayPositive() {
        for (int u = 1; u <= 8; u++) {
            for (int v = 1; v <= 8; v++) {
                assertFalse(CopyfoxPrismRules.isProfileCleared(u, v), "u=" + u + ", v=" + v);
            }
        }
        for (int other = 0; other <= 8; other++) {
            assertTrue(CopyfoxPrismRules.isProfileCleared(0, other), "u=0, v=" + other);
            assertTrue(CopyfoxPrismRules.isProfileCleared(other, 0), "u=" + other + ", v=0");
        }
    }

    // ---------------------------------------------------------------- fallbackThinSheetShape

    static Stream<Arguments> sheetCases() {
        List<Arguments> cases = new ArrayList<>();
        for (Direction face : Direction.values()) {
            for (int thickness : new int[] {1, 4, 8}) {
                for (boolean centered : new boolean[] {false, true}) {
                    cases.add(Arguments.of(face, thickness, centered));
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest(name = "face={0}, thickness={1}, centered={2}")
    @MethodSource("sheetCases")
    void fallbackThinSheetIsNonEmptyInsideBlockAndHasExactThickness(
            Direction face, int thickness, boolean centered) {
        VoxelShape shape = CopyfoxPrismRules.fallbackThinSheetShape(face, thickness, centered);
        assertNotNull(shape);
        assertFalse(shape.isEmpty(), "兜底薄片不能是空形状，否则玩家依旧选不中");

        AABB bounds = shape.bounds();
        assertTrue(bounds.minX >= 0.0 && bounds.minX <= 1.0, "minX 越界: " + bounds);
        assertTrue(bounds.minY >= 0.0 && bounds.minY <= 1.0, "minY 越界: " + bounds);
        assertTrue(bounds.minZ >= 0.0 && bounds.minZ <= 1.0, "minZ 越界: " + bounds);
        assertTrue(bounds.maxX >= 0.0 && bounds.maxX <= 1.0, "maxX 越界: " + bounds);
        assertTrue(bounds.maxY >= 0.0 && bounds.maxY <= 1.0, "maxY 越界: " + bounds);
        assertTrue(bounds.maxZ >= 0.0 && bounds.maxZ <= 1.0, "maxZ 越界: " + bounds);

        double expectedBand = thickness * 2.0 / 16.0;
        Direction.Axis axis = face.getAxis();
        double min = axisValue(bounds, axis, true);
        double max = axisValue(bounds, axis, false);
        assertEquals(expectedBand, max - min, EPS, "沿 FACE 轴的厚度必须恰为 thickness*2/16");

        // 垂直于 FACE 轴的两个方向必须是满 16×16 整面。
        for (Direction.Axis other : Direction.Axis.values()) {
            if (other == axis) {
                continue;
            }
            assertEquals(0.0, axisValue(bounds, other, true), EPS, "非厚度轴应贴 0 起: " + other);
            assertEquals(1.0, axisValue(bounds, other, false), EPS, "非厚度轴应满 1: " + other);
        }

        if (centered) {
            assertEquals(0.5 - expectedBand / 2.0, min, EPS, "居中版下界应为 0.5 - thickness/16");
            assertEquals(0.5 + expectedBand / 2.0, max, EPS, "居中版上界应为 0.5 + thickness/16");
            assertEquals(0.5, (min + max) / 2.0, EPS, "居中版必须对称于 0.5");
            assertEquals(1.0, min + max, EPS, "居中版 min + max 必须为 1.0");
        } else if (face.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            assertEquals(0.0, min, EPS, "正朝向（UP/SOUTH/EAST）贴 0 起");
            assertEquals(expectedBand, max, EPS, "正朝向薄片上界应为 h");
        } else {
            assertEquals(1.0 - expectedBand, min, EPS, "负朝向（DOWN/NORTH/WEST）贴 1 起");
            assertEquals(1.0, max, EPS, "负朝向薄片下界应为 1 - h");
        }
    }

    @Test
    void nonCenteredThinSheetStartsAtBaseOppositeFace() {
        // assertSheet 形参顺序：(shape, minX, maxX, minY, maxY, minZ, maxZ)；thickness=1 → 2 像素 = 0.125
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 1, false),
                0.0, 1.0, 0.0, 0.125, 0.0, 1.0);
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.DOWN, 1, false),
                0.0, 1.0, 0.875, 1.0, 0.0, 1.0);
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.NORTH, 1, false),
                0.0, 1.0, 0.0, 1.0, 0.875, 1.0);
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.SOUTH, 1, false),
                0.0, 1.0, 0.0, 1.0, 0.0, 0.125);
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.WEST, 1, false),
                0.875, 1.0, 0.0, 1.0, 0.0, 1.0);
        assertSheet(CopyfoxPrismRules.fallbackThinSheetShape(Direction.EAST, 1, false),
                0.0, 0.125, 0.0, 1.0, 0.0, 1.0);
    }

    @Test
    void centeredThinSheetIsCenteredOnFaceAxisForEveryThickness() {
        for (int thickness = 1; thickness <= 8; thickness++) {
            double expected = thickness * 2.0 / 16.0;
            for (Direction face : Direction.values()) {
                AABB bounds = CopyfoxPrismRules.fallbackThinSheetShape(face, thickness, true).bounds();
                Direction.Axis axis = face.getAxis();
                double min = axisValue(bounds, axis, true);
                double max = axisValue(bounds, axis, false);
                assertEquals(0.5 - thickness / 16.0, min, EPS, "thickness=" + thickness + " face=" + face);
                assertEquals(0.5 + thickness / 16.0, max, EPS, "thickness=" + thickness + " face=" + face);
                assertEquals(expected, max - min, EPS);
            }
        }
    }

    @Test
    void thicknessOutsideRangeIsClamped() {
        assertEquals(
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 1, false).bounds(),
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 0, false).bounds());
        assertEquals(
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, -3, true).bounds(),
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 1, true).bounds());
        assertEquals(
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 8, false).bounds(),
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 99, false).bounds());
        assertEquals(
                CopyfoxPrismRules.fallbackThinSheetShape(Direction.UP, 1, false).bounds(),
                CopyfoxPrismRules.fallbackThinSheetShape(null, 1, false).bounds());
    }

    // ---------------------------------------------------------------- BlockState 读取（零依赖）

    @Test
    void missingPropertiesFallBackToSafeDefaults() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        assertFalse(CopyfoxPrismRules.isProfileCleared(stairs), "普通方块缺属性时绝不能误判为已清空");
        assertEquals(1, CopyfoxPrismRules.readThickness(stairs));
        assertEquals(Direction.UP, CopyfoxPrismRules.readFace(stairs));
        assertFalse(CopyfoxPrismRules.isProfileCleared((BlockState) null));
        assertEquals(Direction.UP, CopyfoxPrismRules.readFace(null));
        assertEquals(1, CopyfoxPrismRules.readThickness(null));
    }

    @Test
    void propertyLookupMatchesByNameAndCaseInsensitively() {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        Direction facing = stairs.getValue(BlockStateProperties.HORIZONTAL_FACING);

        // 精确名命中
        assertEquals(facing, CopyfoxPrismRules.readDirectionProperty(
                stairs, "facing", "NO_SUCH_FIELD", null));
        // 大小写不敏感兜底（属性名全大写也能命中）
        assertEquals(facing, CopyfoxPrismRules.readDirectionProperty(
                stairs, "FACING", "NO_SUCH_FIELD", null));
        // 静态字段兜底名指向真实的原版字段（FACING）时，属性名完全对不上也能命中
        assertSame(StairBlock.FACING, CopyfoxPrismRules.resolveProperty(stairs, "face", "FACING"));
        // 数字属性读取：水的 level（LiquidBlock.LEVEL，0..15）
        BlockState water = Blocks.WATER.defaultBlockState();
        int expectedLevel = water.getValue(LiquidBlock.LEVEL);
        assertEquals(expectedLevel, CopyfoxPrismRules.readIntProperty(water, "level", "LEVEL", -1));
        // 全不命中回退 fallback
        assertEquals(7, CopyfoxPrismRules.readIntProperty(stairs, "thickness", "THICKNESS", 7));
        assertNull(CopyfoxPrismRules.resolveProperty(stairs, "u_point", "U_POINT"));
    }

    @Test
    void staticFieldFallbackFindsPublicStaticPropertyAndCachesIt() {
        // 不能真的 new 一个 Block 子类（Bootstrap 后注册表已冻结），直接按类查字段：
        // 反射兜底只看 Class 上的 public static Property 字段，不依赖实例。
        assertSame(FakePrismBlock.THICKNESS, CopyfoxPrismRules.lookupStaticProperty(FakePrismBlock.class, "THICKNESS"));
        // 第二次走缓存，仍返回同一 Property 实例
        assertSame(FakePrismBlock.THICKNESS, CopyfoxPrismRules.lookupStaticProperty(FakePrismBlock.class, "THICKNESS"));
        assertNull(CopyfoxPrismRules.lookupStaticProperty(FakePrismBlock.class, "MISSING_FIELD"));
        assertNull(CopyfoxPrismRules.lookupStaticProperty((Class<?>) null, "THICKNESS"));
        assertNull(CopyfoxPrismRules.lookupStaticProperty(StairBlock.class, "FACE"));
    }

    // ---------------------------------------------------------------- helpers

    private static double axisValue(AABB bounds, Direction.Axis axis, boolean min) {
        return switch (axis) {
            case X -> min ? bounds.minX : bounds.maxX;
            case Y -> min ? bounds.minY : bounds.maxY;
            case Z -> min ? bounds.minZ : bounds.maxZ;
        };
    }

    private static void assertSheet(VoxelShape shape, double minX, double maxX, double minY, double maxY,
            double minZ, double maxZ) {
        AABB bounds = shape.bounds();
        assertEquals(minX, bounds.minX, EPS, "minX " + bounds);
        assertEquals(maxX, bounds.maxX, EPS, "maxX " + bounds);
        assertEquals(minY, bounds.minY, EPS, "minY " + bounds);
        assertEquals(maxY, bounds.maxY, EPS, "maxY " + bounds);
        assertEquals(minZ, bounds.minZ, EPS, "minZ " + bounds);
        assertEquals(maxZ, bounds.maxZ, EPS, "maxZ " + bounds);
    }

    /**
     * 仅用于验证静态字段反射兜底的测试夹具：模拟目标方块类把自己的 {@code THICKNESS}
     * 声明成 {@code public static final Property} 字段（真实目标类不在编译类路径上）。
     */
    private static final class FakePrismBlock extends Block {

        static final IntegerProperty THICKNESS = IntegerProperty.create("t", 1, 8);

        FakePrismBlock(BlockBehaviour.Properties properties) {
            super(properties);
        }
    }
}