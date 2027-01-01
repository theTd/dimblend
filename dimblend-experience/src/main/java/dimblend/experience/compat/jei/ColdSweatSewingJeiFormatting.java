package dimblend.experience.compat.jei;

import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * Cold Sweat 裁缝台隔热材料 JEI 列表（柴油机风格）的纯分组、排序与文案格式规则（Batch 0101b）。
 *
 * <p>不引用 Cold Sweat、JEI 或 Minecraft 客户端类型，单元测试可直接加载验证。</p>
 */
public final class ColdSweatSewingJeiFormatting {

    public static final String LANG = "dimblend_experience.jei.cold_sweat_sewing";
    public static final String TITLE_KEY = LANG + ".title";

    public static final String KIND_COLD_KEY = LANG + ".kind.cold";
    public static final String KIND_HEAT_KEY = LANG + ".kind.heat";
    public static final String KIND_NEUTRAL_KEY = LANG + ".kind.neutral";
    public static final String KIND_ADAPTIVE_KEY = LANG + ".kind.adaptive";
    public static final String KIND_MIXED_KEY = LANG + ".kind.mixed";

    public static final String EFFECT_COLD_KEY = LANG + ".effect.cold";
    public static final String EFFECT_HEAT_KEY = LANG + ".effect.heat";
    public static final String EFFECT_NEUTRAL_KEY = LANG + ".effect.neutral";
    public static final String EFFECT_ADAPTIVE_KEY = LANG + ".effect.adaptive";
    public static final String EFFECT_MIXED_KEY = LANG + ".effect.mixed";

    public static final String SLOTS_KEY = LANG + ".slots";
    public static final String REMOVE_SHORT_KEY = LANG + ".remove_short";

    public static final String TOOLTIP_APPLY_KEY = LANG + ".tooltip.apply";
    public static final String TOOLTIP_REMOVE_KEY = LANG + ".tooltip.remove";
    public static final String TOOLTIP_ADAPTIVE_DETAIL_KEY = LANG + ".tooltip.adaptive_detail";
    public static final String TOOLTIP_ARMOR_SLOTS_KEY = LANG + ".tooltip.armor_slots";

    /** JEI 浅灰背景（#C6C6C6）上的高对比度语义色（无阴影）。 */
    public static final int COLOR_COLD = 0xFF1F5EA8;
    public static final int COLOR_HEAT = 0xFFA83228;
    public static final int COLOR_NEUTRAL = 0xFF6B3FA0;
    public static final int COLOR_ADAPTIVE = 0xFF1A6E52;
    public static final int COLOR_MIXED = 0xFF404040;
    public static final int COLOR_BODY = 0xFF404040;

    /**
     * Cold Sweat 2.4.2 {@code AdaptiveInsulation#getCold() / getHeat()} 实测公式：
     * 满适应（factor = ±1）时单向提供 {@code insulation * 0.75}，中立态（factor = 0）各提供 {@code 0.375}。
     */
    public static final double ADAPTIVE_MAX_FACTOR = 0.75D;
    public static final double ADAPTIVE_NEUTRAL_FACTOR = 0.375D;

    private static final double EPS = 1e-6D;

    public enum Kind {
        COLD(0, KIND_COLD_KEY, COLOR_COLD),
        HEAT(1, KIND_HEAT_KEY, COLOR_HEAT),
        NEUTRAL(2, KIND_NEUTRAL_KEY, COLOR_NEUTRAL),
        ADAPTIVE(3, KIND_ADAPTIVE_KEY, COLOR_ADAPTIVE),
        MIXED(4, KIND_MIXED_KEY, COLOR_MIXED);

        public final int sortOrder;
        public final String labelKey;
        public final int color;

        Kind(int sortOrder, String labelKey, int color) {
            this.sortOrder = sortOrder;
            this.labelKey = labelKey;
            this.color = color;
        }
    }

    /** 单件原始隔热材料记录（从服务端同步的 Cold Sweat {@code INSULATION_ITEMS} 提取）。 */
    public record MaterialSpec(
            String itemId,
            String groupKey,
            double cold,
            double heat,
            double adaptiveValue,
            double adaptSpeed,
            int slotCost,
            @Nullable String hintKey,
            @Nullable String hintLiteral) {
    }

    /** 合并同来源标签（如 16 色羊毛）后的单张 JEI 卡片模型。 */
    public record GroupedMaterial(
            String primaryItemId,
            List<String> itemIds,
            Kind kind,
            double cold,
            double heat,
            double adaptiveValue,
            double adaptSpeed,
            int slotCost,
            @Nullable String hintKey,
            @Nullable String hintLiteral) {

        public double sortStrength() {
            return switch (kind) {
                case COLD -> cold;
                case HEAT -> heat;
                case NEUTRAL -> cold + heat;
                case ADAPTIVE -> adaptiveValue;
                case MIXED -> Math.abs(cold) + Math.abs(heat) + Math.abs(adaptiveValue);
            };
        }
    }

    private ColdSweatSewingJeiFormatting() {
    }

