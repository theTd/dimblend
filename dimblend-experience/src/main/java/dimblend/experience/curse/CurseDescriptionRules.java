package dimblend.experience.curse;

/**
 * 绑定诅咒 / 消失诅咒改版描述的纯规则与策略开关（Batch 0101）。
 *
 * <p>文案由需求锁定为 DBL 改版后的实际机制：
 * 绑定诅咒 →「从盔甲栏移除会承受诅咒」，消失诅咒 →「随时可能突然消失」。</p>
 *
 * <p>除写入标准附魔描述语言键（{@code enchantment.minecraft.*_curse.desc/.description}）外，
 * 当整合包未安装 Enchantment Descriptions 时由客户端 tooltip 补显灰色说明行；
 * 决策页 Q3（{@code curse_tooltip_display}）可通过切换 {@link #DISPLAY_MODE} 即时调整。</p>
 */
public final class CurseDescriptionRules {

    public static final String BINDING_DESC_KEY = "enchantment.minecraft.binding_curse.desc";
    public static final String BINDING_DESCRIPTION_KEY = "enchantment.minecraft.binding_curse.description";
    public static final String VANISHING_DESC_KEY = "enchantment.minecraft.vanishing_curse.desc";
    public static final String VANISHING_DESCRIPTION_KEY = "enchantment.minecraft.vanishing_curse.description";

    public enum DisplayMode {
        /** 默认（Q3 推荐）：附魔书与带诅咒装备直接显示灰色说明。 */
        ALWAYS_ON_BOOK_AND_GEAR,
        /** 备选 B：仅按住 Shift 时展开说明。 */
        SHIFT_TO_SHOW,
        /** 备选 C：仅在附魔书上直接显示（装备不加行）。 */
        BOOKS_ONLY
    }

    public static volatile DisplayMode DISPLAY_MODE = DisplayMode.ALWAYS_ON_BOOK_AND_GEAR;

    private CurseDescriptionRules() {
    }

    /**
     * 判断当前物品 tooltip 是否应由本模组补显诅咒描述行。
     *
     * @param enchDescModLoaded 是否安装了 Enchantment Descriptions（已装则交由它读 .desc 键，避免重复）
     * @param isEnchantedBook   当前物品是否为附魔书（或带 {@code STORED_ENCHANTMENTS}）
     * @param shiftDown         玩家是否按住 Shift
     * @param mode              当前显示模式
     */
    public static boolean shouldAppendTooltip(boolean enchDescModLoaded, boolean isEnchantedBook,
            boolean shiftDown, DisplayMode mode) {
        if (enchDescModLoaded) {
            return false;
        }
        DisplayMode effective = mode == null ? DisplayMode.ALWAYS_ON_BOOK_AND_GEAR : mode;
        return switch (effective) {
            case ALWAYS_ON_BOOK_AND_GEAR -> true;
            case SHIFT_TO_SHOW -> shiftDown;
            case BOOKS_ONLY -> isEnchantedBook;
        };
    }
}
