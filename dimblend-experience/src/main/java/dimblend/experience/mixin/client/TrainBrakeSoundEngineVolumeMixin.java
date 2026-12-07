package dimblend.experience.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.ModSounds;
import dimblend.experience.compat.simurail.TrainBrakeServiceImpl;
import javax.annotation.Nullable;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让 {@code ender_brake} 这一个声音事件突破 vanilla 的 1.0 音量 clamp（批次 1205 · 条目 17）。
 *
 * <p>vanilla {@code SoundEngine#calculateVolume(float, SoundSource)} 是
 * {@code Mth.clamp(volume * categoryGain, 0, 1)}，所以只把 {@code ENDER_VOLUME} 改成 2.60
 * 实际只会到 1.0（+3.7 dB / 1.54×，R5 §5.3.1）。这里照 {@code TrainHornSoundEngineVolumeMixin}
 * 的两点结构做同一件事：</p>
 * <ol>
 * <li>{@code play(SoundInstance)} 里唯一那处 {@code calculateVolume(F, SoundSource)} 调用
 * （首次入队时的初值）；</li>
 * <li>{@code calculateVolume(SoundInstance)} 的 HEAD（分类音量滑杆变化时每 tick 的重算）。</li>
 * </ol>
 *
 * <p>识别只用<b>登记的 ender sound event ResourceLocation</b> 比 {@code SoundInstance#getLocation()}，
 * 不看类名也不看素材路径，所以别的模组复用同一个 ogg 不会被误放大。上限就是
 * {@link TrainBrakeServiceImpl#ENDER_VOLUME}（2.60），来源只有一个。</p>
 *
 * <p>与小号 mixin 可组合：谓词互斥（小号比 {@code TrainHornSoundInstance} 类型，这里比事件 id），
 * 两边对不匹配的实例都走 {@code original.call(...)}，MixinExtras 会把两条 wrap 串成一条链。
 * 通道层的 {@code AL_MAX_GAIN} 抬高与复位已由通用的 {@code TrainHornChannelGainMixin} 覆盖，
 * 这里不再写 channel mixin。</p>
 *
 * <p>client-only：必须注册在 {@code dimblend_experience.mixins.json} 的 {@code client} 列表，
 * 不能进 common（专用服务器没有 SoundEngine）。</p>
 */
@Mixin(SoundEngine.class)
public abstract class TrainBrakeSoundEngineVolumeMixin {

    @Shadow
    private float getVolume(@Nullable SoundSource category) {
        throw new AssertionError();
    }

    @WrapOperation(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"),
            require = 1, allow = 1)
    private float dimblend$initialEnderVolume(SoundEngine engine, float volumeMultiplier, SoundSource source,
            Operation<Float> original, @Local(argsOnly = true) SoundInstance sound) {
        if (dimblend$isEnderBrake(sound)) {
            return dimblend$cappedVolume(volumeMultiplier, this.getVolume(source));
        }
        return original.call(engine, volumeMultiplier, source);
    }

    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$updatedEnderVolume(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        if (dimblend$isEnderBrake(sound)) {
            cir.setReturnValue(dimblend$cappedVolume(sound.getVolume(), this.getVolume(sound.getSource())));
        }
    }

    /** 只认登记在案的 {@code ender_brake} 事件；holder 未绑定或 sound 无位置时一律 false。 */
    @Unique
    private static boolean dimblend$isEnderBrake(SoundInstance sound) {
        if (sound == null) {
            return false;
        }
        DeferredHolder<SoundEvent, SoundEvent> holder = ModSounds.ENDER_BRAKE;
        if (holder == null || !holder.isBound()) {
            return false;
        }
        ResourceLocation location = sound.getLocation();
        return location != null && location.equals(holder.get().getLocation());
    }

    /**
     * 运行增益 = 实例音量 × 实际分类增益，向上封顶 {@link TrainBrakeServiceImpl#ENDER_VOLUME}。
     * 非有限、非正值一律 0（滑杆为 0 时必须真的静音，不能因为 bypass 而漏音）。
     */
    @Unique
    private static float dimblend$cappedVolume(float soundVolume, float categoryGain) {
        if (!Float.isFinite(soundVolume) || !Float.isFinite(categoryGain)
                || soundVolume <= 0.0F || categoryGain <= 0.0F) {
            return 0.0F;
        }
        return Math.min(soundVolume * categoryGain, TrainBrakeServiceImpl.ENDER_VOLUME);
    }
}
