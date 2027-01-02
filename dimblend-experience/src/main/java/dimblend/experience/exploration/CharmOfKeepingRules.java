package dimblend.experience.exploration;

/**
 * 暮色森林保管符咒（Charm of Keeping I / II / III）重做与死亡保护统一决策的纯规则
 * （零 Minecraft / NeoForge 依赖，供单测直接验证）：
 * <ul>
 *   <li>1 级（{@code twilightforest:charm_of_keeping_1}）：死亡消耗 1 枚，仅保留经验；</li>
 *   <li>2 级（{@code twilightforest:charm_of_keeping_2}）：死亡消耗 1 枚，保留经验与生命值上限（生活调味料食物上限）；</li>
 *   <li>3 级（{@code twilightforest:charm_of_keeping_3}）：玩家获得时自动拆成 4 枚 2 级；</li>
 *   <li>三档保管符咒均不再执行暮色森林原版的死亡保留物品逻辑（{@code #twilightforest:kept_on_death}
 *       与遗物匣保持原样）；</li>
 *   <li>2027-01-02 玩家决策拍板：多保护道具共存时，按 UI 由上到下优先消耗靠上的那一个
 *       （Curios {@code charm} 栏按槽位从上到下 → 副手（仅保管符咒）→ 主背包第 1/2/3 排 → 快捷栏），
 *       同一高度并列时按「保险箱图腾 → 保管符咒 II → 保管符咒 I」（选项 2）决胜，每次死亡最多消耗 1 件。</li>
 * </ul>
 */
public final class CharmOfKeepingRules {

    public static final String CHARM_1_ID = "twilightforest:charm_of_keeping_1";
    public static final String CHARM_2_ID = "twilightforest:charm_of_keeping_2";
    public static final String CHARM_3_ID = "twilightforest:charm_of_keeping_3";

    /** 每 1 枚 3 级保管符咒自动转换成的 2 级保管符咒数量。 */
    public static final int CHARM_3_TO_2_RATIO = 4;

    /** 一次死亡实际被消耗并生效的保护道具种类。 */
    public enum DeathProtectionKind {
        NONE(false, false, false),
        CHARM_OF_KEEPING_1(true, false, false),
        CHARM_OF_KEEPING_2(true, true, false),
        BACKPACK_TOTEM(true, true, true);

        private final boolean preservesExperience;
        private final boolean preservesMaxHealth;
        private final boolean producesTotemPowder;

        DeathProtectionKind(boolean preservesExperience, boolean preservesMaxHealth, boolean producesTotemPowder) {
            this.preservesExperience = preservesExperience;
            this.preservesMaxHealth = preservesMaxHealth;
            this.producesTotemPowder = producesTotemPowder;
        }

        public boolean preservesExperience() {
            return preservesExperience;
        }

        public boolean preservesMaxHealth() {
            return preservesMaxHealth;
        }

        public boolean producesTotemPowder() {
            return producesTotemPowder;
        }
    }

    /** 同一 UI 高度并列时的跨道具消耗顺位。 */
    public enum ProtectionPriority {
        /** 备选：2 级保管符咒 → 保险箱图腾 → 1 级保管符咒。 */
        CHARM2_TOTEM_CHARM1,
        /** 玩家拍板（选项 2）：保险箱图腾 → 2 级保管符咒 → 1 级保管符咒。 */
        TOTEM_CHARM2_CHARM1,
        /** 备选：1 级保管符咒 → 2 级保管符咒 → 保险箱图腾。 */
        CHARM1_CHARM2_TOTEM
    }

    /** 单个保护道具的扫描来源（按 UI 视觉顺序：Curios 护符栏 → 副手 → 主背包）。 */
    public enum SlotLocation {
        CHARM_SLOT,
        OFFHAND,
        MAIN_INVENTORY,
        NONE
    }

    /** 一次死亡候选保护道具的完整定位与类型（用于按 UI 视觉顺序精确排序）。 */
    public record ProtectionCandidate(DeathProtectionKind kind, SlotLocation location, int slotIndex) {
    }

    /** 当前生效的同高决胜顺位（2027-01-02 玩家决策页：选项 2）。 */
    public static final ProtectionPriority ACTIVE_PRIORITY = ProtectionPriority.TOTEM_CHARM2_CHARM1;

    /** 2 级保管符咒是否连同区域特调（+10 生命上限）一并保留（2027-01-02 玩家决策页：false，与保险箱图腾一致）。 */
    public static final boolean PRESERVE_REGIONAL_COCKTAIL_ON_CHARM2 = false;

    /**
     * 主背包 36 格在原版物品栏界面中的视觉行号（越小越靠上）：
     * <ul>
     *   <li>槽位 {@code 9..17} → 第 0 行（背包最上排）</li>
     *   <li>槽位 {@code 18..26} → 第 1 行（背包中排）</li>
     *   <li>槽位 {@code 27..35} → 第 2 行（背包底排）</li>
     *   <li>槽位 {@code 0..8} → 第 3 行（底部快捷栏）</li>
     * </ul>
     */
    public static int mainInventoryVisualRow(int slotIndex) {
        if (slotIndex >= 9 && slotIndex < 36) {
            return (slotIndex - 9) / 9;
        }
        if (slotIndex >= 0 && slotIndex < 9) {
            return 3;
        }
        return Integer.MAX_VALUE;
    }

    /** 主背包 36 格在原版物品栏界面中的视觉列号（0..8，从左到右）。 */
    public static int mainInventoryVisualColumn(int slotIndex) {
        return slotIndex >= 0 && slotIndex < 36 ? (slotIndex % 9) : Integer.MAX_VALUE;
    }

