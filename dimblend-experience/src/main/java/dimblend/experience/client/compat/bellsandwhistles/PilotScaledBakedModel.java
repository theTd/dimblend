package dimblend.experience.client.compat.bellsandwhistles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

/**
 * 把一个已烘焙的排障器模型包成「以背面与顶面交线中点为基准、三轴各 1.25 倍」的版本
 * （变换本体在 {@link PilotModelScaleTransform}）。
 *
 * <p><b>只换 quad，其余全部原样委托。</b>{@code useAmbientOcclusion()}、
 * {@code getRenderTypes(...)}（18 个模型都是 {@code cutout} + {@code ambientocclusion=false}）、
 * {@code isGui3d()}、{@code usesBlockLight()}、{@code isCustomRenderer()}、
 * {@code getParticleIcon(...)}、{@code getTransforms()} 都由 {@link BakedModelWrapper} 透传，
 * 这里一个都不覆写：包装只该改几何，改层/改 AO 是另一码事（产蛋器与大缸那两个包装就是只改层）。</p>
 *
 * <p><b>为什么缓存整张「7 槽」表。</b>方块渲染每帧都会按
 * {@code (state, 方向, ModelData, RenderType)} 反复取 quad；排障器模型是一份烘焙好的
 * {@code SimpleBakedModel}，结果与 {@code state} 无关，所以按
 * {@code (Direction, RenderType)} 缓存（6 个方向 + 1 个 {@code side == null} 的未剔除槽），
 * 首次取用时建好，之后每帧只做一次数组下标，零垃圾。{@code ModelData} 非空时不吃缓存
 * （那种模型每格数据可能不同，按方向缓存会串味；排障器没有 BlockEntity，正常走不到）。</p>
 *
 * <p>缓存用 {@link ConcurrentHashMap} + {@code volatile} 发布：区块编译/烘焙都在工作线程，
 * 同一份模型会被并发取用，宁可重复建一次也不能让别的线程看到半张表。</p>
 */
public final class PilotScaledBakedModel extends BakedModelWrapper<BakedModel> {
    /** 6 个方向（{@link Direction#get3DDataValue()} 0..5）+ 1 个 {@code side == null}。 */
    private static final int FACE_SLOTS = 7;
    private static final int NULL_SIDE_SLOT = 6;
    /** {@code getQuads(..., renderType == null)} 的缓存键（ConcurrentHashMap 不收 null 键）。 */
    private static final Object NULL_RENDER_TYPE = new Object();

    private final PilotModelScaleTransform.Pivot pivot;
    private final float scale;
    /** 排障器的附着朝向：决定 4px 视觉外移的方向（见 {@link PilotModelScaleTransform#OUTWARD_OFFSET}）。 */
    private final Direction facing;

    /** 3 参重载（无 ModelData / RenderType）的结果表；首次用到时整体构建。 */
    private volatile List<List<BakedQuad>> legacySlots;

    /** 6 参重载按 RenderType 分表；排障器只有 cutout 一层，实际只会建一张。 */
    private final Map<Object, List<List<BakedQuad>>> slotsByRenderType = new ConcurrentHashMap<>();

    public PilotScaledBakedModel(BakedModel originalModel, float pivotX, float pivotY, float pivotZ, float scale,
            Direction facing) {
        super(originalModel);
        this.pivot = new PilotModelScaleTransform.Pivot(pivotX, pivotY, pivotZ);
        this.scale = scale;
        this.facing = facing;
    }

    /**
     * 二次烘焙（F3+T、改资源包、改视频设置后的 reload 都会重发
     * {@code ModelEvent.ModifyBakingResult}）防重复包装：已经是本类实例就原样返回，
     * 否则套一层。重复套会把 1.25 叠成 1.5625，模型直接炸出方块范围。
     */
    public static BakedModel wrapIfNeeded(BakedModel existing, PilotModelScaleTransform.Pivot pivot, float scale,
            Direction facing) {
        return existing instanceof PilotScaledBakedModel
                ? existing
                : new PilotScaledBakedModel(existing, pivot.x(), pivot.y(), pivot.z(), scale, facing);
    }

