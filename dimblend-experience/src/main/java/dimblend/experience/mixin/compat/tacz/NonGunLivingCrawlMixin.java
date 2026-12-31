package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.compat.tacz.NonGunCrawlRules;
import dimblend.experience.compat.tacz.UnderwaterGunHands;
import dimblend.experience.mixin.LivingEntityJumpingAccessor;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TaCZ 服务端趴下状态机扩展：未持枪时不再每 tick 强行清零 {@code data.isCrawling}，保持双端姿态同步（Batch 1231）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.entity.shooter.LivingEntityCrawl", remap = false)
public abstract class NonGunLivingCrawlMixin {

    @Shadow
    @Final
    private LivingEntity shooter;

    @Shadow
    private void setCrawlPose() {
        throw new AssertionError();
    }

    @Inject(method = "tickCrawling()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$tickNonGunServerCrawl(CallbackInfo ci) {
        if (!NonGunCrawlRules.shouldHandleLivingCrawl(this.shooter, this)) {
            return;
        }
        if (NonGunCrawlRules.mustExitCrawl(
                this.shooter.isSpectator(),
                this.shooter.isPassenger(),
                ((LivingEntityJumpingAccessor) this.shooter).dimblend$isJumping(),
                this.shooter.isSwimming(),
                this.shooter.onGround(),
                UnderwaterGunHands.isUnderwater(this.shooter))) {
            NonGunCrawlRules.clearServerCrawlingFlag(this);
        }
        this.setCrawlPose();
        ci.cancel();
    }
}
