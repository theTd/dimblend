package dimblend.experience.mixin.advancement;

import dimblend.experience.advancement.DblAdvancements;
import dimblend.experience.advancement.GuideAdvancements;
import net.minecraft.resources.ResourceLocation;
import java.util.Set;
import net.minecraft.advancements.AdvancementNode;
import net.minecraft.advancements.AdvancementTree;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerAdvancements.class)
abstract class PlayerAdvancementsDblMixin {
    @Shadow private AdvancementTree tree;
    @Shadow @Final private Set<AdvancementNode> rootsToUpdate;
    @Shadow private boolean isFirstPacket;

    // A fresh profile has no saved DBL progress to queue this root for visibility evaluation.
    @Inject(method = "flushDirty", at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$queueDblRootOnFirstSync(ServerPlayer player, CallbackInfo ci) {
        if (this.isFirstPacket) {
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
}