    /** 指定保护种类在给定优先级下的序位（越小越优先）。 */
    public static int priorityRank(ProtectionPriority priority, DeathProtectionKind kind) {
        return switch (priority) {
            case CHARM2_TOTEM_CHARM1 -> switch (kind) {
                case CHARM_OF_KEEPING_2 -> 0;
                case BACKPACK_TOTEM -> 1;
                case CHARM_OF_KEEPING_1 -> 2;
                case NONE -> 3;
            };
            case TOTEM_CHARM2_CHARM1 -> switch (kind) {
                case BACKPACK_TOTEM -> 0;
                case CHARM_OF_KEEPING_2 -> 1;
                case CHARM_OF_KEEPING_1 -> 2;
                case NONE -> 3;
            };
            case CHARM1_CHARM2_TOTEM -> switch (kind) {
                case CHARM_OF_KEEPING_1 -> 0;
                case CHARM_OF_KEEPING_2 -> 1;
                case BACKPACK_TOTEM -> 2;
                case NONE -> 3;
            };
        };
    }

    /**
     * 比较两个候选保护道具的消耗先后（返回负数表示 {@code a} 优先于 {@code b}）：
     * <ol>
     *   <li>所在 UI 区域顺序：Curios {@code charm} 栏 → 副手（仅保管符咒）→ 主背包；</li>
     *   <li>同区域内按 UI 由上到下的垂直行号排序（Curios 按槽位号 {@code 0 < 1 < 2...}，
     *       主背包按 {@link #mainInventoryVisualRow}：第 1 排 {@code 9..17} &lt; 第 2 排 {@code 18..26}
     *       &lt; 第 3 排 {@code 27..35} &lt; 快捷栏 {@code 0..8}）；</li>
     *   <li>同一高度并列时按 {@code priority}（选项 2：图腾 → 2 级 → 1 级）决胜；</li>
     *   <li>仍相同时按从左到右列号决胜。</li>
     * </ol>
     */
    public static int compareCandidates(
            ProtectionCandidate a,
            ProtectionCandidate b,
            ProtectionPriority priority) {
        int regionCmp = Integer.compare(regionOrder(a.location()), regionOrder(b.location()));
        if (regionCmp != 0) {
            return regionCmp;
        }
        int rowCmp = Integer.compare(verticalRow(a), verticalRow(b));
        if (rowCmp != 0) {
            return rowCmp;
        }
        int prioCmp = Integer.compare(priorityRank(priority, a.kind()), priorityRank(priority, b.kind()));
        if (prioCmp != 0) {
            return prioCmp;
        }
        return Integer.compare(horizontalCol(a), horizontalCol(b));
    }

    private static int regionOrder(SlotLocation location) {
        return switch (location) {
            case CHARM_SLOT -> 0;
            case OFFHAND -> 1;
            case MAIN_INVENTORY -> 2;
            case NONE -> 3;
        };
    }

    private static int verticalRow(ProtectionCandidate c) {
        return switch (c.location()) {
            case CHARM_SLOT -> c.slotIndex();
            case OFFHAND -> 0;
            case MAIN_INVENTORY -> mainInventoryVisualRow(c.slotIndex());
            case NONE -> Integer.MAX_VALUE;
        };
    }

    private static int horizontalCol(ProtectionCandidate c) {
        return switch (c.location()) {
            case MAIN_INVENTORY -> mainInventoryVisualColumn(c.slotIndex());
            case CHARM_SLOT, OFFHAND -> c.slotIndex();
            case NONE -> Integer.MAX_VALUE;
        };
    }

    /**
     * 按给定优先级从当前可用候选中选出唯一要消耗的保护道具（同高度决胜纯函数）。
     */
    public static DeathProtectionKind chooseDeathProtection(
            ProtectionPriority priority,
            boolean hasCharm2,
            boolean hasTotem,
            boolean hasCharm1) {
        return switch (priority) {
            case CHARM2_TOTEM_CHARM1 -> {
                if (hasCharm2) yield DeathProtectionKind.CHARM_OF_KEEPING_2;
                if (hasTotem) yield DeathProtectionKind.BACKPACK_TOTEM;
                if (hasCharm1) yield DeathProtectionKind.CHARM_OF_KEEPING_1;
                yield DeathProtectionKind.NONE;
            }
            case TOTEM_CHARM2_CHARM1 -> {
                if (hasTotem) yield DeathProtectionKind.BACKPACK_TOTEM;
                if (hasCharm2) yield DeathProtectionKind.CHARM_OF_KEEPING_2;
                if (hasCharm1) yield DeathProtectionKind.CHARM_OF_KEEPING_1;
                yield DeathProtectionKind.NONE;
            }
            case CHARM1_CHARM2_TOTEM -> {
                if (hasCharm1) yield DeathProtectionKind.CHARM_OF_KEEPING_1;
                if (hasCharm2) yield DeathProtectionKind.CHARM_OF_KEEPING_2;
                if (hasTotem) yield DeathProtectionKind.BACKPACK_TOTEM;
                yield DeathProtectionKind.NONE;
            }
        };
    }

    /** 2 级保管符咒是否应同时保留区域特调生命上限。 */
    public static boolean shouldPreserveRegionalCocktail(DeathProtectionKind kind, boolean preserveCocktailOnCharm2) {
        return kind == DeathProtectionKind.CHARM_OF_KEEPING_2 && preserveCocktailOnCharm2;
    }

    /** 计算 {@code charm3Count} 枚 3 级保管符咒应转换成的 2 级数量（非正数返回 0，防整数溢出）。 */
    public static int convertCharm3Count(int charm3Count) {
        if (charm3Count <= 0) {
            return 0;
        }
        long total = (long) charm3Count * CHARM_3_TO_2_RATIO;
        return total > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) total;
    }

    private CharmOfKeepingRules() {
    }
}
