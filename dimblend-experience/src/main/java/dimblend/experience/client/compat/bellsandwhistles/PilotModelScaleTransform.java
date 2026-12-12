package dimblend.experience.client.compat.bellsandwhistles;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.core.Direction;

/**
 * B&amp;W 18 个排障器（{@code bellsandwhistles:*_pilot}）视觉模型放大 125% 的纯数学核心
 * （{@link BellsAndWhistlesPilotModelInstaller} 挂事件、{@link PilotScaledBakedModel} 做包装，
 * 真正的坐标换算全在这里）。
 *
 * <p><b>为什么不能改模型 JSON。</b>18 个 block model 共用同一套 14 elements，x 原始跨度
 * 41.41437 px；×1.25 = 51.768 px，而原版 {@code BlockElement} 的 {@code from}/{@code to}
 * 硬上限是 {@code [-16, 32]}（越界直接抛 {@code JsonParseException} → missing model），
 * 48 px 的窗口任何平移都装不下（fact pack §4.3 有可行区间为空的推导）。
 * 所以线性 1.25 只能走烘焙后改顶点（{@code ModelEvent.ModifyBakingResult}）。</p>
 *
 * <p><b>为什么这个类不碰任何渲染状态。</b>只做浮点数学与 {@link BakedQuad} 重建，
 * 不引用 {@code RenderType}、GL、客户端初始化，因此可以脱开 Minecraft 启动做单元测试。</p>
 *
 * <p><b>缩放基准（用户口径：背面与顶面交线的中点）。</b>烘焙结果里的模型已经按
 * {@code facing} 旋转过（{@code north} 是 y=0，{@code east} 90°，{@code south} 180°，
 * {@code west} 270°），所以「贴车背面」在烘焙空间里就是<b>朝向的反方向那个平面</b>：
 * <ul>
 *   <li>{@code facing=north}（尖端 -Z、背面 +Z）→ 背面平面 {@code z = 1.0}；</li>
 *   <li>{@code facing=east} → 背面平面 {@code x = 0.0}；{@code south} → {@code z = 0.0}；
 *       {@code west} → {@code x = 1.0}。</li>
 * </ul>
 * 顶部钉死在 {@code y = 15.5/16}（18 个模型的视觉最高点），于是模型顶面缩放后仍贴住
 * 原来的顶面；底部由 {@code -12.508 px} 再往下长到 {@code -19.51 px}（离轨道近了
 * {@code 0.44} 格）。这正是用户要的「固定顶面和贴车背面往下延伸 25%」：不往上顶穿车体、
 * 不往车头里钻、只往轨道方向变高。</p>
 */
public final class PilotModelScaleTransform {
    /** 提供这 18 个方块的模组 id（只做字符串判定，不引用对方任何类）。 */
    public static final String MODID = "bellsandwhistles";

    /** 线性缩放系数：X/Y/Z 三轴一致，长宽高各 125%（体积约 195%）。 */
    public static final float SCALE = 1.25f;

    /**
     * 视觉外移距离（格）：用户拍板「仅视觉外移 4px」，4 个标准方块像素 = 4/16 = 0.25 格。
     * 方向是附着朝向（{@code facing}）在世界/烘焙空间里的单位向量，见
     * {@link #transformQuads(List, Pivot, float, Direction)}。碰撞盒不动（选定的口径是
     * 只移视觉，接受 4px 的视觉穿透）。
     */
    public static final float OUTWARD_OFFSET = 4.0f / 16.0f;

    /** 18 个模型共用的视觉顶面：15.5 px ÷ 16 px = 0.96875 格。 */
    public static final float PIVOT_Y = 15.5f / 16.0f;

