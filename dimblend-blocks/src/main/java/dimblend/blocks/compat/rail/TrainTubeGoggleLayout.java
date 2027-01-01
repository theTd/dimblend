package dimblend.blocks.compat.rail;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * 加压管道护目镜弹窗的两行排版（纯函数，不触 Create / catnip）。
 *
 * <p>排版口径与 Create 6.0.10 原生护目镜行一致（{@code IHaveGoggleInformation#containedFluidTooltip}
 * 实读：label 行灰字，value 行再缩进一格、灰字）：</p>
 * <ul>
 *   <li>首行 = {@link #GUTTER}（4 空格）+ 可翻译 label；</li>
 *   <li>流体行 = {@link #GUTTER} + {@link #INDENT}（共 6 空格）+ 流体名。</li>
 * </ul>
 *
 * <p>{@link #GUTTER} 的 4 空格是给 Create {@code GoggleOverlayRenderer} 画在弹窗左上角的 16×16
 * 图标让位（catnip {@code LangBuilder#forGoggles(list)} 的 {@code getIndents(font, 4)}，默认字体
 * 4px/空格）。这里用字面量等价实现：{@code CreateLang.fluidName(...)} 会拖进 catnip 的
 * {@code LangBuilder} 链，而本行只需要"流体类型 + 灰字"。</p>
 *
 * <p><b>只显示类型、不显示容量/量</b>：管道不是容器，容量行会误导玩家。</p>
 */
public final class TrainTubeGoggleLayout {

    /** 护目镜行首基线（4 空格 = 16px，给左上角图标让位）。 */
    public static final String GUTTER = "    ";

    /** value 行相对基线的额外缩进（2 空格，Create label/value 惯例）。 */
    public static final String INDENT = "  ";

    /** 首行 label 的语言键（{@code zh_cn} / {@code zh_tw} / {@code en_us} 三语齐全）。 */
    public static final String HEADER_KEY = "tooltip.dimblend_blocks.train_pressured_tube.goggles.header";
    public static final String CLIMATE_HOT_KEY = "tooltip.dimblend_blocks.train_pressured_tube.goggles.hot";
    public static final String CLIMATE_COLD_KEY = "tooltip.dimblend_blocks.train_pressured_tube.goggles.cold";
    public static final String CLIMATE_NEUTRALIZED_KEY =
            "tooltip.dimblend_blocks.train_pressured_tube.goggles.neutralized";
    public static final String CLIMATE_VENT_SUPPLY_KEY =
            "tooltip.dimblend_blocks.train_pressured_tube.goggles.vent_supply";

    private TrainTubeGoggleLayout() {
    }

    /** 首行：基线 + 灰字「加压管道流体：」。 */
    public static Component headerLine() {
        return Component.literal(GUTTER)
                .append(Component.translatable(HEADER_KEY))
                .withStyle(ChatFormatting.GRAY);
    }

    /** 流体行：基线 + 缩进 + 灰字流体名（调用方传 {@code FluidStack#getHoverName()}）。 */
    public static Component fluidLine(Component fluidName) {
        return Component.literal(GUTTER + INDENT)
                .append(fluidName.copy().withStyle(ChatFormatting.GRAY));
    }

    /** 气体模式首行：「热气」/「冷气」/「中和」。 */
    public static Component climateModeLine(TrainTubeClimateMode mode) {
        return switch (mode) {
            case HOT -> Component.literal(GUTTER)
                    .append(Component.translatable(CLIMATE_HOT_KEY).withStyle(ChatFormatting.GOLD));
            case COLD -> Component.literal(GUTTER)
                    .append(Component.translatable(CLIMATE_COLD_KEY).withStyle(ChatFormatting.AQUA));
            case NEUTRALIZED -> Component.literal(GUTTER)
                    .append(Component.translatable(CLIMATE_NEUTRALIZED_KEY).withStyle(ChatFormatting.GRAY));
            case NONE -> Component.empty();
        };
    }

    /**
     * 气体模式第二行：「启动<已开启数量>/总数<烟囱总量>/供应<最大可支持的数量>」；
     * 仅在已启动数量（含供应不足未出风的）超出最大供应上限时以红色高亮提示扩容。
     */
    public static Component climateVentSupplyLine(int activeVents, int totalVents, int totalCapacity) {
        ChatFormatting color = TrainTubeHvacRules.isVentOverCapacity(activeVents, totalCapacity)
                ? ChatFormatting.RED
                : ChatFormatting.GRAY;
        return Component.literal(GUTTER)
                .append(Component.translatable(CLIMATE_VENT_SUPPLY_KEY, activeVents, totalVents, totalCapacity))
                .withStyle(color);
    }
}
