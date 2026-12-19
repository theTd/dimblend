package dimblend.experience.compat.tacz;

import java.util.Locale;

/**
 * TaCZ 弹药「响度等级」纯函数规则（批次 1220，Q7 = {@code raw_tooltip_half_then_cap}）。
 *
 * <p>玩家口径：</p>
 * <ul>
 *   <li>每种子弹的响度 = {@code ceil(((火药数量 × 10) / 产物数量) × 64)}，即
 *       {@code ceil(640 × 火药数量 / 产物数量)}；验算：{@code .45}（2 / 30）= 43、
 *       {@code .308}（10 / 60）= 107、{@code .50BMG}（20 / 24）= 534、
 *       {@code 12g}（6 / 18）= 214、{@code rpg_rocket}（12 / 3）= 2560。</li>
 *   <li>消音器让响度 ×50%，向上取整；然后封顶 128 格（先折半、再封顶）。</li>
 *   <li>只有「未装消音器且折半后仍 &gt; 128」（即原始响度 &gt; 128）的每一发，才会让 128 格内
 *       距离开枪玩家最近的 1 只未敌对中立生物变为敌对。</li>
 *   <li>无配方或火药数为 0 的弹药（如 {@code create_armorer:melee_weapon}）响度为 0：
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
    /** 响度 &gt; 128 时，寻找「最近 1 只未敌对中立生物」的搜索半径（格）。 */
    public static final double NEUTRAL_AGGRO_SEARCH_RADIUS = 128.0D;
    /** 火药标签识别标记：标签路径包含该子串即视为火药（覆盖 {@code c:gunpowders} 与空的 {@code forge:gunpowder}）。 */
    public static final String GUNPOWDER_TAG_MARKER = "gunpowder";

    private TaczAmmoLoudnessRules() {
    }

    /**
     * 原始响度（未计消音）：{@code ceil(((gunpowderCount × 10) / outputCount) × 64)}。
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

    /** 消音后响度：{@code silenced ? ceil(raw × 50%) : raw}；原始值非正时返回 0。 */
    public static int postSilencer(int rawLoudness, boolean silenced) {
        if (rawLoudness <= 0) {
            return 0;
        }
        if (!silenced) {
            return rawLoudness;
        }
        return (int) Math.ceil(rawLoudness * SILENCER_MULTIPLIER);
    }

    /** 实际生效半径：先算消音折半（ceil），再封顶 {@link #MAX_LOUDNESS_RADIUS}。 */
    public static int effectiveRadius(int rawLoudness, boolean silenced) {
        return Math.min(postSilencer(rawLoudness, silenced), MAX_LOUDNESS_RADIUS);
    }

    /**
     * 这一发是否触发「最近 1 只未敌对中立生物变敌对」：
     * {@code !silenced && postSilencer > 128}（等价于未装消音且原始响度 &gt; 128；等于 128 不触发）。
     */
    public static boolean triggersNearestNeutralAggro(int rawLoudness, boolean silenced) {
        return !silenced && postSilencer(rawLoudness, silenced) > MAX_LOUDNESS_RADIUS;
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