    public static Kind classify(double cold, double heat, double adaptiveValue) {
        boolean hasCold = Math.abs(cold) > EPS;
        boolean hasHeat = Math.abs(heat) > EPS;
        boolean hasAdaptive = Math.abs(adaptiveValue) > EPS;
        if (hasAdaptive && !hasCold && !hasHeat && adaptiveValue > 0.0D) {
            return Kind.ADAPTIVE;
        }
        if (!hasAdaptive) {
            if (cold > EPS && !hasHeat) {
                return Kind.COLD;
            }
            if (heat > EPS && !hasCold) {
                return Kind.HEAT;
            }
            if (cold > EPS && heat > EPS) {
                return Kind.NEUTRAL;
            }
        }
        return Kind.MIXED;
    }

    public static boolean hasEffect(double cold, double heat, double adaptiveValue) {
        return Math.abs(cold) > EPS || Math.abs(heat) > EPS || Math.abs(adaptiveValue) > EPS;
    }

    public static double adaptiveMaxSide(double adaptiveValue) {
        return adaptiveValue * ADAPTIVE_MAX_FACTOR;
    }

    public static double adaptiveNeutralSide(double adaptiveValue) {
        return adaptiveValue * ADAPTIVE_NEUTRAL_FACTOR;
    }

    public static String number(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        double cleaned = Math.abs(value) < EPS ? 0.0D : value;
        var format = new DecimalFormat("#,##0.####", DecimalFormatSymbols.getInstance(Locale.ROOT));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(cleaned);
    }

    public static String signed(double value) {
        if (!Double.isFinite(value) || Math.abs(value) < EPS) {
            return "0";
        }
        return (value > 0.0D ? "+" : "-") + number(Math.abs(value));
    }

    /**
     * 过滤空效果项，按 {@code groupKey} + 完整属性签名合并（如 {@code #minecraft:wool} 16 色合为一卡），
     * 组内优先将白色羊毛或字典序最小物品置于首位，再按「保暖 → 降温 → 双向恒温 → 自适应 → 复合」与强度降序排列。
     */
    public static List<GroupedMaterial> groupAndSort(List<MaterialSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        record BucketKey(
                String groupKey,
                long coldBits,
                long heatBits,
                long adaptiveBits,
                long speedBits,
                int slotCost,
                @Nullable String hintKey,
                @Nullable String hintLiteral) {
        }

        Map<BucketKey, List<MaterialSpec>> buckets = new LinkedHashMap<>();
        for (MaterialSpec spec : specs) {
            if (spec == null || spec.itemId() == null || spec.itemId().isBlank()) {
                continue;
            }
            if (!hasEffect(spec.cold(), spec.heat(), spec.adaptiveValue())) {
                continue;
            }
            int normalizedSlots = Math.max(1, spec.slotCost());
            String safeGroup = spec.groupKey() != null && !spec.groupKey().isBlank()
                    ? spec.groupKey() : spec.itemId();
            BucketKey key = new BucketKey(
                    safeGroup,
                    Double.doubleToLongBits(normalizeZero(spec.cold())),
                    Double.doubleToLongBits(normalizeZero(spec.heat())),
                    Double.doubleToLongBits(normalizeZero(spec.adaptiveValue())),
                    Double.doubleToLongBits(normalizeZero(spec.adaptSpeed())),
                    normalizedSlots,
                    blankToNull(spec.hintKey()),
                    blankToNull(spec.hintLiteral()));
            buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(spec);
        }

        List<GroupedMaterial> grouped = new ArrayList<>(buckets.size());
        for (var entry : buckets.entrySet()) {
            List<MaterialSpec> list = entry.getValue();
            MaterialSpec rep = list.get(0);
            List<String> itemIds = list.stream()
                    .map(MaterialSpec::itemId)
                    .distinct()
                    .sorted(ColdSweatSewingJeiFormatting::compareGroupItemIds)
                    .toList();
            Kind kind = classify(rep.cold(), rep.heat(), rep.adaptiveValue());
            grouped.add(new GroupedMaterial(
                    itemIds.get(0),
                    itemIds,
                    kind,
                    normalizeZero(rep.cold()),
                    normalizeZero(rep.heat()),
                    normalizeZero(rep.adaptiveValue()),
                    normalizeZero(rep.adaptSpeed()),
                    Math.max(1, rep.slotCost()),
                    blankToNull(rep.hintKey()),
                    blankToNull(rep.hintLiteral())));
        }

        grouped.sort(Comparator.comparingInt((GroupedMaterial g) -> g.kind().sortOrder)
                .thenComparing(Comparator.comparingDouble(GroupedMaterial::sortStrength).reversed())
                .thenComparing(GroupedMaterial::primaryItemId));
        return List.copyOf(grouped);
    }

    private static int compareGroupItemIds(String a, String b) {
        boolean aWhite = "minecraft:white_wool".equals(a);
        boolean bWhite = "minecraft:white_wool".equals(b);
        if (aWhite != bWhite) {
            return aWhite ? -1 : 1;
        }
        return a.compareTo(b);
    }

    private static double normalizeZero(double value) {
        return !Double.isFinite(value) || Math.abs(value) < EPS ? 0.0D : value;
    }

    @Nullable
    private static String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
