package dimblend.experience.advancement;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.resources.ResourceLocation;

/**
 * DBL 成就树的散点格子布局（纯几何，无任何客户端类依赖，单测可直接跑）。
 *
 * <p>每个格子是一个成就单位 = 28×27 px，因此只要 {@code (gx, gy)} 互不相同，图标就绝不会重叠。
 * 三个环带互不相交（内环 1.0–3.1、中环 4.0–6.8、外环 7.8–10.8），既保证层次感，也天然保证
 * 跨环不重叠。</p>
 *
 * <p>{@link #computeLayout(Collection, long)} 对同一组 id 与同一个 seed 完全确定：
 * 先按 id 字符串排序，再用 {@link Random} 打乱候选格，最后贪心取互相间隔足够远的格子，
 * 不够时才回退到剩余格子——散开的云团比挤在一角好看，且每次开界面可以换一个 seed。</p>
 */
public final class DblScatterLayout {
    public record GridPos(int x, int y) {
    }

    public static final double INNER_MIN_RADIUS = 1.0D;
    public static final double INNER_MAX_RADIUS = 3.1D;
    public static final double MIDDLE_MIN_RADIUS = 4.0D;
    public static final double MIDDLE_MAX_RADIUS = 6.8D;
    public static final double OUTER_MIN_RADIUS = 7.8D;
    public static final double OUTER_MAX_RADIUS = 10.8D;

    private static final double RADIUS_EPSILON = 1.0E-9D;
    private static final double INNER_MIN_SPACING = 2.0D;
    private static final double MIDDLE_MIN_SPACING = 2.4D;
    private static final double OUTER_MIN_SPACING = 2.6D;

    private static final List<GridPos> INNER_CELLS = ringCells(INNER_MIN_RADIUS, INNER_MAX_RADIUS);
    private static final List<GridPos> MIDDLE_CELLS = ringCells(MIDDLE_MIN_RADIUS, MIDDLE_MAX_RADIUS);
    private static final List<GridPos> OUTER_CELLS = ringCells(OUTER_MIN_RADIUS, OUTER_MAX_RADIUS);

    private DblScatterLayout() {
    }

    public static Map<ResourceLocation, GridPos> computeLayout(Collection<ResourceLocation> childIds, long seed) {
        List<ResourceLocation> sorted = new ArrayList<>(childIds);
        sorted.sort(Comparator.comparing(ResourceLocation::toString));

        Random random = new Random(seed);
        Map<ResourceLocation, GridPos> layout = new LinkedHashMap<>(sorted.size() * 2);
        for (DblAdvancements.Tier tier : DblAdvancements.Tier.values()) {
            List<ResourceLocation> tierIds = new ArrayList<>();
            for (ResourceLocation id : sorted) {
                if (DblAdvancements.tierOf(id) == tier) {
                    tierIds.add(id);
                }
            }
            if (tierIds.isEmpty()) {
                continue;
            }
            List<GridPos> candidates = new ArrayList<>(cellsFor(tier));
            Collections.shuffle(candidates, random);
            List<GridPos> picked = pickSpread(candidates, tierIds.size(), spacingFor(tier));
            for (int i = 0; i < tierIds.size(); i++) {
                layout.put(tierIds.get(i), picked.get(i));
            }
        }
        return Collections.unmodifiableMap(layout);
    }

    /** 该环带的全部候选格子，顺序固定（先按 y 再按 x），便于复现。 */
    public static List<GridPos> cellsFor(DblAdvancements.Tier tier) {
        return switch (tier) {
            case INNER -> INNER_CELLS;
            case MIDDLE -> MIDDLE_CELLS;
            case OUTER -> OUTER_CELLS;
        };
    }

    public static double minRadius(DblAdvancements.Tier tier) {
        return switch (tier) {
            case INNER -> INNER_MIN_RADIUS;
            case MIDDLE -> MIDDLE_MIN_RADIUS;
            case OUTER -> OUTER_MIN_RADIUS;
        };
    }

    public static double maxRadius(DblAdvancements.Tier tier) {
        return switch (tier) {
            case INNER -> INNER_MAX_RADIUS;
            case MIDDLE -> MIDDLE_MAX_RADIUS;
            case OUTER -> OUTER_MAX_RADIUS;
        };
    }

    public static double radius(GridPos pos) {
        return Math.sqrt((double) pos.x() * pos.x() + (double) pos.y() * pos.y());
    }

    public static boolean inBand(DblAdvancements.Tier tier, GridPos pos) {
        double radius = radius(pos);
        return radius >= minRadius(tier) - RADIUS_EPSILON && radius <= maxRadius(tier) + RADIUS_EPSILON;
    }

    private static double spacingFor(DblAdvancements.Tier tier) {
        return switch (tier) {
            case INNER -> INNER_MIN_SPACING;
            case MIDDLE -> MIDDLE_MIN_SPACING;
            case OUTER -> OUTER_MIN_SPACING;
        };
    }

    private static List<GridPos> ringCells(double minRadius, double maxRadius) {
        int limit = (int) Math.ceil(maxRadius);
        List<GridPos> cells = new ArrayList<>();
        for (int x = -limit; x <= limit; x++) {
            for (int y = -limit; y <= limit; y++) {
                if (x == 0 && y == 0) {
                    continue;
                }
                double radius = Math.sqrt((double) x * x + (double) y * y);
                if (radius >= minRadius - RADIUS_EPSILON && radius <= maxRadius + RADIUS_EPSILON) {
                    cells.add(new GridPos(x, y));
                }
            }
        }
        // 纯整数排序：不依赖 Math.atan2 的跨平台 ulp 差异，给定 seed 的洗牌结果稳定。
        cells.sort(Comparator.comparingInt(GridPos::y).thenComparingInt(GridPos::x));
        return List.copyOf(cells);
    }

    private static List<GridPos> pickSpread(List<GridPos> candidates, int count, double minSpacing) {
        List<GridPos> picked = new ArrayList<>(count);
        for (GridPos candidate : candidates) {
            if (picked.size() >= count) {
                break;
            }
            if (isFarEnough(candidate, picked, minSpacing)) {
                picked.add(candidate);
            }
        }
        if (picked.size() < count) {
            // 间隔要求太苛刻时退回「任意未用格子」，保证数量与唯一性。
            for (GridPos candidate : candidates) {
                if (picked.size() >= count) {
                    break;
                }
                if (!picked.contains(candidate)) {
                    picked.add(candidate);
                }
            }
        }
        if (picked.size() < count) {
            throw new IllegalStateException("Ring only has " + candidates.size()
                    + " cells but " + count + " advancements need a slot");
        }
        return picked;
    }

    private static boolean isFarEnough(GridPos candidate, List<GridPos> picked, double minSpacing) {
        for (GridPos other : picked) {
            double dx = candidate.x() - other.x();
            double dy = candidate.y() - other.y();
            if (Math.sqrt(dx * dx + dy * dy) < minSpacing - RADIUS_EPSILON) {
                return false;
            }
        }
        return true;
    }
}
