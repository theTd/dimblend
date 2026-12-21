package dimblend.experience.client.advancement;

/**
 * 由 {@code AdvancementTabFocusMixin} 实现的鸭子接口：
 * 让指南页签把视口滚动到指定卡片居中。
 */
public interface GuideFocusableTab {
    /**
     * 把页签视口居中到卡片（widget 坐标）并把 {@code centered} 置 true，
     * 防止原版 {@code drawContents} 首次绘制把 scroll 重置回外接框中心。
     */
    void dimblend$centerOn(int widgetX, int widgetY);
}