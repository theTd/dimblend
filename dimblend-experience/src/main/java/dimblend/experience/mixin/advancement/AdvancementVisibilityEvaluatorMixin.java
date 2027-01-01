package dimblend.experience.mixin.advancement;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.GuideVisibilityContext;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.server.advancements.AdvancementVisibilityEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * DBL 成就树的可见性分流：页签常显，子项未解锁隐藏。
 *
 * <p>19 个子项在 JSON 里全部是 {@code challenge + hidden: true}，root 是永不完成的隐藏根。
 * 原版 {@code AdvancementVisibilityEvaluator} 对 hidden 的 root 先判 HIDE，于是整棵树连
 * root 都不会被 accept——页签根本不会出现。因此这里只对 DBL root 接管评估：
 * root 无条件按可见 accept（页签常显），其余节点严格按原版
 * {@code evaluateVisibilityRule}（done → SHOW；hidden → HIDE；否则 NO_CHANGE）与
 * {@code evaluateVisiblityForUnfinishedNode}（最近 3 层深度内看 SHOW/HIDE）逐节点走
 * {@code current.children()} 递归——未解锁的子项被隐藏，解锁的子项才点亮。</p>
 *
 * <p>指南页签（{@link GuideAdvancements#isInGuideTab(AdvancementNode)}）的 root 同样是
 * hidden + impossible 的隐藏根，仍沿用「有 display 即可见」的放行逻辑，否则 5 个指南页签
 * 会整体消失；原版成就树完全不受影响。</p>
 */
@Mixin(AdvancementVisibilityEvaluator.class)
public abstract class AdvancementVisibilityEvaluatorMixin {
    @Unique
    private static final int RULE_SHOW = 1;
    @Unique
    private static final int RULE_NO_CHANGE = 0;
    @Unique
    private static final int RULE_HIDE = -1;
    /** 评估栈容量：与原版 {@code ObjectArrayList} 栈同义，前 3 层是初始 NO_CHANGE 哨兵。 */
    @Unique
    private static final int RULE_STACK_CAPACITY = 256;

    @Inject(
            method = "evaluateVisibility(Lnet/minecraft/advancements/AdvancementNode;Ljava/util/function/Predicate;"
                    + "Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator$Output;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$evaluateDblRoot(AdvancementNode node, Predicate<AdvancementNode> done,
                                                 AdvancementVisibilityEvaluator.Output output, CallbackInfo ci) {
        if (DblAdvancements.isRoot(node)) {
            AdvancementNode root = node.root();
            dimblend$walk(root, 3, new int[RULE_STACK_CAPACITY], done, output, true);
            ci.cancel();
            return;
        }
        if (!GuideAdvancements.isInGuideTab(node)) {
            return;
        }
        boolean dragonBreathDone = GuideVisibilityContext.currentDragonBreathDone();
        Deque<AdvancementNode> stack = new ArrayDeque<>();
        stack.push(node.root());
        while (!stack.isEmpty()) {
            AdvancementNode current = stack.pop();
            Optional<DisplayInfo> display = current.advancement().display();
            boolean visible = GuideVisibilityContext.isGuideNodeVisible(
                    display.isPresent(),
                    GuideAdvancements.isGuideRoot(current),
                    display.isPresent() && display.get().isHidden(),
                    done.test(current),
                    GuideAdvancements.isDragonBreathGated(current.holder().id()),
                    dragonBreathDone);
            output.accept(current, visible);
            for (AdvancementNode child : current.children()) {
                stack.push(child);
            }
        }
        ci.cancel();
    }

    /**
     * 与原版 {@code evaluateVisibility(AdvancementNode, Stack, Predicate, Output)} 同构的递归评估；
     * 唯一区别是 DBL root 的那一层无条件 accept 为可见。
     */
    @Unique
    private static boolean dimblend$walk(AdvancementNode current, int depth, int[] rules,
                                         Predicate<AdvancementNode> done,
                                         AdvancementVisibilityEvaluator.Output output, boolean dblRoot) {
        boolean flag = done.test(current);
        rules[depth] = dimblend$rule(current, flag);
        boolean flag1 = flag;
        for (AdvancementNode child : current.children()) {
            flag1 |= dimblend$walk(child, depth + 1, rules, done, output, false);
        }
        boolean visible = flag1 || dimblend$unfinished(rules, depth);
        output.accept(current, dblRoot || visible);
        return flag1;
    }

    /** 原版 {@code evaluateVisibilityRule}：无 display → HIDE；已完成 → SHOW；hidden → HIDE；否则 NO_CHANGE。 */
    @Unique
    private static int dimblend$rule(AdvancementNode node, boolean done) {
        Optional<DisplayInfo> display = node.advancement().display();
        if (display.isEmpty()) {
            return RULE_HIDE;
        }
        if (done) {
            return RULE_SHOW;
        }
        return display.get().isHidden() ? RULE_HIDE : RULE_NO_CHANGE;
    }

    /** 原版 {@code evaluateVisiblityForUnfinishedNode}：沿评估栈顶往下看 3 层，先遇 SHOW 为可见、先遇 HIDE 为隐藏。 */
    @Unique
    private static boolean dimblend$unfinished(int[] rules, int depth) {
        for (int i = 0; i <= 2; i++) {
            int rule = rules[depth - i];
            if (rule == RULE_SHOW) {
                return true;
            }
            if (rule == RULE_HIDE) {
                return false;
            }
        }
        return false;
    }
}