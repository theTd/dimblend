package dimblend.experience.client.advancement;

/**
 * 指南成就界面聚焦 / 悬停高亮 / 页签未读标记的纯数学核心（不依赖 Minecraft 客户端类型，单测可直接调用）：
 * <ul>
 *   <li>成就窗口内容视口几何与「把卡片居中到视口」的滚动目标 {@code scrollX / scrollY}；</li>
 *   <li>高亮脉冲透明度曲线（等待悬停确认的高亮环 / 页签未读角标的脉动）；</li>
 *   <li>第一页（ABOVE 槽位）页签右上角未读标记的几何与配色（不引用包私有的 {@code AdvancementTabType}）。</li>
 * </ul>
 *
 * <p>原版 {@code AdvancementsScreen}：窗口 252×140，内容视口在窗口内 (9, 18)，尺寸 234×113；
 * {@code AdvancementTab.drawContents} 以视口中心 {@code (117, 56)} 为原点、
 * 按 {@code -floor(scrollX), -floor(scrollY)} 平移绘制 widget；{@code AdvancementWidget.draw} 把图标画在
 * {@code (x+3, y)} 起的 26×26 框内，中心偏移 / 图标中心在 widget 坐标的 {@code (+16, +13)}。
 * 要让目标卡片落在视口正中央：</p>
 * <pre>
 *   scrollX = 117 - widgetX - 16
 *   scrollY = 56  - widgetY - 13
 * </pre>
 */
public final class GuideAdvancementFocusMath {

    public static final int WINDOW_WIDTH = 252;
    public static final int WINDOW_HEIGHT = 140;
    public static final int VIEWPORT_LEFT = 9;
    public static final int VIEWPORT_TOP = 18;
    public static final int VIEWPORT_WIDTH = 234;
    public static final int VIEWPORT_HEIGHT = 113;
    /** 内容视口中心（原版 {@code AdvancementTab.drawContents} 的固定原点 117 / 56）。 */
    public static final float VIEWPORT_CENTER_X = 117.0F;
    public static final float VIEWPORT_CENTER_Y = 56.0F;

    /** widget 图标中心相对 widget 左上角的偏移：x 从框左 3px 起宽 26（中心 3+13=16），y 高 26（中心 13）。 */
    public static final int WIDGET_CENTER_X = 16;
    public static final int WIDGET_CENTER_Y = 13;

    /** 脉冲周期（毫秒）：1.2 秒一个完整呼吸。 */
    public static final long PULSE_PERIOD_MS = 1200L;

    /** 金色基线（R<<16 | G<<8 | B），与指南 HUD 金色一致（0xE2B44A）。 */
    public static final int GOLD_RGB = 0xE2B44A;
    /** 高亮金（0xF6D77A）：等待悬停确认的高亮环。 */
    public static final int GOLD_HIGH_RGB = 0xF6D77A;
    /** 等待悬停确认的角标亮色（0xFFE9A8）：比金色更亮、更醒目。 */
    public static final int AWAITING_MARKER_RGB = 0xFFE9A8;

    /**
     * 顶部页签（原版 {@code AdvancementTabType.ABOVE}，槽位 0..7）外框几何（相对成就窗口左上角）：
     * 尺寸 28×32，槽位步进 32px（28 + 4 间距），顶边在窗口上方 28px（{@code -32 + 4}）。
     * 第一页（page 0）的 5 个指南页签恒占槽位 0..4。
     */
    public static final int TAB_ABOVE_WIDTH = 28;
    public static final int TAB_ABOVE_HEIGHT = 32;
    public static final int TAB_ABOVE_STRIDE = 32;
    public static final int TAB_ABOVE_TOP = -28;
    /** ABOVE 槽位数量（原版最多 8 个；超出的页签落在 BELOW / LEFT / RIGHT 槽位）。 */
    public static final int TAB_ABOVE_MAX_SLOTS = 8;

    /** 页签中间 16×16 物品图标相对页签外框的偏移（ABOVE：+6, +9）。 */
    public static final int TAB_ABOVE_ICON_X = 6;
    public static final int TAB_ABOVE_ICON_Y = 9;
    public static final int TAB_ICON_SIZE = 16;

