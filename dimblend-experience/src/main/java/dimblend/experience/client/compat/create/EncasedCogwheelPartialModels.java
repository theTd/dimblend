package dimblend.experience.client.compat.create;

import com.simibubi.create.AllPartialModels;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.experience.DimBlend;
import net.minecraft.resources.ResourceLocation;

/**
 * 套壳小齿轮防穿模无轴齿轮模型注册（2026-12-30 QQ 反馈）。
 *
 * <p>Create 原版 {@code cogwheel_shaftless.json} 齿尖横跨 {@code [-1..17]}（45° 角点半径 9.124px），
 * 水平套壳小齿轮上方铺 1px 地毯或薄伪装板时齿尖穿模露出。本模型仅对套壳小齿轮替换，
 * 径向按 0.865 倍缩至 {@code [0.215..15.785]}，全角最大半径 7.892px &lt; 7.95px 机壳内壁，
 * 既不穿透上方方块、也不与外壳 Z-fighting，且不影响搅拌器/合成器/裸齿轮。</p>
 */
public final class EncasedCogwheelPartialModels {

    /** 径向缩放比（全角最大半径 7.892px < 7.95px 机壳内壁）。 */
    public static final double RADIAL_SCALE = 0.865D;

    /** 开关：是否启用套壳小齿轮径向内缩防穿模（可通过决策项调整）。 */
    public static volatile boolean ENABLE_TRIM = true;

    public static final PartialModel ENCASED_SHAFTLESS_COGWHEEL = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "block/encased_shaftless_cogwheel"));

    /** Batch 1231：速度表 / 应力表无转轴一侧的安山机壳木板封堵补片（仅封平内圈 8×8 轴孔，保留外圈铁框与四角铆钉）。 */
    public static final PartialModel GAUGE_SHAFT_CAP = PartialModel.of(
            ResourceLocation.fromNamespaceAndPath(DimBlend.MODID, "block/gauge_shaft_cap"));

    private EncasedCogwheelPartialModels() {
    }

    /** 模组加载期提前触发类初始化，确保在 {@code ModelEvent.RegisterAdditional} 之前向 Flywheel 登记。 */
    public static void init() {
        // Intentional no-op: referencing this method runs <clinit> and registers ENCASED_SHAFTLESS_COGWHEEL.
    }

    public static PartialModel resolveSmallEncasedModel(PartialModel original) {
        if (ENABLE_TRIM && original == AllPartialModels.SHAFTLESS_COGWHEEL) {
            return ENCASED_SHAFTLESS_COGWHEEL;
        }
        return original;
    }
}
