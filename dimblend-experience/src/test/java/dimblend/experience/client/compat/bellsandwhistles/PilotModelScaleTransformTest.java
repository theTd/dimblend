package dimblend.experience.client.compat.bellsandwhistles;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.junit.jupiter.api.Test;

/**
 * 18 个排障器视觉 125% 的几何口径（纯数学，无 Minecraft 启动、无 GL）：
 * 4 个水平朝向的基准点、顶点缩放后的确切坐标、其它顶点数据与 quad 元数据原样保留、
 * 输入数组不被就地改写、二次烘焙不重复包装。
 */
class PilotModelScaleTransformTest {
    /** {@code DefaultVertexFormats.BLOCK} / {@code IQuadTransformer.STRIDE}。 */
    private static final int STRIDE = 8;
    private static final float EPS = 1.0e-6f;

    /** 视觉顶面（px）：18 个模型无一例外的最高点。 */
    private static final float TOP_Y_PX = 15.5f;
    /** 视觉底面（px）：fact pack §2.3 的 y 最小值。 */
    private static final float VISUAL_BOTTOM_Y_PX = -12.508f;
    /** 缩放后底面（px）：再往轨道方向 7.002 px ≈ 0.438 格。 */
    private static final float SCALED_BOTTOM_Y_PX = -19.51f;

    @Test
    void eighteenPilotPathsAreListedOnceEach() {
        List<String> paths = PilotModelScaleTransform.pilotPaths();
        assertEquals(18, paths.size(), "排障器应当正好 18 个方块");
        assertEquals(18, new HashSet<>(paths).size(), "路径清单里有重复项: " + paths);
        assertEquals(List.of(
                "metal_pilot",
                "andesite_pilot",
                "brass_pilot",
                "copper_pilot",
                "polished_andesite_pilot",
                "polished_asurine_pilot",
                "polished_calcite_pilot",
                "polished_crimsite_pilot",
                "polished_deepslate_pilot",
                "polished_diorite_pilot",
                "polished_dripstone_pilot",
                "polished_granite_pilot",
                "polished_limestone_pilot",
                "polished_ochrum_pilot",
                "polished_scorchia_pilot",
                "polished_scoria_pilot",
                "polished_tuff_pilot",
                "polished_veridium_pilot"), paths);
        assertEquals("bellsandwhistles", PilotModelScaleTransform.MODID);
        assertEquals(1.25f, PilotModelScaleTransform.SCALE, EPS, "三轴线性系数必须是 1.25");
        assertEquals(TOP_Y_PX / 16.0f, PilotModelScaleTransform.PIVOT_Y, EPS);
    }

    @Test
    void pivotSitsOnBackFaceTopEdgeMidpointForAllFourFacings() {
        assertPivot(Direction.NORTH, 0.5f, 1.0f);
        assertPivot(Direction.EAST, 0.0f, 0.5f);
        assertPivot(Direction.SOUTH, 0.5f, 0.0f);
        assertPivot(Direction.WEST, 1.0f, 0.5f);
    }

    @Test
    void northPlacementPinsTopAndBackWhileBottomDropsTowardRails() {
        BakedQuad original = syntheticQuad(Direction.NORTH, -1, true, false);
        int[] untouched = original.getVertices().clone();

        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(Direction.NORTH);
        BakedQuad scaled = PilotModelScaleTransform.scaleQuad(
                original, pivot, PilotModelScaleTransform.SCALE);

        float[] xs = new float[4];
        float[] ys = new float[4];
        float[] zs = new float[4];
        for (int vertex = 0; vertex < 4; vertex++) {
            xs[vertex] = position(scaled, vertex, 0);
            ys[vertex] = position(scaled, vertex, 1);
            zs[vertex] = position(scaled, vertex, 2);
        }

        // 顶面（0/1 号顶点）钉死在 15.5 px：贴车的那条边缩放后仍贴住模型顶面。
        assertEquals(TOP_Y_PX / 16.0f, ys[0], EPS, "顶面顶点 y 必须一动不动");
        assertEquals(TOP_Y_PX / 16.0f, ys[1], EPS, "顶面顶点 y 必须一动不动");
        // 底面（2/3 号顶点）从 -12.508 px 再往下 7.002 px，到 -19.51 px（近轨道 0.44 格）。
        assertEquals(SCALED_BOTTOM_Y_PX / 16.0f, ys[2], EPS, "底面应下移到 -19.51 px");
        assertEquals(SCALED_BOTTOM_Y_PX / 16.0f, ys[3], EPS, "底面应下移到 -19.51 px");

        // 背面（z = 1.0）钉死：不会往车头方向多长出去。
        for (int vertex = 0; vertex < 4; vertex++) {
            assertEquals(1.0f, zs[vertex], EPS, "背面 z 必须一动不动");
        }

        // x 绕 0.5 对称张开 1.25 倍：0.0 -> -0.125，1.0 -> 1.125，且仍对称于 0.5。
        assertEquals(-0.125f, xs[0], EPS, "x=0 顶点应外扩到 -0.125");
        assertEquals(1.125f, xs[1], EPS, "x=1 顶点应外扩到 1.125");
        assertEquals(0.5f, (xs[0] + xs[1]) / 2.0f, EPS, "x 方向必须仍对称于 0.5");
        assertEquals(0.5f, (xs[2] + xs[3]) / 2.0f, EPS, "x 方向必须仍对称于 0.5");

        // 非坐标内容一个都没动：颜色 / UV0 / 光照 / 法线逐 int 相等。
        for (int vertex = 0; vertex < 4; vertex++) {
            int base = vertex * STRIDE;
            for (int offset = 3; offset < STRIDE; offset++) {
                assertEquals(untouched[base + offset], scaled.getVertices()[base + offset],
                        "顶点 " + vertex + " 的第 " + offset + " 个 int 被写坏了");
            }
        }

        // quad 元数据原样带过。
        assertEquals(-1, scaled.getTintIndex());
        assertEquals(Direction.NORTH, scaled.getDirection());
        assertTrue(scaled.isShade());
        assertFalse(scaled.hasAmbientOcclusion());
        assertSame(original.getSprite(), scaled.getSprite());

        // 输入数组绝不被就地改写（同一份 quad 可能被别的包装/别的状态共用）。
        assertArrayEquals(untouched, original.getVertices(), "原始顶点数组被就地改写了");
        assertNotSame(untouched, scaled.getVertices(), "缩放结果必须是新数组");
    }