    /** 页签未读角标：外接框边长 / 距页签右缘与顶缘的内收间距（像素）。 */
    public static final int TAB_UNREAD_MARKER_SIZE = 7;
    public static final int TAB_UNREAD_MARKER_EDGE_RIGHT = 2;
    public static final int TAB_UNREAD_MARKER_EDGE_TOP = 2;

    /** 页签未读标记配色（与 GuideUnreadHud 的 +N 琥珀金徽标统一）：琥珀底 / 亮金高光 / 深色 1px 描边。 */
    public static final int TAB_UNREAD_MARKER_FILL_RGB = 0xE8A828;
    public static final int TAB_UNREAD_MARKER_HIGHLIGHT_RGB = 0xF6D77A;
    public static final int TAB_UNREAD_MARKER_BORDER_RGB = 0x1B1208;

    private GuideAdvancementFocusMath() {
    }

    /** 滚动目标（{@code scrollX}, {@code scrollY}，单位：像素）。 */
    public record Scroll(double x, double y) {
    }

    /** 页签右上角未读标记的外接框（屏幕像素坐标，{@code size × size}）。 */
    public record TabUnreadMarker(int x, int y, int size) {
        public int right() {
            return x + size;
        }

        public int bottom() {
            return y + size;
        }
    }

    /**
     * 让某个 widget 图标居中所需的目标 {@code scrollX}（原版以 {@code -floor(scrollX)} 平移）。
     */
    public static double centeredScrollX(double widgetX, int viewportWidth) {
        return widgetX + WIDGET_CENTER_X - (VIEWPORT_CENTER_X - viewportWidth / 2.0);
    }

    /**
     * 让某个 widget 图标居中所需的目标 {@code scrollY}。
     */
    public static double centeredScrollY(double widgetY, int viewportHeight) {
        return widgetY + WIDGET_CENTER_Y - (VIEWPORT_CENTER_Y - viewportHeight / 2.0);
    }

    /** 把 {@code scroll} 限制在 {@code [minScroll, maxScroll]}；若区间倒置（窗口比内容大）固定在 {@code minScroll}。 */
    public static double scroll(double scroll, double minScroll, double maxScroll) {
        if (maxScroll < minScroll) {
            return minScroll;
        }
        return Math.max(minScroll, Math.min(maxScroll, scroll));
    }

    /**
     * 聚焦范围上界（不超出原版上界 0）：{@code max(0, center - minX)}。
     * 页签内容整体位于原点右侧时保持 0；{@code minX < 0} 时允许正滚动把左上角卡片居中到视口中心。
     */
    public static double maxFocusScroll(double minX, double center) {
        return Math.max(0.0D, center - minX);
    }

    /**
     * 聚焦范围下界（不超出原版下界 0）：{@code min(0, center - maxX)}。
     * {@code maxX} 很小时保持 0；{@code maxX > center} 时允许负滚动把右下角卡片居中到视口中心。
     */
    public static double minFocusScroll(double maxX, double center) {
        return Math.min(0.0D, center - maxX);
    }

    /**
     * 目标滚动：把 widget 图标中心放到视口中心 {@code (117, 56)}，再钳进「聚焦范围」
     * {@code [117 - maxX, max(0, 117 - minX)]} × {@code [56 - maxY, max(0, 56 - minY)]}。
     * 聚焦范围覆盖整张页签的 {@code [minX, maxX] × [minY, maxY]} 外接框，因此合法卡片的目标恒在范围内，
     * 只有位于外接框之外的异常 widget 才会被钳到边界。
     */
    public static Scroll centeredScroll(double widgetX, double widgetY,
                                 double minX, double maxX, double minY, double maxY) {
        double targetX = VIEWPORT_CENTER_X - widgetX - WIDGET_CENTER_X;
        double targetY = VIEWPORT_CENTER_Y - widgetY - WIDGET_CENTER_Y;
        return scroll(targetX, targetY, 0.0D, 0.0D, minX, maxX, minY, maxY);
    }

