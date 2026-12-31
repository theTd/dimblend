package dimblend.experience.mixin.client.compat.tacz;

import dimblend.experience.client.compat.tacz.NonGunCrawlClientHelper;
import dimblend.experience.compat.tacz.NonGunCrawlRules;
import dimblend.experience.compat.tacz.UnderwaterGunHands;
import dimblend.experience.mixin.LivingEntityJumpingAccessor;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * TaCZ 客户端趴下状态机扩展：未持枪（空手/非枪物品）时可进入、维持并正常退出趴下姿态（Batch 1231）。
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.gameplay.LocalPlayerCrawl", remap = false)
public abstract class NonGunLocalCrawlMixin {

    @Shadow
    @Final
    private LocalPlayer player;

    @Shadow
    private boolean isCrawling;

    @Shadow
    private int crawCooldownTicks;

    @Shadow
    private void setCrawlPose() {
        throw new AssertionError();
    }

    @Inject(method = "crawl(Z)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$handleNonGunCrawl(boolean isCrawl, CallbackInfo ci) {
        if (isCrawl && UnderwaterGunHands.isUnderwater(this.player)) {
            ci.cancel();
            return;
        }
        // B1：退出趴下绝不被 10 tick 进入冷却吞掉（覆盖长按 10 tick 内松键、以及松键前切到持枪的场景）
        if (!isCrawl && this.isCrawling && (this.crawCooldownTicks > 0 || NonGunCrawlRules.shouldHandlePlayer(this.player))) {
            if (!this.player.isSpectator() && !this.player.isPassenger()) {
                this.isCrawling = false;
                this.setCrawlPose();
                NonGunCrawlClientHelper.sendCrawlPacket(false);
            }
            ci.cancel();
            return;
        }
        if (!NonGunCrawlRules.shouldHandlePlayer(this.player)) {
            return;
        }
        if (!NonGunCrawlRules.canAcceptCrawlRequest(
                isCrawl,
                this.crawCooldownTicks,
                this.player.isSpectator(),
                this.player.isPassenger(),
                this.player.onGround(),
                UnderwaterGunHands.isUnderwater(this.player))) {
            ci.cancel();
            return;
        }
        this.isCrawling = isCrawl;
        if (isCrawl) {
            this.crawCooldownTicks = 10;
        }
        this.setCrawlPose();
        NonGunCrawlClientHelper.sendCrawlPacket(isCrawl);
        ci.cancel();
    }

    @Inject(method = "tickCrawl()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$tickNonGunCrawl(CallbackInfo ci) {
        if (!NonGunCrawlRules.shouldHandlePlayer(this.player)) {
            return;
        }
        if (this.crawCooldownTicks > 0) {
            this.crawCooldownTicks--;
        }
        if (NonGunCrawlRules.mustExitCrawl(
                this.player.isSpectator(),
                this.player.isPassenger(),
                ((LivingEntityJumpingAccessor) this.player).dimblend$isJumping(),
                this.player.isSwimming(),
                this.player.onGround(),
                UnderwaterGunHands.isUnderwater(this.player))) {
            this.isCrawling = false;
        }
        this.setCrawlPose();
        ci.cancel();
    }
}