    @Test
    void otherFacingsKeepTheirOwnBackPlane() {
        // 南向：背面在 z = 0，缩放后仍为 0。
        BakedQuad south = pointQuad(Direction.SOUTH, 0.0f, TOP_Y_PX / 16.0f, 0.0f);
        BakedQuad scaledSouth = PilotModelScaleTransform.scaleQuad(
                south, PilotModelScaleTransform.pivotFor(Direction.SOUTH), PilotModelScaleTransform.SCALE);
        assertEquals(0.0f, position(scaledSouth, 0, 2), EPS, "south 的背面 z=0 必须钉住");
        assertEquals(TOP_Y_PX / 16.0f, position(scaledSouth, 0, 1), EPS, "south 的顶面 y 必须钉住");

        // 东向：背面在 x = 0，缩放后仍为 0；z 中线 0.5 不动。
        BakedQuad east = pointQuad(Direction.EAST, 0.0f, TOP_Y_PX / 16.0f, 0.5f);
        BakedQuad scaledEast = PilotModelScaleTransform.scaleQuad(
                east, PilotModelScaleTransform.pivotFor(Direction.EAST), PilotModelScaleTransform.SCALE);
        assertEquals(0.0f, position(scaledEast, 0, 0), EPS, "east 的背面 x=0 必须钉住");
        assertEquals(0.5f, position(scaledEast, 0, 2), EPS, "east 的 z 中线不动");

        // 西向：背面在 x = 1。
        BakedQuad west = pointQuad(Direction.WEST, 1.0f, TOP_Y_PX / 16.0f, 0.5f);
        BakedQuad scaledWest = PilotModelScaleTransform.scaleQuad(
                west, PilotModelScaleTransform.pivotFor(Direction.WEST), PilotModelScaleTransform.SCALE);
        assertEquals(1.0f, position(scaledWest, 0, 0), EPS, "west 的背面 x=1 必须钉住");
        assertEquals(0.5f, position(scaledWest, 0, 2), EPS, "west 的 z 中线不动");
    }

