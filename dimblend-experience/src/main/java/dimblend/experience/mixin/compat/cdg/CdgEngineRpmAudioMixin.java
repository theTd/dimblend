package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.diesel_engine.EngineUpgrades;
import com.jesz.createdieselgenerators.content.diesel_engine.IEngine;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.HugeDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.huge.PoweredEngineShaftBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.modular.ModularDieselEngineBlockEntity;
import com.jesz.createdieselgenerators.content.diesel_engine.normal.DieselEngineBlockEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import dimblend.experience.Config;
import dimblend.experience.compat.cdg.CdgEngineAudioMath;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * 三款柴油机的运转音跟随实际转速：停转即淡出，音高按 {@link CdgEngineAudioMath} 随转速升降。
 *
 * <p><b>只能放在 {@code "client"} 数组</b>：{@code tickClient()} 带 {@code @OnlyIn(CLIENT)}，
 * 专用服务器上没有这个方法。</p>
 *
 * <p>字节码（CDG 1.3.15，javap -c）：三个 {@code tickClient()} 各有 1 处 {@code enabled()}、
 * 1 处 {@code EngineSoundInstance.setPitch(F)} 与 1 处 {@code EngineSoundInstance.setVolume(F)}。
 * {@code enabled()} 是开音/续播的第一个条件，它为假时走上游自己的 {@code fadeOut()} 分支，因此停转
 * 不需要另写淡出逻辑。组合式只有 controller 会走到 {@code tickClient()}。</p>
 *
 * <p>开关口径同 {@code EngineThrottleLockMixin}：配置未加载按开启，关闭时透传上游原值。</p>
 */
@Mixin({HugeDieselEngineBlockEntity.class, DieselEngineBlockEntity.class, ModularDieselEngineBlockEntity.class})
public abstract class CdgEngineRpmAudioMixin {

    @ModifyExpressionValue(
            method = "tickClient()V",
            at = @At(value = "INVOKE", target = "enabled()Z"),
            require = 1, allow = 1)
    private boolean dimblend$silentWhenNotTurning(boolean enabled) {
        if (!enabled || !this.dimblend$rpmAudioEnabled()) {
            return enabled;
        }
        return CdgEngineAudioMath.isTurning(this.dimblend$actualSpeed());
    }

    @ModifyArg(
            method = "tickClient()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/jesz/createdieselgenerators/content/diesel_engine/EngineSoundInstance;setPitch(F)V"),
            index = 0, require = 1, allow = 1)
    private float dimblend$pitchFromRpm(float upstreamPitch) {
        if (!this.dimblend$rpmAudioEnabled()) {
            return upstreamPitch;
        }
        IEngine engine = (IEngine) (Object) this;
        return CdgEngineAudioMath.pitch(this.dimblend$actualSpeed(), this.dimblend$ratedSpeed(),
                engine.getFuelSoundPitch(),
                engine.getUpgrade().getPitchMultiplier((SmartBlockEntity & IEngine) (Object) this));
    }

    @ModifyArg(
            method = "tickClient()V",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/jesz/createdieselgenerators/content/diesel_engine/EngineSoundInstance;setVolume(F)V"),
            index = 0, require = 1, allow = 1)
    private float dimblend$volumeForSilencedHugeEngine(float upstreamVolume) {
        if (!this.dimblend$rpmAudioEnabled()) {
            return upstreamVolume;
        }
        boolean isHuge = (Object) this instanceof HugeDieselEngineBlockEntity;
        IEngine engine = (IEngine) (Object) this;
        boolean hasSilencer = EngineUpgrades.SILENCER.equals(engine.getUpgrade());
        float unsilencedVolume = isHuge
                ? EngineUpgrades.EMPTY.getVolume((SmartBlockEntity & IEngine) (Object) this) * engine.getThrottle()
                : upstreamVolume;
        return CdgEngineAudioMath.volume(isHuge, hasSilencer, unsilencedVolume, upstreamVolume);
    }

    @Unique
    private boolean dimblend$rpmAudioEnabled() {
        return !Config.isLoaded() || Config.DIESEL_ENGINE_BEHAVIOR.get();
    }

    /** 服务端同步下来的真实转速：巨型机自己不是动力方块，读它的曲轴。 */
    @Unique
    private float dimblend$actualSpeed() {
        if ((Object) this instanceof HugeDieselEngineBlockEntity huge) {
            PoweredEngineShaftBlockEntity shaft = huge.getShaft();
            return shaft == null ? 0.0F : shaft.getSpeed();
        }
        return ((KineticBlockEntity) (Object) this).getSpeed();
    }

    /** 额定转速，与 HugeDieselEngineMixin / DieselEngineRampMixin 的爬梯上限同式（巨型机上游不乘升级倍率）。 */
    @Unique
    private float dimblend$ratedSpeed() {
        IEngine engine = (IEngine) (Object) this;
        float speed = engine.getFuelSpeed();
        if (!((Object) this instanceof HugeDieselEngineBlockEntity)) {
            EngineUpgrades upgrade = engine.getUpgrade();
            speed = upgrade.getSpeed(speed, engine);
        }
        return speed * engine.getThrottle();
    }
}
