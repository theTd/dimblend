package dimblend.experience.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.tacz.client.TaczGunshotVolume;
import java.util.Map;
import net.minecraft.client.Options;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 独立枪声轨道的音量计算（原版 {@link SoundEngine}，仅客户端）。
 *
 * <p>不改动 vanilla {@link SoundSource} 枚举与 {@code Options.soundSourceVolumes}：
 * 被 TaCZ 打标的枪声实例（见 {@code TaczSoundPlayManagerGunshotMixin}）在音量计算
 * 和 tick 门控里改用「枪声滑条」的值（0..1）；非枪声实例完全走原版
 * {@code SoundEngine#calculateVolume} 与 {@code getVolume}。</p>
 *
 * <ul>
 *   <li>{@code play(SoundInstance)}：NeoForge 的 {@code ClientHooks.playSound} 可能替换实例
 *       （Event 里换实例 / 取消），用 {@code @WrapOperation} 保留打标；随后原调用点的
 *       {@code calculateVolume(FLSoundSource;)F} 由 {@code @WrapOperation} 包一层活动实例
 *       上下文（{@link TaczGunshotVolume#pushActiveSound(SoundInstance)}），让
 *       {@code getVolume(PLAYERS)} 的 {@code @Inject(HEAD)} 返回枪声增益而不是 PLAYERS 滑条值。</li>
 *   <li>{@code calculateVolume(SoundInstance)}（tick 重算 / UI 滑条实时刷新）：同一个活动实例
 *       上下文 + 同一个 {@code calculateVolume(F)} 拦截。</li>
 *   <li>{@code tickNonPaused()}：tick 循环用 {@code Options#getSoundSourceVolume}
 *       提前剔除分类音量为 0 的实例；这里对已打标枪声始终返回 {@code 1.0F}，避开原版
 *       {@code f2 <= 0.0F} 早退分支（只删 {@code instanceToChannel}、泄漏其余账本），
 *       让枪声归零时由滑条回调 stop 通道后走原版 {@code isStopped()} 完整清理路径，
 *       同时保证 PLAYERS=0 时枪声仍可独立发声。</li>
 *   <li>{@link TaczGunshotVolume.ActiveChannels}（滑条实时刷新）：构造结束时登记本引擎；
 *       只遍历 {@code instanceToChannel} 里已打标的枪声实例，重算并设置/停止对应通道。</li>
 * </ul>
 *
 * <p>{@code @Local(index = 4)}：javap 核对 {@code tickNonPaused} 局部变量表，
 * {@code soundinstance}（SoundInstance）位于 slot 4；该处 {@code getSoundSourceVolume}
 * 调用点前 slot 4 就是 iterator 取出的实例。</p>
 */
@Mixin(SoundEngine.class)
public abstract class TaczGunshotSoundEngineMixin implements TaczGunshotVolume.ActiveChannels {

    @Shadow
    @Final
    private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

    @Shadow
    private boolean loaded;

    @Shadow
    private float calculateVolume(SoundInstance sound) {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$captureEngine(CallbackInfo ci) {
        TaczGunshotVolume.setActiveChannels(this);
    }

    @WrapOperation(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/client/ClientHooks;playSound(Lnet/minecraft/client/sounds/SoundEngine;Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/resources/sounds/SoundInstance;"),
            require = 1, allow = 1)
    private static SoundInstance dimblend$preserveGunshotTag(SoundEngine engine, SoundInstance sound,
            Operation<SoundInstance> original) {
        boolean gunshot = TaczGunshotVolume.isGunshot(sound);
        SoundInstance played = original.call(engine, sound);
        if (gunshot && played != null && played != sound) {
            TaczGunshotVolume.markGunshot(played);
        }
        return played;
    }

    @WrapOperation(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"),
            require = 1, allow = 1)
    private float dimblend$initialGunshotVolume(SoundEngine engine, float volume, SoundSource source,
            Operation<Float> original, @Local(argsOnly = true) SoundInstance sound) {
        return dimblend$withActiveSound(sound, engine, volume, source, original);
    }

    @WrapOperation(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"),
            require = 1, allow = 1)
    private float dimblend$updatedGunshotVolume(SoundEngine engine, float volume, SoundSource source,
            Operation<Float> original, @Local(argsOnly = true) SoundInstance sound) {
        return dimblend$withActiveSound(sound, engine, volume, source, original);
    }

    // 决策已锁定（2026-12-16，c4_esm_compat = preserve_esm）：保留 Extreme Sound Muffler 链——
    // 只替换 SoundEngine#getVolume(PLAYERS) 的返回值，calculateVolume(float, SoundSource) 照常进入
    // Mth.clamp，ESM 的 @ModifyArg 消音系数仍生效。
    @Inject(method = "getVolume(Lnet/minecraft/sounds/SoundSource;)F",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$gunshotCategoryGain(SoundSource category, CallbackInfoReturnable<Float> cir) {
        if (category == SoundSource.PLAYERS && TaczGunshotVolume.isActiveSoundGunshot()) {
            cir.setReturnValue(TaczGunshotVolume.effectiveGunshotGain());
        }
    }

    @WrapOperation(method = "tickNonPaused()V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/Options;getSoundSourceVolume(Lnet/minecraft/sounds/SoundSource;)F"),
            require = 1, allow = 1)
    private float dimblend$gunshotTickGate(Options options, SoundSource source, Operation<Float> original,
            @Local(index = 4) SoundInstance sound) {
        float vanillaVolume = original.call(options, source);
        return TaczGunshotVolume.tickGateCategoryVolume(TaczGunshotVolume.isGunshot(sound), vanillaVolume);
    }

    /**
     * 只刷新已打标的枪声通道：在 {@code instanceToChannel} 上按原版 {@code updateCategoryVolume}
     * 同样语义处理（音量为 0 停通道、否则 setVolume），不触碰任何非枪声通道。
     *
     * <p>调用来自声音选项界面的滑条回调（客户端主线程），与 {@code play}/{@code tickNonPaused}
     * 同线程，迭代期间表不会被并发修改。</p>
     */
    @Override
    public void dimblend$refreshGunshotChannels() {
        if (!this.loaded) {
            return;
        }
        for (Map.Entry<SoundInstance, ChannelAccess.ChannelHandle> entry : this.instanceToChannel.entrySet()) {
            SoundInstance sound = entry.getKey();
            if (!TaczGunshotVolume.isGunshot(sound)) {
                continue;
            }
            float volume = this.calculateVolume(sound);
            ChannelAccess.ChannelHandle handle = entry.getValue();
            if (volume <= 0.0F) {
                handle.execute(TaczGunshotVolume.channelStopper());
            } else {
                handle.execute(TaczGunshotVolume.channelVolumeSetter(volume));
            }
        }
    }

    @Unique
    private float dimblend$withActiveSound(SoundInstance sound, SoundEngine engine, float volume, SoundSource source,
            Operation<Float> original) {
        if (!TaczGunshotVolume.isGunshot(sound)) {
            return original.call(engine, volume, source);
        }
        SoundInstance previous = TaczGunshotVolume.pushActiveSound(sound);
        try {
            return original.call(engine, volume, source);
        } finally {
            TaczGunshotVolume.restoreActiveSound(previous);
        }
    }
}
