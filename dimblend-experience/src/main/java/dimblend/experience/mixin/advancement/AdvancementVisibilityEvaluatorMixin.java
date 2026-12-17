package dimblend.experience.mixin.advancement;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Predicate;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.server.advancements.AdvancementVisibilityEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 让整棵 DBL 成就树无条件可见。
 *
 * <p>原版可见性评估从树根递归，把 hidden 的 root 判成 HIDE，于是只有「已完成节点附近两层」
 * 的子项才有机会显示。DBL 树要求一进 tab 就能看到全部 36 项（很多靠 impossible 判据、
 * 短期根本不可能完成），所以对 {@link DblAdvancements#isInTab(AdvancementNode)} 为真的子树
 * 直接扁平遍历，并按「有没有 display」逐个 accept，然后取消原逻辑。原版树完全不受影响。</p>
 */
@Mixin(AdvancementVisibilityEvaluator.class)
public abstract class AdvancementVisibilityEvaluatorMixin {

    @Inject(
            method = "evaluateVisibility(Lnet/minecraft/advancements/AdvancementNode;Ljava/util/function/Predicate;"
                    + "Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator$Output;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$revealDblTree(AdvancementNode node, Predicate<AdvancementNode> done,
                                               AdvancementVisibilityEvaluator.Output output, CallbackInfo ci) {
        if (!DblAdvancements.isInTab(node) && !GuideAdvancements.isInGuideTab(node)) {
            return;
        }
        Deque<AdvancementNode> stack = new ArrayDeque<>();
        stack.push(node.root());
        while (!stack.isEmpty()) {
            AdvancementNode current = stack.pop();
            output.accept(current, current.advancement().display().isPresent());
            for (AdvancementNode child : current.children()) {
                stack.push(child);
            }
        }
        ci.cancel();
    }
}