    /**
     * 18 个 {@code *_pilot} 方块的注册路径（不含命名空间）。顺序固定，测试逐条核对；
     * 与 {@code bellsandwhistles-0.4.7} 的 {@code blockstates/*_pilot.json} 文件名一一对应
     * （{@code lang/zh_cn.json:22-39} 的 18 条名称就挂在这些 id 上）。
     */
    private static final List<String> PILOT_PATHS = List.of(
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
            "polished_veridium_pilot");

    /**
     * 排障器只有 {@code facing} 一个属性；万一读不到（不是 {@code PilotBlock}）就按 north 处理，
     * 与 {@code PilotBlock#createBlockStateDefinition} 的默认值一致。
     */
    public static Pivot pivotFor(Direction facing) {
        Direction back = facing.getOpposite();
        return new Pivot(0.5f + 0.5f * back.getStepX(), PIVOT_Y, 0.5f + 0.5f * back.getStepZ());
    }

    /** 18 个排障器方块的路径清单（不可变）。 */
    public static List<String> pilotPaths() {
        return PILOT_PATHS;
    }

    /**
     * 把一整个方向的 quad 列表整体缩放；返回的是不可变列表（渲染侧只读，避免被下游就地排序）。
     * 空表直接返回 {@link List#of()}，缩放系数 1.0 时原样返回，省掉一次拷贝。
     */
    public static List<BakedQuad> scaleQuads(List<BakedQuad> quads, Pivot pivot, float scale) {
        if (quads.isEmpty()) {
            return List.of();
        }
        if (scale == 1.0f) {
            return quads;
        }
        List<BakedQuad> scaled = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) {
            scaled.add(scaleQuad(quad, pivot.x(), pivot.y(), pivot.z(), scale));
        }
        return List.copyOf(scaled);
    }

    public static BakedQuad scaleQuad(BakedQuad quad, Pivot pivot, float scale) {
        return scaleQuad(quad, pivot.x(), pivot.y(), pivot.z(), scale);
    }

    /**
     * 缩放 + 沿附着朝向视觉外移 4px（{@link #OUTWARD_OFFSET}）；渲染侧的唯一入口。
     *
     * <p>外移方向在烘焙空间里就是 {@code facing} 的水平单位向量：18 个 blockstate 已按朝向
     * 预旋转（{@code north} 无旋转，背面在 {@code z = 1.0}、尖端 −Z），所以
     * {@code facing=north} 的外侧是 −Z = {@code getStepZ() = -1}，{@code east} 是 +X，
     * {@code south} 是 +Z，{@code west} 是 −X。y 分量恒 0（排障器只挂四面）。</p>
     */
    public static List<BakedQuad> transformQuads(List<BakedQuad> quads, Pivot pivot, float scale,
            Direction facing) {
        if (quads.isEmpty()) {
            return List.of();
        }
        List<BakedQuad> transformed = new ArrayList<>(quads.size());
        for (BakedQuad quad : quads) {
            transformed.add(transformQuad(quad, pivot.x(), pivot.y(), pivot.z(), scale, facing));
        }
        return List.copyOf(transformed);
    }

    /** 单个 quad：先按 pivot 等比缩放，再整体沿 {@code facing} 外移 4px；输入数组不就地改写。 */
    public static BakedQuad transformQuad(BakedQuad quad, Pivot pivot, float scale, Direction facing) {
        return transformQuad(quad, pivot.x(), pivot.y(), pivot.z(), scale, facing);
    }

    public static BakedQuad transformQuad(BakedQuad quad, float pivotX, float pivotY, float pivotZ,
            float scale, Direction facing) {
        int[] source = quad.getVertices();
        int[] transformed = source.clone();
        scalePositions(transformed, pivotX, pivotY, pivotZ, scale);
        offsetPositions(transformed, facing);
        return new BakedQuad(transformed, quad.getTintIndex(), quad.getDirection(), quad.getSprite(),
                quad.isShade(), quad.hasAmbientOcclusion());
    }

    /**
     * 就地把 4 个顶点的 x/z 加上 {@code facing} 方向的 {@link #OUTWARD_OFFSET}；y 不动。
     * 顶点结构同 {@link #scalePositions}，stride 由长度推、未知格式原样返回。
     */
    public static void offsetPositions(int[] vertices, Direction facing) {
        int stride = vertices.length / 4;
        if (stride < 3) {
            return;
        }
        float dx = facing.getStepX() * OUTWARD_OFFSET;
        float dz = facing.getStepZ() * OUTWARD_OFFSET;
        if (dx == 0.0f && dz == 0.0f) {
            return;
        }
        for (int vertex = 0; vertex < 4; vertex++) {
            int base = vertex * stride;
            vertices[base] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[base]) + dx);
            vertices[base + 2] = Float.floatToRawIntBits(Float.intBitsToFloat(vertices[base + 2]) + dz);
        }
    }

    /**
     * 重建一个 quad：顶点位置按 pivot 等比缩放，其余一切（tint、朝向、贴图、shade、AO）原样带过。
     *
     * <p><b>绝不改输入数组</b>：同一个 baked quad 可能被别的包装、别的 render layer 复用，
     * 就地改会把它们一起改坏，也会让 F3+T 后的二次烘焙叠乘。</p>
     */
    public static BakedQuad scaleQuad(BakedQuad quad, float pivotX, float pivotY, float pivotZ, float scale) {
        int[] source = quad.getVertices();
        int[] scaled = source.clone();
        scalePositions(scaled, pivotX, pivotY, pivotZ, scale);
        return new BakedQuad(scaled, quad.getTintIndex(), quad.getDirection(), quad.getSprite(),
                quad.isShade(), quad.hasAmbientOcclusion());
    }

    /**
     * 就地把 4 个顶点的 x/y/z 按 pivot 等比缩放，其余 int 不动。
     *
     * <p>顶点结构同 {@code DefaultVertexFormats.BLOCK}：每顶点 {@code vertices.length / 4} 个 int，
     * 前 3 个是 x/y/z 的 float 位模式（即 {@code IQuadTransformer.POSITION} = 0），后面是
     * 颜色 / UV0 / 光照 / 法线。这里按长度推 stride，不写死 8，遇到未知格式（stride &lt; 3）就
     * 原样返回——宁可不动，也不能把 UV 当坐标写坏。</p>
     */
    public static void scalePositions(int[] vertices, float pivotX, float pivotY, float pivotZ, float scale) {
        int stride = vertices.length / 4;
        if (stride < 3) {
            return;
        }
        for (int vertex = 0; vertex < 4; vertex++) {
            int base = vertex * stride;
            vertices[base] = scaledBits(vertices[base], pivotX, scale);
            vertices[base + 1] = scaledBits(vertices[base + 1], pivotY, scale);
            vertices[base + 2] = scaledBits(vertices[base + 2], pivotZ, scale);
        }
    }

    private static int scaledBits(int bits, float pivot, float scale) {
        float value = Float.intBitsToFloat(bits);
        return Float.floatToRawIntBits(pivot + (value - pivot) * scale);
    }

    /**
     * 缩放基准点（烘焙空间，单位格，0..1，允许溢出）。
     *
     * <p>它是「贴车背面」与「模型顶面」那条交线的中点：背面负责不往车头方向长、顶面负责不往上顶穿车体。
     * 三个分量里总有两个是 0.5（那条交线的中线），第三个落在背板平面上。</p>
     *
     * @param x 基准点 x：{@code facing=east/west} 时是背板平面 {@code 0.0 / 1.0}，其余朝向是方块中线 0.5
     * @param y 视觉顶面 {@code 15.5 px = 0.96875}
     * @param z 基准点 z：{@code facing=north/south} 时是背板平面 {@code 1.0 / 0.0}，其余朝向是方块中线 0.5
     */
    public record Pivot(float x, float y, float z) {
    }

    private PilotModelScaleTransform() {
    }
}
