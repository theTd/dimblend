package dimblend.experience.compat.cookery;

import javax.annotation.Nullable;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * 茶壶浮空字第二行与物品悬浮提示的简明口径（纯函数，便于单测
 * {@code TeapotFloatingTextRulesTest}）。
 *
 * <p>原版第二行是「流体：&lt;流体名&gt;，食材：&lt;原料名&gt; xN」。这里压缩为
 * 「茶水:纯度 + 原料名称」：空流体显示「无」；水带纯度后缀（0..3 → 肮脏 / 生水 /
 * 泉水 / 纯净），未知/负数纯度回退到 0 = 肮脏；其他流体保留自身名称；原料按
 * {@code ItemStack#getHoverName()} 显示、不带数量。</p>
 */
public final class TeapotFloatingTextRules {

    /** Kaleidoscope Cookery {@code TeapotBlockEntityRender#render} 中第二行「茶水 + 原料」的翻译键。 */
    public static final String FLUID_INGREDIENT_KEY =
            "tooltip.kaleidoscope_cookery.teapot.statue.fluid_ingredient";

    /** Kaleidoscope Cookery 茶壶 {@code status == 2} 第二行「结果」（空结果显示「结果：空」）。 */
    public static final String RESULT_KEY = "tooltip.kaleidoscope_cookery.teapot.statue.result";

    public static final String NONE_KEY = "tooltip.dimblend_experience.teapot.none";
    public static final String PURITY_KEY_PREFIX = "tooltip.dimblend_experience.teapot.purity.";
    public static final String FLUID_WITH_PURITY_KEY = "tooltip.dimblend_experience.teapot.fluid_with_purity";
    public static final String FLOATING_LINE2_KEY = "tooltip.dimblend_experience.teapot.floating_line2";
    public static final String ITEM_FLUID_WITH_PURITY_KEY = "tooltip.dimblend_experience.teapot.item_fluid_with_purity";

    /** 显示用纯度：未知/负数回退到 0（肮脏），超过 3 夹到 3。 */
    public static int displayPurity(int waterPurity) {
        return TeapotWaterBoilingRules.clampWaterPurity(waterPurity);
    }

    /**
     * 纯水烧开中或烧开完成（{@code dimblend$isBoilingWater()} / {@code dimblend$isWaterBoiled()}）时
     * 不显示「结果」第二行：空结果原本会显示「结果：空」，这里直接隐藏整行。烧开中一并在内，
     * 关闭 KC 从 {@code status = 1} 切到 {@code status = 2} 时的一刻闪烁窗口（以及不跑 tick 尾部的
     * 装置驱动场景），与 {@link TeapotWaterBoilingRules#shouldDropHotKettle} 口径一致。
     */
    public static boolean shouldHideResultLine(boolean waterBoiled, boolean boilingWater) {
        return waterBoiled || boilingWater;
    }

    public static String purityLabelKey(int waterPurity) {
        return PURITY_KEY_PREFIX + displayPurity(waterPurity);
    }

    public static boolean isEmptyFluid(@Nullable ResourceLocation fluidId) {
        return fluidId == null || TeapotWaterBoilingRules.EMPTY_FLUID_ID.equals(fluidId);
    }

    public static MutableComponent none() {
        return Component.translatable(NONE_KEY);
    }

    /**
     * 第一段（茶水）：空流体 → 「无」；水 → {@code <流体名>:<纯度名>}；其他流体 → 流体自身名称。
     */
    public static Component fluidComponent(
            @Nullable ResourceLocation fluidId,
            Component fluidName,
            int waterPurity) {
        if (isEmptyFluid(fluidId)) {
            return none();
        }
        if (TeapotWaterBoilingRules.isWater(fluidId)) {
            return Component.translatable(
                    FLUID_WITH_PURITY_KEY,
                    fluidName,
                    Component.translatable(purityLabelKey(waterPurity)));
        }
        return fluidName;
    }

    /** 第二段（原料）：空槽 → 「无」；否则只显示物品悬浮名，不带数量。 */
    public static Component ingredientComponent(@Nullable ItemStack input) {
        if (input == null || input.isEmpty()) {
            return none();
        }
        return input.getHoverName();
    }

    /** 浮空字第二行：{@code "%s + %s"}（{@code fluidId} 为 {@code null} 时也按空流体处理）。 */
    public static MutableComponent line2(
            @Nullable ResourceLocation fluidId,
            Component fluidName,
            int waterPurity,
            @Nullable ItemStack input) {
        return Component.translatable(
                FLOATING_LINE2_KEY,
                fluidComponent(fluidId, fluidName, waterPurity),
                ingredientComponent(input));
    }

    /** 物品悬浮提示里的水行：{@code 水 - 生水}（格式键 {@code "%s - %s"}）。 */
    public static MutableComponent hoverFluidWithPurity(Component fluidName, int waterPurity) {
        return Component.translatable(
                ITEM_FLUID_WITH_PURITY_KEY,
                fluidName,
                Component.translatable(purityLabelKey(waterPurity)));
    }

    private TeapotFloatingTextRules() {
    }
}