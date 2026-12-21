package dimblend.experience.client.advancement;

/**
 * 指南成就界面导览的纯数学核心（不依赖 Minecraft 客户端类型，单测可直接调用）：
 * <ul>
 *   <li>成就窗口内容视口几何与「把卡片居中到视口」的滚动目标 {@code scrollX / scrollY}；</li>
 *   <li>高亮脉冲透明度曲线（自动巡览当前卡片的亮金框 / 等待悬停确认的高亮环）；</li>
 *   <li>顶部右侧只读「自动巡览 x/N」徽标的布局。</li>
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
    /** 高亮金（0xF6D77A）：自动巡览角标 / 等待悬停确认的高亮环。 */
    public static final int GOLD_HIGH_RGB = 0xF6D77A;
    /** 等待悬停确认的角标亮色（0xFFE9A8）：比巡览中的金色更亮、更醒目。 */
    public static final int AWAITING_MARKER_RGB = 0xFFE9A8;

    /** 顶部右侧「自动巡览 x/N」只读徽标：高度 / 左右内边距 / 距窗口右、顶边缘间距（像素）。 */
    public static final int TOUR_BADGE_HEIGHT = 13;
    public static final int TOUR_BADGE_PADDING_X = 5;
    public static final int TOUR_BADGE_EDGE_RIGHT = 5;
    public static final int TOUR_BADGE_EDGE_TOP = 3;

    private GuideAdvancementFocusMath() {
    }

    /** 滚动目标（{@code scrollX}, {@code scrollY}，单位：像素）。 */
    public record Scroll(double x, double y) {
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

    /** 自动巡览当前卡片的脉冲金框透明度（150..255，周期 1.2 秒）。 */
    public static int currentHighlightAlpha(long nowMs) {
        return pulseAlpha(nowMs, 150, 255);
    }

    /** 等待悬停确认的高亮环/角标脉冲透明度（170..255，始终明亮醒目）。 */
    public static int awaitingHighlightAlpha(long nowMs) {
        return pulseAlpha(nowMs, 170, 255);
    }

    /** 把 0xRRGGBB 的 RGB 基色加上 alpha 合成 0xAARRGGBB。 */
    public static int withAlpha(int rgb, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    /** 顶部右侧只读巡览徽标在屏幕像素坐标下的布局。 */
    public record BadgeLayout(int x, int y, int width, int height) {
    }

    /**
     * 「自动巡览 x/N」徽标：右对齐贴在成就窗口头部右侧（与旧步进条同区域，只读不拦截点击）。
     *
     * @param guiLeft   窗口左边缘屏幕像素（{@code (width - 252) / 2}）
     * @param guiTop    窗口上边缘屏幕像素（{@code (height - 140) / 2}）
     * @param textWidth 徽标文本宽度（{@code font.width(label)}）
     */
    public static BadgeLayout tourBadgeLayout(int guiLeft, int guiTop, int textWidth) {
        int width = TOUR_BADGE_PADDING_X * 2 + Math.max(0, textWidth);
        int x = guiLeft + WINDOW_WIDTH - TOUR_BADGE_EDGE_RIGHT - width;
        int y = guiTop + TOUR_BADGE_EDGE_TOP;
        return new BadgeLayout(x, y, width, TOUR_BADGE_HEIGHT);
    }
}