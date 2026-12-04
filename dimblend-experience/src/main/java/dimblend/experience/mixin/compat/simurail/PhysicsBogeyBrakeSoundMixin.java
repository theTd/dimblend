package dimblend.experience.mixin.compat.simurail;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import dev.ryanhcode.sable.Sable;
import dimblend.experience.Config;
import dimblend.experience.ModSounds;
import dimblend.experience.compat.simurail.TrainBrakeBroadcast;
import dimblend.experience.compat.simurail.TrainDeadmanBrake;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 刹车信号的逐架采样点（服务端，批次 1204 · 需求 6）。
 *
 * <p>本 mixin 现在<b>只做两件轻活</b>，不再自行决定普通施闸声：</p>
 * <ol>
 * <li>把 {@code (|visualSpeed|, getBrakeStrength() > 1e-6)} 采样给
 * {@link TrainDeadmanBrake#onBogeyBrakeSample}；真正的「真实联挂编组」聚合与一次性
 * 状态机在 {@link TrainBrakeBroadcast} 每 {@code ServerLevel} 每 tick 跑一次
 * （START 由编组级 4 m/s 触发，STOP 由 2 m/s / 松闸 / 末影锁存决定，见
 * {@code TrainBrakeSoundState}）。这样同速并排邻车不会被单架沿误播。</li>
 * <li>松闸沿（正→0）继续按 E4 原参数播 {@code brake_release}：仍经
 * {@link TrainBrakeBroadcast} 向同列车架补播（半径 120m + 速度窗 1.5 m/s，
 * 5 tick 去重）。</li>
 * </ol>
 *
 * <p>字节码事实（运行 jar 0.0.0-a 反汇编）：spec 原拟的
 * {@code getGroupBrakeStrength()} 在新版源码中，<b>运行 jar 只有
 * {@code getBrakeStrength()()D}</b>（单车架强度，源自本车架红石信号；
 * 全 jar 仅 {@code PhysicsBogeyAxle} 施力时调用，无编组级传播），故信号只能
 * 从各车架自身读，编组级判定由上方调度器聚合。</p>
 *
 * <p>触发点挂服务端 {@code tick()V} RETURN（每游戏 tick，主线程），而非
 * {@code sable$physicsTick}：未组装/物理未激活的车架收不到物理回调
 * （物理管线只覆盖已激活子层级），其松闸沿会被漏掉；tick 分支是超集，
 * 每游戏 tick 常跑且与红石采样同线程，无此问题。</p>
 *
 * <p>播放坐标必须是<b>世界坐标</b>：转向架 BE 的 {@code getBlockPos()} 是子层级
 * 局部坐标（plot 区），服务端 {@code level.playSound} 不做局部→世界路由
 * （sable 的 sublevel_sounds 全是客户端混入；simurail 全 jar 唯一的服务端播音
 * {@code AutomaticCouplerBlockEntity} 同样先调
 * {@code Sable.HELPER.projectOutOfSubLevel} 投影到世界坐标再播——此前直接播
 * 局部坐标，声音落在 plot 区、车旁听不见，即"刹车/松闸无声"的根因，
 * 2026-09-23 双 jar 字节码核实）。未组装（不在子层级）时投影恒等，无副作用。</p>
 */
@Mixin(PhysicsBogeyBlockEntity.class)
public abstract class PhysicsBogeyBrakeSoundMixin {

    @Shadow(remap = false)
    protected double visualSpeed;

    @Unique
    private static final double EDGE_EPSILON = 1.0E-6;

    /** 松闸音量：维持原参数（施闸声的音量/音调已移到客户端实例）。 */
    @Unique
    private static final float RELEASE_VOLUME = 1.0F;

    @Unique
    private double dimblend$lastBrake;

    @Unique
    private boolean dimblend$brakeInitialized;

    @Inject(method = "tick()V", at = @At("RETURN"), require = 1, allow = 1)
    private void dimblend$brakeSignalSample(CallbackInfo ci) {
        PhysicsBogeyBlockEntity self = (PhysicsBogeyBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel serverLevel)) {
            return;
        }
        double speed = Math.abs(this.visualSpeed);
        long now = serverLevel.getGameTime();
        boolean signal = self.getBrakeStrength() > EDGE_EPSILON;
        // Always sampled: a config switch-off must still stop whatever is audible.
        TrainDeadmanBrake.onBogeyBrakeSample(self, speed, signal);
        if (Config.isLoaded() && Config.TRAIN_SOUNDS.get()) {
            TrainBrakeBroadcast.updateMember(self, speed, now);
        }
        if (!dimblend$brakeInitialized) {
            // 世界加载瞬间刹车可能已施加：首个服务端 tick 只建立基线不判沿，
            // 避免误播一次松闸
            dimblend$lastBrake = signal ? 1.0D : 0.0D;
            dimblend$brakeInitialized = true;
            return;
        }
        boolean last = dimblend$lastBrake > EDGE_EPSILON;
        dimblend$lastBrake = signal ? 1.0D : 0.0D;
        if (!Config.isLoaded() || !Config.TRAIN_SOUNDS.get()) {
            return;
        }
        if (last && !signal) {
            // E4：松闸独立短声，参数不变（音量 1.0、音调 1.0）。
            dimblend$broadcast(self, speed, ModSounds.BRAKE_RELEASE.get(), RELEASE_VOLUME, 1.0F, now);
        }
    }

    @Unique
    private void dimblend$broadcast(PhysicsBogeyBlockEntity bogey, double speed,
                                    SoundEvent event, float volume, float pitch, long nowTick) {
        // 车勾同型：局部中心先投影到世界坐标再播，否则声音落在 plot 区
        Vec3 world = Sable.HELPER.projectOutOfSubLevel(bogey.getLevel(), bogey.getBlockPos().getCenter());
        TrainBrakeBroadcast.broadcast(bogey.getLevel(), world, speed, event, volume, pitch, nowTick);
    }
}