    /** 缩放系数（1.25）；留着给诊断输出用，渲染路径不读。 */
    public float scale() {
        return this.scale;
    }

    /** 缩放基准点（烘焙空间，单位格）。 */
    public PilotModelScaleTransform.Pivot pivot() {
        return this.pivot;
    }

    /** 附着朝向（4px 视觉外移的方向）。 */
    public Direction facing() {
        return this.facing;
    }

    /**
     * 3 参重载（在 {@code BakedModel} 上已标 deprecated）：物品/旧渲染路径仍会走它，
     * 只覆盖 6 参会让同一份模型有一半查询拿到未缩放的 quad，所以两个都覆写、同一个基准。
     */
    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
        return legacySlots(state, rand).get(slotIndex(side));
    }

    /**
     * 6 参重载（真实方块渲染走这条）：{@code ModelData} 为空时按 {@code (方向, RenderType)} 命中缓存；
     * 非空（带 BlockEntity 数据）时不缓存，直接现场缩放 —— 那种模型每格数据不同，按方向缓存会串味。
     */
    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
            ModelData data, @Nullable RenderType renderType) {
        if (data != null && !data.getProperties().isEmpty()) {
            return PilotModelScaleTransform.transformQuads(
                    this.originalModel.getQuads(state, side, rand, data, renderType), this.pivot, this.scale,
                    this.facing);
        }
        return slotsForRenderType(state, rand, renderType).get(slotIndex(side));
    }

    private List<List<BakedQuad>> legacySlots(@Nullable BlockState state, RandomSource rand) {
        List<List<BakedQuad>> slots = this.legacySlots;
        if (slots == null) {
            slots = buildSlots(state, rand, null, null, true);
            this.legacySlots = slots;
        }
        return slots;
    }

    private List<List<BakedQuad>> slotsForRenderType(@Nullable BlockState state, RandomSource rand,
            @Nullable RenderType renderType) {
        return this.slotsByRenderType.computeIfAbsent(
                renderType == null ? NULL_RENDER_TYPE : renderType,
                key -> buildSlots(state, rand, ModelData.EMPTY, renderType, false));
    }

    /**
     * 一次建好 7 槽：6 个方向 + 1 个未剔除（{@code side == null}）。
     *
     * <p>排障器 18 份模型 {@code cullface} 出现次数为 0，所有 quad 都落在未剔除槽里
     * （{@code ModelBlockRenderer} 对 {@code getQuads(state, null, ...)} 的结果无条件绘制），
     * 因此那一槽是真正的主战场，不能漏。</p>
     */
    private List<List<BakedQuad>> buildSlots(@Nullable BlockState state, RandomSource rand, ModelData data,
            @Nullable RenderType renderType, boolean legacy) {
        List<List<BakedQuad>> slots = new ArrayList<>(FACE_SLOTS);
        for (int slot = 0; slot < FACE_SLOTS; slot++) {
            slots.add(List.of());
        }
        for (Direction side : Direction.values()) {
            List<BakedQuad> quads = legacy
                    ? this.originalModel.getQuads(state, side, rand)
                    : this.originalModel.getQuads(state, side, rand, data, renderType);
            slots.set(side.get3DDataValue(),
                    PilotModelScaleTransform.transformQuads(quads, this.pivot, this.scale, this.facing));
        }
        List<BakedQuad> unculled = legacy
                ? this.originalModel.getQuads(state, null, rand)
                : this.originalModel.getQuads(state, null, rand, data, renderType);
        slots.set(NULL_SIDE_SLOT,
                PilotModelScaleTransform.transformQuads(unculled, this.pivot, this.scale, this.facing));
        return slots;
    }

    private static int slotIndex(@Nullable Direction side) {
        return side == null ? NULL_SIDE_SLOT : side.get3DDataValue();
    }
}
