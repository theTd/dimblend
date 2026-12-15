package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.tacz.client.TaczGunshotVolume;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;

/**
 * TaCZ 枪声标记（仅客户端）：在 {@code SoundManager#play(SoundInstance)} 执行<b>之前</b>
 * 给枪声实例打标，供 {@code SoundEngine} 的独立枪声音量逻辑识别。
 *
 * <p>时序关键：TaCZ {@code SoundPlayManager#playClientSound(..., 9 args)} 在返回前就调用
 * {@code Minecraft#getSoundManager().play(sound)}（已 javap 核对字节码偏移 110），
 * 所以不能等 {@code playClientSound} 返回后再打标。做法：</p>
 * <ol>
 *   <li>用 {@code @WrapMethod} 的 try/finally 包住 {@code playShootSound}、{@code playSilenceSound}：
 *       进入 {@link TaczGunshotVolume#enterGunshotContext()}，退出必调
 *       {@link TaczGunshotVolume#exitGunshotContext()}（异常也安全）；</li>
 *   <li>用 {@code @WrapMethod} 包住 {@code playMessageSound(ServerMessageSound)}：只有
 *       {@code getSoundName()} 为 {@code shoot_3p}/{@code silence_3p} 时才进入枪声上下文
 *       （{@code Optional.ifPresent} 的 lambda 在同一线程同步执行，上下文覆盖内部调用）；</li>
 *   <li>用 {@code @WrapOperation} 拦截 9 参 {@code playClientSound} 里对
 *       {@code SoundManager#play(SoundInstance)} 的调用：当前线程处于枪声上下文时先
 *       {@link TaczGunshotVolume#markGunshot(SoundInstance)} 再放行原调用。</li>
 * </ol>
 *
 * <p>TaCZ 不是 dimblend-experience 的编译期依赖，所以 {@code GunDisplayInstance}/{@code GunData}/
 * {@code ServerMessageSound} 用 {@code @Coerce Object} 接收；{@code ServerMessageSound#getSoundName()}
 * 经 {@link TaczGunshotVolume#messageSoundName(Object)} 反射读取（带 ClassValue 缓存）。</p>
 *
 * <p>{@code ObjectAnimationRunner} 关键帧音效暂不纳入（{@code c4_gunshot_scope} 待用户决定）；
 * {@link TaczGunshotVolume#enterGunshotContext()} 已公开，后续接入动画作用域只需在其调用点包一层。</p>
 *
 * <p>仅客户端：必须登记在 {@code dimblend_experience.mixins.json} 的 {@code client} 列表，
 * 并由 {@code DimBlendMixinPlugin} 按 {@code isLoaded("tacz") && classPresent(...)} 门控。</p>
 */
@Pseudo
@Mixin(targets = "com.tacz.guns.client.sound.SoundPlayManager", remap = false)
public abstract class TaczSoundPlayManagerGunshotMixin {

    @WrapMethod(
            method = "playShootSound(Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lcom/tacz/guns/client/resource/GunDisplayInstance;"
                    + "Lcom/tacz/guns/resource/pojo/data/gun/GunData;)V",
            require = 1, allow = 1)
    private static void dimblend$wrapShootSound(LivingEntity shooter, @Coerce Object display,
            @Coerce Object gunData, Operation<Void> original) {
        TaczGunshotVolume.enterGunshotContext();
        try {
            original.call(shooter, display, gunData);
        } finally {
            TaczGunshotVolume.exitGunshotContext();
        }
    }

    @WrapMethod(
            method = "playSilenceSound(Lnet/minecraft/world/entity/LivingEntity;"
                    + "Lcom/tacz/guns/client/resource/GunDisplayInstance;"
                    + "Lcom/tacz/guns/resource/pojo/data/gun/GunData;)V",
            require = 1, allow = 1)
    private static void dimblend$wrapSilenceSound(LivingEntity shooter, @Coerce Object display,
            @Coerce Object gunData, Operation<Void> original) {
        TaczGunshotVolume.enterGunshotContext();
        try {
            original.call(shooter, display, gunData);
        } finally {
            TaczGunshotVolume.exitGunshotContext();
        }
    }

    @WrapMethod(
            method = "playMessageSound(Lcom/tacz/guns/network/message/ServerMessageSound;)V",
            require = 1, allow = 1)
    private static void dimblend$wrapMessageSound(@Coerce Object message, Operation<Void> original) {
        if (TaczGunshotVolume.isGunshotSoundName(TaczGunshotVolume.messageSoundName(message))) {
            TaczGunshotVolume.enterGunshotContext();
            try {
                original.call(message);
            } finally {
                TaczGunshotVolume.exitGunshotContext();
            }
        } else {
            original.call(message);
        }
    }

    @WrapOperation(
            method = "playClientSound(Lnet/minecraft/world/entity/Entity;"
                    + "Lnet/minecraft/resources/ResourceLocation;FFIZIZZ)"
                    + "Lcom/tacz/guns/client/sound/GunSoundInstance;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/sounds/SoundManager;play(Lnet/minecraft/client/resources/sounds/SoundInstance;)V"),
            require = 1, allow = 1)
    private static void dimblend$tagGunshotBeforePlay(SoundManager soundManager, SoundInstance sound,
            Operation<Void> original) {
        if (TaczGunshotVolume.isInGunshotContext()) {
            TaczGunshotVolume.markGunshot(sound);
        }
        original.call(soundManager, sound);
    }
}
