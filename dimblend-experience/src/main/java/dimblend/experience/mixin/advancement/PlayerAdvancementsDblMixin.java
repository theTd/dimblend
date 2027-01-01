package dimblend.experience.mixin.advancement;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import dimblend.experience.advancement.GuideVisibilityContext;
import dimblend.experience.advancement.guide.GuideAdvancementData;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.advancements.AdvancementVisibilityEvaluator;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerAdvancements.class)
abstract class PlayerAdvancementsDblMixin {
    @Shadow private AdvancementTree tree;
    @Shadow @Final private Set<AdvancementNode> rootsToUpdate;
    @Shadow private boolean isFirstPacket;
    @Shadow public abstract AdvancementProgress getOrStartProgress(AdvancementHolder advancement);
    @Shadow public abstract boolean revoke(AdvancementHolder advancement, String criterionKey);

    // A fresh profile has no saved DBL progress to queue this root for visibility evaluation.
    @Inject(method = "flushDirty", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$queueDblRootOnFirstSync(ServerPlayer player, CallbackInfo ci) {
        if (this.isFirstPacket) {
            dimblend$sanitizePrematureDragonBreathCards();
            AdvancementNode root = this.tree.get(DblAdvancements.ROOT_ID);
            if (root != null) {
                this.rootsToUpdate.add(root);
            }
            for (ResourceLocation guideRootId : GuideAdvancements.tabRoots()) {
                AdvancementNode guideRoot = this.tree.get(guideRootId);
                if (guideRoot != null) {
                    this.rootsToUpdate.add(guideRoot);
                }
            }
        }
    }

    /** 权威 {@code award} 入口门控：在「威胁-龙息」达成前，阻止任何路径（含直接判据/指令）授予第 7 行四张列车卡。 */
    @Inject(method = "award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$blockPrematureDragonBreathGatedAward(AdvancementHolder advancement, String criterionKey,
            CallbackInfoReturnable<Boolean> cir) {
        if (advancement != null
                && GuideAdvancements.shouldBlockDirectAward(advancement.id(), dimblend$isDragonBreathDone())) {
            cir.setReturnValue(false);
        }
    }

    /** 「威胁-龙息」达成或撤销时立刻标脏「列车」页签根，使 4 张跨页门控卡即时出现或收回（无需重登）。 */
    @Inject(method = "award(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$refreshTrainTabOnDragonBreathAward(AdvancementHolder advancement, String criterionKey,
            CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue()) && GuideAdvancements.END_ENDER_BRAKE.equals(advancement.id())) {
            dimblend$markTrainRootDirty();
        }
    }

    @Inject(method = "revoke(Lnet/minecraft/advancements/AdvancementHolder;Ljava/lang/String;)Z",
            at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$refreshTrainTabOnDragonBreathRevoke(AdvancementHolder advancement, String criterionKey,
            CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.TRUE.equals(cir.getReturnValue()) && GuideAdvancements.END_ENDER_BRAKE.equals(advancement.id())) {
            dimblend$sanitizePrematureDragonBreathCards();
            dimblend$markTrainRootDirty();
        }
    }

    /** 评估指南页签可见性期间把当前玩家的「威胁-龙息」完成状态压入线程上下文，异常安全还原。 */
    @WrapOperation(
            method = "updateTreeVisibility(Lnet/minecraft/advancements/AdvancementNode;Ljava/util/Set;Ljava/util/Set;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator;evaluateVisibility("
                            + "Lnet/minecraft/advancements/AdvancementNode;Ljava/util/function/Predicate;"
                            + "Lnet/minecraft/server/advancements/AdvancementVisibilityEvaluator$Output;)V"),
            require = 1,
            allow = 1
    )
    private void dimblend$provideDragonBreathVisibilityContext(AdvancementNode root,
            Predicate<AdvancementNode> donePredicate, AdvancementVisibilityEvaluator.Output output,
            Operation<Void> original) {
        boolean prev = GuideVisibilityContext.swapDragonBreathDone(dimblend$isDragonBreathDone());
        try {
            original.call(root, donePredicate, output);
        } finally {
            GuideVisibilityContext.restoreDragonBreathDone(prev);
        }
    }

    @Unique
    private boolean dimblend$isDragonBreathDone() {
        AdvancementNode breathNode = this.tree.get(GuideAdvancements.END_ENDER_BRAKE);
        return breathNode != null && this.getOrStartProgress(breathNode.holder()).isDone();
    }

    /** 清理旧档或撤销龙息后残留的第 7 行不一致进度，确保解锁龙息瞬间 4 张卡均以未完成态出现。 */
    @Unique
    private void dimblend$sanitizePrematureDragonBreathCards() {
        if (dimblend$isDragonBreathDone()) {
            return;
        }
        for (ResourceLocation gatedId : GuideAdvancementData.DRAGON_BREATH_GATED_CARDS) {
            AdvancementNode node = this.tree.get(gatedId);
            if (node == null) {
                continue;
            }
            AdvancementProgress progress = this.getOrStartProgress(node.holder());
            if (!progress.hasProgress()) {
                continue;
            }
            List<String> completed = new ArrayList<>();
            for (String criterion : progress.getCompletedCriteria()) {
                completed.add(criterion);
            }
            for (String criterion : completed) {
                this.revoke(node.holder(), criterion);
            }
        }
    }

    @Unique
    private void dimblend$markTrainRootDirty() {
        AdvancementNode trainRoot = this.tree.get(GuideAdvancements.TRAIN_ROOT);
        if (trainRoot != null) {
            this.rootsToUpdate.add(trainRoot);
        }
    }
}
