package dimblend.experience.compat.multimeter;

/**
 * 万用表日历的纯规则表（无 MC 客户端类型、无 Serene Seasons 类型，服务端可安全加载）。
 *
 * <p>Serene Seasons 的日历贴图族有两套：</p>
 * <ul>
 *   <li><b>温带</b>：{@code Season.SubSeason.ordinal()} 0..11 →
 *       {@code textures/item/calendar_00..11.png}，与
 *       {@code SeasonTime#getSubSeason()} 的 {@code time / subSeasonDuration % 12} 一一对应。</li>
 *   <li><b>热带</b>：不是 {@code Season.TropicalSeason.ordinal()}（{@code SeasonTime#getTropicalSeason}
 *       的偏移不同），而是发行包 {@code assets/sereneseasons/models/item/calendar.json} 的
 *       {@code seasontype=1.0} 分档表：以同一个 12 档 time 为索引，依次落到
 *       {@code tropical_calendar_01,02,02,03,03,04,04,05,05,00,00,01}。这里逐项钉死，
 *       任何"顺手用 ordinal"的改动都会在单测和 GameTest 里红。</li>
 * </ul>
 *
 * <p>循环口径：{@code seasonCycleTicks} 先按一圈取正模（存档被旧配置超写、或 {@code
 * SeasonSavedData#load} 允许等于一圈的边界值），再 {@code floor(ticks / subSeasonDuration)}
 * 定档。数据不可读/配置非法时返回 {@link #NO_FRAME}，由调用方隐藏日历，绝不猜成春季。</p>
 */
public final class MultimeterCalendarRules {

    /** 无效/未读到的哨兵值；两族都不合法，双端用它表示"清空日历"。 */
    public static final int NO_FRAME = -1;

    /** 温带 12 档：calendar_00..11.png。 */
    public static final int TEMPERATE_FRAME_COUNT = 12;

    /** 热带 6 档：tropical_calendar_00..05.png。 */
    public static final int TROPICAL_FRAME_COUNT = 6;

    /**
     * 热带贴图表，索引是温带 12 档（{@code time * 12}），值是
     * {@code tropical_calendar_XX.png} 的编号。逐项对应 Serene Seasons 10.1.0.3 的
     * {@code models/item/calendar.json}，**不是** {@code TropicalSeason.ordinal()}。
     */
    private static final int[] TROPICAL_BY_TEMPERATE = {1, 2, 2, 3, 3, 4, 4, 5, 5, 0, 0, 1};

    /** 季节数据源：玩家维度还是主世界回退。 */
    public enum SeasonSource {
        PLAYER_DIMENSION,
        OVERWORLD
    }

    /** 图族对应的合法帧数（温带 12、热带 6）。 */
    public static int frameCount(boolean tropical) {
        return tropical ? TROPICAL_FRAME_COUNT : TEMPERATE_FRAME_COUNT;
    }

    /** 帧号是否属于该图族；{@link #NO_FRAME} 永远不合法。 */
    public static boolean isValidFrame(boolean tropical, int frame) {
        return frame >= 0 && frame < frameCount(tropical);
    }

    /** 越界/负值一律降到 {@link #NO_FRAME}（不夹取，避免坏包伪装成某个真实档位）。 */
    public static int sanitizeFrame(boolean tropical, int frame) {
        return isValidFrame(tropical, frame) ? frame : NO_FRAME;
    }

    /** 把任意 cycle tick 归一到 {@code [0, cycleDuration)}：负值按 0，超出一圈按正模回绕。 */
    public static int normalizeCycleTicks(long seasonCycleTicks, int cycleDuration) {
        if (cycleDuration <= 0) {
            return 0;
        }
        long normalized = seasonCycleTicks % cycleDuration;
        if (normalized < 0L) {
            normalized += cycleDuration;
        }
        return (int) normalized;
    }

    /**
     * 温带档位：{@code floor(ticks / subSeasonDuration) mod 12}。与 Serene Seasons
     * {@code SeasonTime#getSubSeason} 同口径（它用 int 除法 + {@code % 12}，非负输入等价）。
     * 子季节时长非法时返回 {@link #NO_FRAME}；负 tick（坏存档）按 0 处理。
     */
    public static int temperateFrame(int seasonCycleTicks, int subSeasonDuration) {
        if (subSeasonDuration <= 0) {
            return NO_FRAME;
        }
        int ticks = Math.max(0, seasonCycleTicks);
        long cycle = (long) subSeasonDuration * TEMPERATE_FRAME_COUNT;
        if (cycle <= Integer.MAX_VALUE) {
            // 常规配置：先归一到 [0, 一圈)，再按子季节定档。
            return normalizeCycleTicks(ticks, (int) cycle) / subSeasonDuration;
        }
        // 极端配置（dayDuration × subSeasonDuration × 12 溢出 int）：long 除法 + 正模，语义相同且不溢出。
        return (int) (ticks / (long) subSeasonDuration % TEMPERATE_FRAME_COUNT);
    }

    /** 热带档位：由温带 12 档查表到 6 张图；越界返回 {@link #NO_FRAME}。 */
    public static int tropicalFrame(int temperateFrame) {
        if (temperateFrame < 0 || temperateFrame >= TEMPERATE_FRAME_COUNT) {
            return NO_FRAME;
        }
        return TROPICAL_BY_TEMPERATE[temperateFrame];
    }

    /**
     * 唯一的"季节读数 → 帧号"入口。{@code seasonCycleTicks} 取维度自己的
     * {@code SeasonSavedData.seasonCycleTicks}（或白名单维度的 {@code ISeasonState#getSeasonCycleTicks}）。
     */
    public static int frameOf(boolean tropical, int seasonCycleTicks, int subSeasonDuration) {
        int temperate = temperateFrame(seasonCycleTicks, subSeasonDuration);
        if (temperate == NO_FRAME) {
            return NO_FRAME;
        }
        return tropical ? tropicalFrame(temperate) : temperate;
    }

    /**
     * 季节源选择：玩家维度白名单命中，或非白名单但已有既存 {@code seasons} 数据时读玩家维度；
     * 否则回退主世界（主世界也读不到时由调用方按 {@link #NO_FRAME} 隐藏日历）。
     */
    public static SeasonSource selectSource(boolean playerDimensionActive) {
        return playerDimensionActive ? SeasonSource.PLAYER_DIMENSION : SeasonSource.OVERWORLD;
    }

    /** 贴图名（不含命名空间与目录），例如 {@code calendar_07} / {@code tropical_calendar_03}。非法帧返回 {@code null}。 */
    public static String textureName(boolean tropical, int frame) {
        if (!isValidFrame(tropical, frame)) {
            return null;
        }
        return String.format(tropical ? "tropical_calendar_%02d" : "calendar_%02d", frame);
    }

    /**
     * HUD blit 用的完整资源路径（相对 {@code assets/sereneseasons/}），例如
     * {@code textures/item/calendar_07.png}。非法帧返回 {@code null}。
     */
    public static String texturePath(boolean tropical, int frame) {
        String name = textureName(tropical, frame);
        return name == null ? null : "textures/item/" + name + ".png";
    }

    private MultimeterCalendarRules() {
    }
}
