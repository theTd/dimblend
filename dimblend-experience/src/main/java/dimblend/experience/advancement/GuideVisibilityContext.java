package dimblend.experience.advancement;

/**
 * 指南成就树服务端可见性上下文与纯判定函数（Batch 0101）：
 * <ul>
 *   <li>支持单个指南卡片标记 {@code hidden: true}（如「远行限制II」：未达成前不可见，达成后揭示）；</li>
 *   <li>支持跨页签前置解锁的卡片（如列车第 8 排 4 卡：仅在完成「威胁-龙息」后以未完成状态出现在列车页）。</li>
 * </ul>
 *
 * <p>上下文经 {@code PlayerAdvancementsDblMixin} 在 {@code updateTreeVisibility} 周围以
 * {@code try/finally} 压栈与还原，服务端主线程零串扰。</p>
 */
public final class GuideVisibilityContext {

    private static final ThreadLocal<Boolean> DRAGON_BREATH_DONE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private GuideVisibilityContext() {
    }

    public static boolean currentDragonBreathDone() {
        return Boolean.TRUE.equals(DRAGON_BREATH_DONE.get());
    }

    public static boolean swapDragonBreathDone(boolean done) {
        boolean previous = currentDragonBreathDone();
        DRAGON_BREATH_DONE.set(done);
        return previous;
    }

    public static void restoreDragonBreathDone(boolean previous) {
        if (previous) {
            DRAGON_BREATH_DONE.set(Boolean.TRUE);
        } else {
            DRAGON_BREATH_DONE.remove();
        }
    }

    /**
     * 指南页签内单个节点的可见性纯规则（单测可直接全覆盖）。
     */
    public static boolean isGuideNodeVisible(boolean hasDisplay, boolean isGuideRoot, boolean isHidden,
            boolean isDone, boolean isDragonBreathGated, boolean dragonBreathDone) {
        if (!hasDisplay) {
            return false;
        }
        if (isGuideRoot) {
            return true;
        }
        if (isDragonBreathGated) {
            return dragonBreathDone;
        }
        if (isHidden) {
            return isDone;
        }
        return true;
    }
}
