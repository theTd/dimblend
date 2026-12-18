package dimblend.experience.mixin.compat.tacz;

import dimblend.experience.tuning.TuningSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 击杀信息全局广播（批次 1219）开启时，抑制 {@code tacz_kill_feed} 自己的本地那条击杀信息，
 * 避免「附近的人看到两条、远处的人一条都看不到」。
 *
 * <p>目标 {@code com.samir.taczkillfeed.TaczKillFeed}（{@code tacz-kill-feed-1.21.1-neoforge-1.0.0.jar}，
 * modId {@code tacz_kill_feed}）里的静态事件处理器：</p>
 * <pre>
 * &#64;SubscribeEvent
 * public static void onKill(EntityKillByGunEvent event) {
 *     FeedConfig.load(FMLPaths.CONFIGDIR.get());
 *     KillFeedLogic.accept(event);
 * }
 * </pre>
 *
 * <p>在 {@code HEAD} 直接 {@code ci.cancel()}：开启时上游的 {@code onKill} 整体不跑（连
 * {@code FeedConfig.load} 也跳过，客户端接收端 {@code TaczKillFeedClient} 自己会先加载配置），
 * 本地这一条由服务端的全局广播按同一套排版补回来；关闭时本 mixin 什么都不做，上游原样工作。
 * 判定入口是 {@link TuningSettings#isKillFeedGlobalEnabled()}：专用服务器客户端在
 * {@code TUNING} 快照到达后读到的就是服务器当前开关（见该方法注释）。</p>
 *
 * <p>TaCZ / tacz_kill_feed 都不是编译期依赖：目标用字符串声明，只在客户端生效（登记在
 * {@code dimblend_experience.mixins.json} 的 {@code client} 列表），并由 {@code DimBlendMixinPlugin}
 * 按 {@code isLoaded("tacz_kill_feed") && classPresent(...)} 门控。</p>
 */
@Mixin(targets = "com.samir.taczkillfeed.TaczKillFeed", remap = false)
public abstract class TaczKillFeedLocalSuppressMixin {

    @Inject(
            method = "onKill(Lcom/tacz/guns/api/event/common/EntityKillByGunEvent;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1,
            remap = false)
    private static void dimblend$suppressLocalWhenGlobal(CallbackInfo ci) {
        if (TuningSettings.isKillFeedGlobalEnabled()) {
            ci.cancel();
        }
    }
}