    @Test
    void visualShiftMovesEveryVertexOutwardByFourPixelsForAllFacings() {
        assertEquals(0.25f, PilotModelScaleTransform.OUTWARD_OFFSET, EPS, "4px = 4/16 = 0.25 格");
        assertEquals(4.0f, PilotModelScaleTransform.OUTWARD_OFFSET * 16.0f, EPS, "以像素计必须正好 4");

        for (Direction facing : List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST)) {
            BakedQuad original = syntheticQuad(facing, 0, true, false);
            int[] untouched = original.getVertices().clone();
            PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(facing);
            BakedQuad scaled = PilotModelScaleTransform.scaleQuad(original, pivot, PilotModelScaleTransform.SCALE);
            BakedQuad shifted = PilotModelScaleTransform.transformQuad(
                    original, pivot, PilotModelScaleTransform.SCALE, facing);

            for (int vertex = 0; vertex < 4; vertex++) {
                assertEquals(position(scaled, vertex, 0) + facing.getStepX() * 0.25f,
                        position(shifted, vertex, 0), EPS,
                        facing + " 的顶点 " + vertex + " 必须按 stepX 外移 0.25 格");
                assertEquals(position(scaled, vertex, 1), position(shifted, vertex, 1), EPS,
                        facing + " 只做水平外移，y 不得变化");
                assertEquals(position(scaled, vertex, 2) + facing.getStepZ() * 0.25f,
                        position(shifted, vertex, 2), EPS,
                        facing + " 的顶点 " + vertex + " 必须按 stepZ 外移 0.25 格");
                int base = vertex * STRIDE;
                for (int offset = 3; offset < STRIDE; offset++) {
                    assertEquals(untouched[base + offset], shifted.getVertices()[base + offset],
                            "外移不得碰顶点 " + vertex + " 的第 " + offset + " 个 int");
                }
            }
            assertArrayEquals(untouched, original.getVertices(), "输入数组不得被就地改写");
            assertNotSame(untouched, shifted.getVertices());
        }
    }

    @Test
    void transformQuadsKeepsTheListImmutableAndShiftsEveryQuad() {
        BakedQuad quad = syntheticQuad(Direction.WEST, 2, false, true);
        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(Direction.WEST);

        List<BakedQuad> shifted = PilotModelScaleTransform.transformQuads(
                List.of(quad), pivot, PilotModelScaleTransform.SCALE, Direction.WEST);

        assertEquals(1, shifted.size());
        assertNotSame(quad, shifted.get(0));
        assertEquals(position(PilotModelScaleTransform.scaleQuad(quad, pivot, PilotModelScaleTransform.SCALE), 0, 0)
                        - 0.25f, position(shifted.get(0), 0, 0), EPS);
        assertThrows(UnsupportedOperationException.class, () -> shifted.add(quad));
        assertSame(List.of(), PilotModelScaleTransform.transformQuads(
                List.of(), pivot, PilotModelScaleTransform.SCALE, Direction.WEST));
    }

    @Test
    void scaledListsAreImmutableAndDegenerateCasesShortCircuit() {
        BakedQuad quad = syntheticQuad(Direction.NORTH, 3, false, true);
        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(Direction.NORTH);

        List<BakedQuad> scaled = PilotModelScaleTransform.scaleQuads(List.of(quad), pivot,
                PilotModelScaleTransform.SCALE);
        assertEquals(1, scaled.size());
        assertNotSame(quad, scaled.get(0));
        assertThrows(UnsupportedOperationException.class, () -> scaled.add(quad),
                "渲染侧拿到的不该是可被就地排序的 ArrayList");

        assertSame(List.of(), PilotModelScaleTransform.scaleQuads(List.of(), pivot,
                PilotModelScaleTransform.SCALE));
        List<BakedQuad> untouched = List.of(quad);
        assertSame(untouched, PilotModelScaleTransform.scaleQuads(untouched, pivot, 1.0f),
                "系数 1.0 时应当原样返回，不做无谓拷贝");
    }

    @Test
    void bakedModelScalesOnceAndCachesPerDirection() {
        BakedQuad quad = syntheticQuad(Direction.NORTH, -1, true, false);
        BakedModel delegate = proxyModel(List.of(quad));
        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(Direction.NORTH);
        PilotScaledBakedModel wrapper = new PilotScaledBakedModel(
                delegate, pivot.x(), pivot.y(), pivot.z(), PilotModelScaleTransform.SCALE, Direction.NORTH);
        RandomSource rand = RandomSource.create(20261209L);

        List<BakedQuad> north = wrapper.getQuads(null, Direction.NORTH, rand);
        assertEquals(1, north.size());
        List<BakedQuad> northAgain = wrapper.getQuads(null, Direction.NORTH, rand);
        assertSame(north, northAgain, "同一方向每帧应命中同一份缓存列表，不再重新缩放");
        assertNotSame(quad, north.get(0));
        assertEquals(SCALED_BOTTOM_Y_PX / 16.0f, position(north.get(0), 2, 1), EPS);

        // cullface = 0 的模型全在 side == null 那一槽，必须一起缩放、也必须被缓存。
        List<BakedQuad> unculled = wrapper.getQuads(null, null, rand);
        assertEquals(1, unculled.size(), "未剔除槽不能是空的");
        assertSame(unculled, wrapper.getQuads(null, null, rand));

        // 6 参重载（走真实渲染路径）同样按 (方向, RenderType) 缓存；renderType = null 也有一张表。
        List<BakedQuad> modernNorth = wrapper.getQuads(null, Direction.NORTH, rand, ModelData.EMPTY, null);
        assertSame(modernNorth, wrapper.getQuads(null, Direction.NORTH, rand, ModelData.EMPTY, null));
        assertEquals(SCALED_BOTTOM_Y_PX / 16.0f, position(modernNorth.get(0), 2, 1), EPS);
        assertEquals(PilotModelScaleTransform.SCALE, wrapper.scale(), EPS);
        assertEquals(Direction.NORTH, wrapper.facing());
    }

    @Test
    void doubleWrapGuardKeepsTheSameModel() {
        BakedModel plain = proxyModel(List.of());
        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(Direction.NORTH);

        BakedModel wrapped = PilotScaledBakedModel.wrapIfNeeded(
                plain, pivot, PilotModelScaleTransform.SCALE, Direction.NORTH);
        assertInstanceOf(PilotScaledBakedModel.class, wrapped);

        BakedModel again = PilotScaledBakedModel.wrapIfNeeded(
                wrapped, pivot, PilotModelScaleTransform.SCALE, Direction.NORTH);
        assertSame(wrapped, again, "二次烘焙不得再套一层（1.25 会被叠成 1.5625）");
        assertInstanceOf(PilotScaledBakedModel.class, again);
    }

    private static void assertPivot(Direction facing, float expectedX, float expectedZ) {
        PilotModelScaleTransform.Pivot pivot = PilotModelScaleTransform.pivotFor(facing);
        assertEquals(expectedX, pivot.x(), EPS, facing + " 的背面平面 x");
        assertEquals(TOP_Y_PX / 16.0f, pivot.y(), EPS, facing + " 的顶面 y");
        assertEquals(expectedZ, pivot.z(), EPS, facing + " 的背面平面 z");
    }

    private static float position(BakedQuad quad, int vertex, int axis) {
        return Float.intBitsToFloat(quad.getVertices()[vertex * STRIDE + axis]);
    }

    /**
     * 一颗「顶边 + 背板」都落在基准平面上的合成 quad：0/1 号顶点在 15.5 px 顶面，2/3 号在
     * -12.508 px 视觉底面，四个顶点都在 z = 1.0 背面；x 取 0.0 / 1.0 以检查对称外扩。
     * 颜色 / UV / 光照 / 法线各填互不相同的值，任何越界写入都会被抓到。
     */
    private static BakedQuad syntheticQuad(Direction direction, int tintIndex, boolean shade,
            boolean ambientOcclusion) {
        int[] vertices = new int[4 * STRIDE];
        putVertex(vertices, 0, 0.0f, TOP_Y_PX / 16.0f, 1.0f);
        putVertex(vertices, 1, 1.0f, TOP_Y_PX / 16.0f, 1.0f);
        putVertex(vertices, 2, 0.0f, VISUAL_BOTTOM_Y_PX / 16.0f, 1.0f);
        putVertex(vertices, 3, 1.0f, VISUAL_BOTTOM_Y_PX / 16.0f, 1.0f);
        return new BakedQuad(vertices, tintIndex, direction, null, shade, ambientOcclusion);
    }

    private static void putVertex(int[] vertices, int vertex, float x, float y, float z) {
        int base = vertex * STRIDE;
        vertices[base] = Float.floatToRawIntBits(x);
        vertices[base + 1] = Float.floatToRawIntBits(y);
        vertices[base + 2] = Float.floatToRawIntBits(z);
        vertices[base + 3] = 0xFF000000 | (0x102030 + vertex * 0x010101);
        vertices[base + 4] = Float.floatToRawIntBits(0.125f + vertex * 0.125f);
        vertices[base + 5] = Float.floatToRawIntBits(0.375f - vertex * 0.125f);
        vertices[base + 6] = 0x00F000F0 + vertex;
        vertices[base + 7] = 0x7F007F00 + vertex * 0x0101;
    }

    /** 四个顶点都落在同一点的退化 quad，只用来检查某个背面/顶面坐标是否被钉住。 */
    private static BakedQuad pointQuad(Direction direction, float x, float y, float z) {
        int[] vertices = new int[4 * STRIDE];
        for (int vertex = 0; vertex < 4; vertex++) {
            putVertex(vertices, vertex, x, y, z);
        }
        return new BakedQuad(vertices, -1, direction, null, true, false);
    }

    /** 一个只会回 quad 的最小 {@link BakedModel}：不碰 GL，也不依赖任何烘焙产物。 */
    private static BakedModel proxyModel(List<BakedQuad> quads) {
        InvocationHandler handler = (proxy, method, args) -> {
            switch (method.getName()) {
                case "getQuads":
                    return quads;
                case "useAmbientOcclusion":
                case "isGui3d":
                case "usesBlockLight":
                case "isCustomRenderer":
                    return false;
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return "PilotScaleTransformTestModel";
                default:
                    throw new UnsupportedOperationException(method.toString());
            }
        };
        return (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(),
                new Class<?>[] {BakedModel.class}, handler);
    }
}
