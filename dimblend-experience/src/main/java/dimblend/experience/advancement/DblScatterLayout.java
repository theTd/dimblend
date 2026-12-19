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
 * 19 个子项不再分环，全部散在同一条环带上（半径 1.4–6.2，不占 {@code (0,0)}），中心留给 root；
 * 环带向中心收拢，让整团成就紧凑地聚在 {@code (0,0)} 周围。</p>
 *
 * <p>{@link #computeLayout(Collection, long)} 对同一组 id 与同一个 seed 完全确定：
 * 先按 id 字符串排序，再用 {@link Random} 打乱候选格，最后贪心取互相间隔足够远的格子，
 * 不够时才回退到剩余格子——散开的云团比挤在一角好看，且每次开界面可以换一个 seed。</p>
 */
public final class DblScatterLayout {
    public record GridPos(int x, int y) {
    }

    public static final double MIN_RADIUS = 1.4D;
    public static final double MAX_RADIUS = 6.2D;
    public static final double MIN_SPACING = 2.1D;

    /** 单个成就瓦片的像素尺寸（与 {@code AdvancementWidget} 的 x*28 / y*27 落点一致）。 */
    public static final int TILE_WIDTH = 28;
    public static final int TILE_HEIGHT = 27;
    /** 原版 {@code AdvancementTab} 内容视口 234×113。 */
    public static final int VIEW_WIDTH = 234;
    public static final int VIEW_HEIGHT = 113;
    /** 首次打开时把格子原点 (0,0) 放到视口中心所需的 scrollX / scrollY。 */
    public static final double CENTER_SCROLL_X = VIEW_WIDTH / 2.0D;
    public static final double CENTER_SCROLL_Y = VIEW_HEIGHT / 2.0D;

    private static final double RADIUS_EPSILON = 1.0E-9D;

    private static final List<GridPos> CELLS = ringCells(MIN_RADIUS, MAX_RADIUS);

    /**
     * 整条环带的固定像素外接框（世界坐标，原点 = 格子 (0,0) 的瓦片左上角）：
     * 全部候选格瓦片的并集，不随当前已解锁子项的多少变化，供客户端滚动钳制使用。
     */
    public static final int CONTENT_MIN_X;
    public static final int CONTENT_MAX_X;
    public static final int CONTENT_MIN_Y;
    public static final int CONTENT_MAX_Y;

    static {
        int minX = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        for (GridPos cell : CELLS) {
            minX = Math.min(minX, cell.x());
            maxX = Math.max(maxX, cell.x());
            minY = Math.min(minY, cell.y());
            maxY = Math.max(maxY, cell.y());
        }
        CONTENT_MIN_X = minX * TILE_WIDTH;
        CONTENT_MAX_X = maxX * TILE_WIDTH + TILE_WIDTH;
        CONTENT_MIN_Y = minY * TILE_HEIGHT;
        CONTENT_MAX_Y = maxY * TILE_HEIGHT + TILE_HEIGHT;
    }

    private DblScatterLayout() {
    }

    public static Map<ResourceLocation, GridPos> computeLayout(Collection<ResourceLocation> childIds, long seed) {
        List<ResourceLocation> sorted = new ArrayList<>(childIds);
        sorted.sort(Comparator.comparing(ResourceLocation::toString));
        if (sorted.isEmpty()) {
            return Collections.emptyMap();
        }

        Random random = new Random(seed);
        List<GridPos> candidates = new ArrayList<>(CELLS);
        Collections.shuffle(candidates, random);
        List<GridPos> picked = pickSpread(candidates, sorted.size(), MIN_SPACING);
        Map<ResourceLocation, GridPos> layout = new LinkedHashMap<>(sorted.size() * 2);
        for (int i = 0; i < sorted.size(); i++) {
            layout.put(sorted.get(i), picked.get(i));
        }
        return Collections.unmodifiableMap(layout);
    }

    /** 环带的全部候选格子，顺序固定（先按 y 再按 x），便于复现。 */
    public static List<GridPos> cells() {
        return CELLS;
    }

    public static double radius(GridPos pos) {
        return Math.sqrt((double) pos.x() * pos.x() + (double) pos.y() * pos.y());
    }

    public static boolean inBand(GridPos pos) {
        double radius = radius(pos);
        return radius >= MIN_RADIUS - RADIUS_EPSILON && radius <= MAX_RADIUS + RADIUS_EPSILON;
    }

    /** 固定外接框允许的最小 scrollX：拖动到最右端时外接框右缘正好贴住视口右缘。 */
    public static double minScrollX() {
        return VIEW_WIDTH - (double) CONTENT_MAX_X;
    }

    /** 固定外接框允许的最大 scrollX：拖动到最左端时外接框左缘正好贴住视口左缘。 */
    public static double maxScrollX() {
        return -(double) CONTENT_MIN_X;
    }

    /** 固定外接框允许的最小 scrollY：拖动到最下端时外接框下缘正好贴住视口下缘。 */
    public static double minScrollY() {
        return VIEW_HEIGHT - (double) CONTENT_MAX_Y;
    }

    /** 固定外接框允许的最大 scrollY：拖动到最上端时外接框上缘正好贴住视口上缘。 */
    public static double maxScrollY() {
        return -(double) CONTENT_MIN_Y;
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