package dimblend.experience.compat.tacz;

import java.util.Locale;

/**
 * TaCZ 弹药「响度等级」纯函数规则（批次 1220，Q7 = {@code raw_tooltip_half_then_cap}；
 * 批次 0102b 追加全局原始响度倍率与「消音只在开阔地影响」）。
 *
 * <p>玩家口径：</p>
 * <ul>
 *   <li>每种子弹的配方原始响度 = {@code ceil(((火药数量 × 10) / 产物数量) × 64)}，即
 *       {@code ceil(640 × 火药数量 / 产物数量)}；验算：{@code .45}（2 / 30）= 43、
 *       {@code .308}（10 / 60）= 107、{@code .50BMG}（20 / 24）= 534、
 *       {@code 12g}（6 / 18）= 214、{@code rpg_rocket}（12 / 3）= 2560。</li>
 *   <li>全局倍率（{@code /dbx tune gunshot_loudness_percent}，默认 50%，范围 0–200%）直接乘在原始响度上
 *       并向上取整（精确整数 {@code (raw × percent + 99) / 100}）；物品栏弹药「响度等级」同步显示该值。
 *       默认 50% 验算：{@code .45 = 22}、{@code .308 = 54}、{@code 12g = 107}（≤128 不再触发远距点名）、
 *       {@code .50BMG = 267}（仍 &gt; 128）、{@code rpg_rocket = 1280}。</li>
 *   <li>消音器<b>仅在开阔地（非室内）</b>生效：让缩放后响度 ×50% 向上取整并压制远距点名；
 *       在室内消音不减响度也不压制远距点名；最终生效半径封顶 128 格（先倍率、再开阔地消音折半、再封顶）。</li>
 *   <li>只有缩放后响度 &gt; 128 且未处于「有效消音」（即 {@code !(silenced && openAir)}）的每一发，
 *       才会触发 128 格内最近 1 只够格中立生物变敌对（受结构隔离规则过滤）。</li>
 *   <li>无配方或火药数为 0 的弹药（如 {@code create_armorer:melee_weapon}）原始响度为 0：
 *       不吸引、不驱散、不激怒，也不加 tooltip。</li>
 * </ul>
 *
 * <p>全部是静态纯函数，不碰实体/世界/TaCZ 类，单测直接打。</p>
 */
public final class TaczAmmoLoudnessRules {

    /** 响度封顶半径（格）。 */
    public static final int MAX_LOUDNESS_RADIUS = 128;
    /** 消音器倍率：折半后再向上取整。 */
    public static final double SILENCER_MULTIPLIER = 0.5D;
    /** 全局原始响度倍率默认值（百分比，50 = 50%）。 */
    public static final int DEFAULT_LOUDNESS_PERCENT = 50;
    /** 全局原始响度倍率下限（百分比，0 = 关闭大半径聚怪与远距点名）。 */
    public static final int MIN_LOUDNESS_PERCENT = 0;
    /** 全局原始响度倍率上限（百分比，200 = 200%）。 */
    public static final int MAX_LOUDNESS_PERCENT = 200;
    /** 响度 &gt; 128 时，寻找「最近 1 只未敌对中立生物」的搜索半径（格）。 */
    public static final double NEUTRAL_AGGRO_SEARCH_RADIUS = 128.0D;
    /** 火药标签识别标记：标签路径包含该子串即视为火药（覆盖 {@code c:gunpowders} 与空的 {@code forge:gunpowder}）。 */
    public static final String GUNPOWDER_TAG_MARKER = "gunpowder";

    private TaczAmmoLoudnessRules() {
    }

    /**
     * 原始响度（未计倍率与消音）：{@code ceil(((gunpowderCount × 10) / outputCount) × 64)}。
     * 用整数运算 {@code (640 × g + o - 1) / o} 精确等价于实数公式，避免浮点误差在整数边界多进 1。
     * 火药数或产物数非正时返回 0。
     */
    public static int rawLoudness(int gunpowderCount, int outputCount) {
        if (gunpowderCount <= 0 || outputCount <= 0) {
            return 0;
        }
        long numerator = 640L * gunpowderCount + (outputCount - 1L);
        long value = numerator / outputCount;
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    /** 将全局原始响度倍率（百分比）钳制到 {@code [0, 200]}。 */
    public static int clampLoudnessPercent(int loudnessPercent) {
        return Math.max(MIN_LOUDNESS_PERCENT, Math.min(MAX_LOUDNESS_PERCENT, loudnessPercent));
    }

    /**
     * 应用全局倍率后的原始响度：{@code ceil(raw × clamp(percent, 0, 200) / 100)}。
     * 使用精确整数运算 {@code (raw * percent + 99) / 100}，杜绝浮点舍入在整除点多进 1。
     * 原始响度非正或倍率为 0 时返回 0。
     */
    public static int scaledRawLoudness(int rawLoudness, int loudnessPercent) {
        if (rawLoudness <= 0) {
            return 0;
        }
        int clampedPercent = clampLoudnessPercent(loudnessPercent);
        if (clampedPercent <= 0) {
            return 0;
        }
        long value = ((long) rawLoudness * clampedPercent + 99L) / 100L;
        return value > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) value;
    }