    /**
     * 手动拖动 / 滚轮后的滚动位置：{@code (scrollX + dragX, scrollY + dragY)} 各自钳进聚焦范围。
     * 取代原版 {@code AdvancementTab.scroll} 的硬边界 {@code [-(maxX-117), 0]}——否则一旦把第 0 列居中成
     * 正滚动 {@code +101}，往左拖 1px 就会被原版钳回 0 而瞬移。
     */
    public static Scroll scroll(double scrollX, double scrollY, double dragX, double dragY,
                         double minX, double maxX, double minY, double maxY) {
        double x = scroll(scrollX + dragX,
                minFocusScroll(maxX, VIEWPORT_CENTER_X), maxFocusScroll(minX, VIEWPORT_CENTER_X));
        double y = scroll(scrollY + dragY,
                minFocusScroll(maxY, VIEWPORT_CENTER_Y), maxFocusScroll(minY, VIEWPORT_CENTER_Y));
        return new Scroll(x, y);
    }

    /** 脉冲相位 {@code [0, 1]}：0 → 暗，0.5 → 最亮，1 → 回到暗。 */
    public static float pulse(long nowMs) {
        double phase = Math.floorMod(nowMs, PULSE_PERIOD_MS) / (double) PULSE_PERIOD_MS;
        return (float) ((1.0D - Math.cos(2.0D * Math.PI * phase)) / 2.0D);
    }

    /** 把 {@code [0, 1]} 的脉冲相位映射到 {@code [minAlpha, maxAlpha]} 的整数透明度，并钳到 {@code [0, 255]}。 */
    public static int pulseAlpha(long nowMs, int minAlpha, int maxAlpha) {
        int value = (int) Math.round(minAlpha + (maxAlpha - minAlpha) * (double) pulse(nowMs));
        return Math.max(0, Math.min(255, value));
    }

    /** 等待悬停确认的高亮环 / 页签未读角标的脉冲透明度（170..255，始终明亮醒目）。 */
    public static int awaitingHighlightAlpha(long nowMs) {
        return pulseAlpha(nowMs, 170, 255);
    }

    /** 把 0xRRGGBB 的 RGB 基色加上 alpha 合成 0xAARRGGBB。 */
    public static int withAlpha(int rgb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /**
     * ABOVE 槽位页签（{@code index ∈ [0, 7]}，第一页指南页签恒在 0..4）右上角的未读标记外接框。
     *
     * <p>页签外框位于 {@code (guiLeft + 32 * index, guiTop - 28)} 尺寸 {@code 28 × 32}；标记贴页签右上角
     * 内收 {@link #TAB_UNREAD_MARKER_EDGE_RIGHT} / {@link #TAB_UNREAD_MARKER_EDGE_TOP} 像素，底边恰好停在
     * 中间 16×16 物品图标（{@code +6, +9}）顶边之上：不会遮挡图标，也不会越出页签外框。</p>
     *
     * @param guiLeft 窗口左边缘屏幕像素
     * @param guiTop  窗口上边缘屏幕像素
     * @param index   ABOVE 槽位下标（0..{@link #TAB_ABOVE_MAX_SLOTS} - 1）
     * @throws IllegalArgumentException {@code index} 不在 ABOVE 槽位范围内
     */
    public static TabUnreadMarker tabUnreadMarker(int guiLeft, int guiTop, int index) {
        if (index < 0 || index >= TAB_ABOVE_MAX_SLOTS) {
            throw new IllegalArgumentException("ABOVE tab slot out of range: " + index);
        }
        int tabX = guiLeft + TAB_ABOVE_STRIDE * index;
        int tabY = guiTop + TAB_ABOVE_TOP;
        int x = tabX + TAB_ABOVE_WIDTH - TAB_UNREAD_MARKER_EDGE_RIGHT - TAB_UNREAD_MARKER_SIZE;
        int y = tabY + TAB_UNREAD_MARKER_EDGE_TOP;
        return new TabUnreadMarker(x, y, TAB_UNREAD_MARKER_SIZE);
    }
}