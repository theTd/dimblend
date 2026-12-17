package dimblend.experience.compat.cookery;

import java.util.Objects;

/**
 * 热水壶 / 浑浊热水壶倒水的纯数值规则（零 Minecraft 依赖，便于单测）。
 *
 * <p>一次倒水：</p>
 * <ul>
 *   <li>热水壶（hot_kettle）：倒出 750 mB 纯净水（YAT {@code Purity=3}），不掉落物；</li>
 *   <li>浑浊的热水壶（muddy_hot_kettle）：倒出 250 mB 纯净水，并额外掉 1 个泥土；</li>
 *   <li>目标容器收多少算多少（{@code accepted = min(倒出量, 目标愿意收的量)}），收不下的部分直接浪费；</li>
 *   <li>倒完后手里换回 {@code kaleidoscope_cookery:teapot}（见 {@code HotKettleItem}）。</li>
 * </ul>
 *
 * <p><b>Q9 可调开关</b>（{@link Options}，默认 {@code true/true}）：</p>
 * <ul>
 *   <li>{@code allowCauldron}：是否允许倒进原版炼药锅（空锅 / 水瓶炼药锅；岩浆锅、细雪锅永远不行）；</li>
 *   <li>{@code requireAcceptedPositive}：目标一滴都收不下时，是否要求“至少收一点才倒”。
 *       为 {@code true} 时 {@link #plan} 返回 {@code null}（不倒、壶还在）；为 {@code false} 时照倒，整壶浪费。</li>
 * </ul>
 *
 * <p><b>炼药锅换算</b>：原版炼药锅 3 档液位共 1000 mB，按 333 mB/档（向下取整）折整档，
 * 只填得进“整档”的水，零头算浪费：</p>
 * <ul>
 *   <li>空锅（0 档）+ 热水壶 750 mB → 2 档（666 mB），浪费 84 mB；</li>
 *   <li>1 档锅 + 热水壶 750 mB → 再填 2 档到满（666 mB），浪费 84 mB；</li>
 *   <li>2 档锅 + 热水壶 750 mB → 只填 1 档（333 mB），浪费 417 mB；</li>
 *   <li>浑浊热水壶 250 mB 不足一档（333 mB）：任何液位的炼药锅都收 0（默认开关下不倒、壶保持原样）。</li>
 * </ul>
 */
public final class HotKettlePourRules {

    /** 热水壶一次倒出的纯净水量（mB）。 */
    public static final int HOT_KETTLE_MB = 750;

    /** 浑浊热水壶一次倒出的纯净水量（mB）。 */
    public static final int MUDDY_HOT_KETTLE_MB = 250;

    /** 倒进容器 / 瓶装水的纯度：与 YAT 的 {@code Purity} 同口径，3 = 纯净。 */
    public static final int PURIFIED_WATER_PURITY = 3;

    /** YAT 水纯度在 {@code custom_data} 里的 NBT 键名（与 {@code WaterItemPurity.TAG_PURITY} 一致）。 */
    public static final String PURITY_TAG = "Purity";

    /** 浑浊热水壶倒完后掉落的泥土数量。 */
    public static final int DIRT_PER_MUDDY_POUR = 1;

    /** 原版炼药锅总容量（mB）。 */
    public static final int CAULDRON_TOTAL_MB = 1000;

    /** 原版炼药锅总液位档数。 */
    public static final int CAULDRON_MAX_LEVEL = 3;

    /** 炼药锅每档液位折合的水量（向下取整：1000 / 3 = 333 mB）。 */
    public static final int CAULDRON_LEVEL_MB = CAULDRON_TOTAL_MB / CAULDRON_MAX_LEVEL;

    /** 两种热水壶。 */
    public enum KettleKind {
        HOT(HOT_KETTLE_MB),
        MUDDY(MUDDY_HOT_KETTLE_MB);

        private final int capacityMb;

        KettleKind(int capacityMb) {
            this.capacityMb = capacityMb;
        }

        /** 倒出量（mB）。 */
        public int capacityMb() {
            return capacityMb;
        }

        /** 是否浑浊（倒完掉泥土）。 */
        public boolean muddy() {
            return this == MUDDY;
        }

        /** 倒完后掉落的泥土数量。 */
        public int dirtDrops() {
            return muddy() ? DIRT_PER_MUDDY_POUR : 0;
        }
    }

    /**
     * Q9 的两个开关。
     *
     * @param allowCauldron            是否允许倒进炼药锅
     * @param requireAcceptedPositive  目标收 0 时是否拒绝倒水（true = 不倒；false = 照倒、全浪费）
     */
    public record Options(boolean allowCauldron, boolean requireAcceptedPositive) {
        /** 默认口径：允许炼药锅；目标至少收一点才倒。 */
        public static final Options DEFAULT = new Options(true, true);

        /** 备选口径：允许炼药锅；目标一滴不收也照倒（水全浪费、壶照样变茶壶）。 */
        public static final Options ACCEPT_ANY = new Options(true, false);
    }

    /**
     * 一次倒水的结果。
     *
     * @param offeredMb  壶里倒出的总量（mB）
     * @param acceptedMb 目标实际收下的量（mB）
     * @param wastedMb   溢出浪费的量（mB）
     * @param dirtDrops  倒完后掉落的泥土数量
     */
    public record PourPlan(int offeredMb, int acceptedMb, int wastedMb, int dirtDrops) {
        public boolean acceptedAnything() {
            return acceptedMb > 0;
        }

        public boolean wastesAnything() {
            return wastedMb > 0;
        }
    }

    /**
     * 规划一次倒水；返回 {@code null} 表示这次不倒（手里热水壶保持原样）。
     *
     * @param kind             哪种热水壶
     * @param cauldron         目标是否是炼药锅（走 {@link #cauldronAcceptedMb} 折算的接受量）
     * @param targetAcceptsMb  目标容器愿意收下的量（mB）；负数按 0 处理
     * @param options          Q9 开关
     */
    public static PourPlan plan(KettleKind kind, boolean cauldron, int targetAcceptsMb, Options options) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(options, "options");
        if (cauldron && !options.allowCauldron()) {
            return null;
        }
        int offered = kind.capacityMb();
        int accepted = Math.max(0, Math.min(offered, targetAcceptsMb));
        if (accepted == 0 && options.requireAcceptedPositive()) {
            return null;
        }
        return new PourPlan(offered, accepted, offered - accepted, kind.dirtDrops());
    }

    /**
     * 炼药锅当前液位（0..3，0 = 空锅）还能收下多少 mB（只按整档收）。
     */
    public static int cauldronAcceptedMb(int currentLevel, int offeredMb) {
        int level = Math.max(0, Math.min(CAULDRON_MAX_LEVEL, currentLevel));
        int freeLevels = CAULDRON_MAX_LEVEL - level;
        if (freeLevels <= 0 || offeredMb < CAULDRON_LEVEL_MB) {
            return 0;
        }
        int levelsToFill = Math.min(freeLevels, offeredMb / CAULDRON_LEVEL_MB);
        return levelsToFill * CAULDRON_LEVEL_MB;
    }

    /** 一次倒水能把炼药锅往上抬几档（acceptedMb 必须是 {@link #CAULDRON_LEVEL_MB} 的整数倍）。 */
    public static int cauldronLevelsFilled(int acceptedMb) {
        if (acceptedMb <= 0) {
            return 0;
        }
        return acceptedMb / CAULDRON_LEVEL_MB;
    }

    private HotKettlePourRules() {
    }
}