    /** 消音后响度（假设处于开阔地）：{@code silenced ? ceil(raw × 50%) : raw}；原始值非正时返回 0。 */
    public static int postSilencer(int rawLoudness, boolean silenced) {
        return postSilencer(rawLoudness, silenced, true);
    }

    /**
     * 消音后响度（批次 0102b · Q2）：仅当 {@code silenced && openAir} 时折半向上取整；
     * 室内（{@code !openAir}）消音不减响度，原样返回。原始值非正时返回 0。
     */
    public static int postSilencer(int loudness, boolean silenced, boolean openAir) {
        if (loudness <= 0) {
            return 0;
        }
        if (!silenced || !openAir) {
            return loudness;
        }
        return (int) (((long) loudness + 1L) / 2L);
    }

    /** 实际生效半径（100% 倍率且开阔地的向后兼容重载）：先消音折半，再封顶 {@link #MAX_LOUDNESS_RADIUS}。 */
    public static int effectiveRadius(int rawLoudness, boolean silenced) {
        return effectiveRadius(rawLoudness, 100, silenced, true);
    }

    /**
     * 实际生效半径（批次 0102b · Q2 + Q4）：先按全局百分比缩放原始响度（ceil），再仅在开阔地按消音折半（ceil），
     * 最后封顶 {@link #MAX_LOUDNESS_RADIUS}（128 格）。
     */
    public static int effectiveRadius(int rawLoudness, int loudnessPercent, boolean silenced, boolean openAir) {
        int scaled = scaledRawLoudness(rawLoudness, loudnessPercent);
        return Math.min(postSilencer(scaled, silenced, openAir), MAX_LOUDNESS_RADIUS);
    }

    /**
     * 这一发是否触发「最近 1 只未敌对中立生物变敌对」（100% 倍率且开阔地的向后兼容重载）：
     * {@code !silenced && postSilencer > 128}（等价于未装消音且原始响度 &gt; 128；等于 128 不触发）。
     */
    public static boolean triggersNearestNeutralAggro(int rawLoudness, boolean silenced) {
        return triggersNearestNeutralAggro(rawLoudness, 100, silenced, true);
    }

    /**
     * 这一发是否触发「最近 1 只未敌对中立生物变敌对」（批次 0102b · Q2 + Q4）：
     * 先按全局百分比缩放原始响度，要求缩放后严格 {@code > 128}；仅在开阔地时消音器能压制此项，
     * 室内消音器不生效（是否允许跨结构影响另由结构隔离门控控制）。
     */
    public static boolean triggersNearestNeutralAggro(int rawLoudness, int loudnessPercent,
                                                      boolean silenced, boolean openAir) {
        int scaled = scaledRawLoudness(rawLoudness, loudnessPercent);
        if (scaled <= MAX_LOUDNESS_RADIUS) {
            return false;
        }
        boolean effectiveSilenced = silenced && openAir;
        return !effectiveSilenced;
    }

    /** 标签路径是否指向火药：包含 {@code gunpowder}（大小写不敏感），如 {@code gunpowder} / {@code gunpowders}。 */
    public static boolean isGunpowderTagPath(String tagPath) {
        return tagPath != null && tagPath.toLowerCase(Locale.ROOT).contains(GUNPOWDER_TAG_MARKER);
    }

    /**
     * 单个配方材料的火药计数：物品匹配（{@code ingredient.test(gunpowder)}）命中直接计入；
     * 否则只要任一标签路径含 {@code gunpowder} 也计入——这样即使标签是空的（如整合包内的
     * {@code #forge:gunpowder} 无任何定义、物品测试恒 false）也能按标签名识别。
     * 材料数量非正时返回 0。
     */
    public static int gunpowderUnits(int materialCount, boolean matchesGunpowderItem,
                                     Iterable<String> tagPaths) {
        if (materialCount <= 0) {
            return 0;
        }
        if (matchesGunpowderItem) {
            return materialCount;
        }
        if (tagPaths != null) {
            for (String path : tagPaths) {
                if (isGunpowderTagPath(path)) {
                    return materialCount;
                }
            }
        }
        return 0;
    }

    /** 同配方多个火药材料求和（负值按 0）。 */
    public static int totalGunpowder(int... contributions) {
        if (contributions == null) {
            return 0;
        }
        int total = 0;
        for (int value : contributions) {
            if (value > 0) {
                total += value;
            }
        }
        return total;
    }

    /** 同一弹药有多条配方时的合并规则：取最大响度（更响的那条配方说了算）。 */
    public static int mergeRecipeLoudness(int existing, int candidate) {
        return Math.max(Math.max(0, existing), Math.max(0, candidate));
    }
}