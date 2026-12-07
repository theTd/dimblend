package dimblend.experience.client;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dimblend.experience.ModSounds;
import dimblend.experience.compat.simurail.TrainBrakeSoundPayload;
import dimblend.experience.compat.simurail.TrainSpeedGateMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/**
 * 普通刹车持续声的一条「车架声源」实例（批次 1204 · 需求 6）。
 *
 * <p>一个 START token 下每车架（近邻同网格已合并）一条；{@code looping=false}，素材
 * 一次性播完就自然结束。位置每 tick 用本地 Sable 子层级位姿把<b>plot 局部坐标</b>
 * 正变换到世界坐标（{@code logicalPose().transformPosition}），而不是拿发送时的世界
 * 坐标再投影一次（那会在列车移动时抖动/漂移）。客户端没跟踪到该子层级（未加载/
 * 出范围）时退回包内的 {@code worldFallback} 静态坐标。</p>
 *
 * <p>音量固定 {@link #BASE_VOLUME}（1.0，音调 1.0；批次 1205 条目 14 从 0.5 恢复 ×2）；收到同 epoch 的 STOP 后
 * {@link #FADE_TICKS} tick 线性淡出到 0 再 {@code stop()}，不打断自然播完的节奏。
 * 自然播完不重播：状态机在服务端保持 PLAYED，只有真实松闸才重置周期。</p>
 */
public final class TrainBrakeSoundInstance extends AbstractTickableSoundInstance {

    /** STOP 后的线性淡出时长（tick）。 */
    public static final int FADE_TICKS = 20;
    /**
     * 施闸音量（线性振幅）：2026-09-23 用户条目"刹车音效音量减半"曾改为 0.5；
     * 批次 1205 条目 14（2026-12-05）恢复 ×2 → 1.0，正好是 vanilla
     * {@code SoundEngine#calculateVolume} 的 clamp 上限，不再需要任何通道绕过。
     * STOP 淡出按同一常量缩放。
     */
    public static final float BASE_VOLUME = 1.0F;

    private final ClientLevel level;
    private final TrainBrakeSoundPayload.Source source;
    private int age;
    private int fadeStartAge = -1;

    public TrainBrakeSoundInstance(ClientLevel level, TrainBrakeSoundPayload.Source source) {
        super(ModSounds.TRAIN_BRAKE.get(), SoundSource.BLOCKS, RandomSource.create());
        this.level = level;
        this.source = source;
        this.looping = false;
        this.attenuation = SoundInstance.Attenuation.LINEAR;
        this.volume = BASE_VOLUME;
        this.pitch = TrainSpeedGateMath.NORMAL_BRAKE_PITCH;
        updatePosition();
    }

    /** Starts the STOP fade; idempotent, a second STOP cannot restart the fade. */
    public void fadeOut() {
        if (fadeStartAge < 0) {
            fadeStartAge = age;
        }
    }

    /**
     * Immediate stop, bypassing the fade. {@code stop()} on
     * {@link AbstractTickableSoundInstance} is protected, so the package-private owner
     * {@link TrainBrakeSoundClient} needs this wrapper.
     */
    void stopNow() {
        stop();
    }

    @Override
    public void tick() {
        if (Minecraft.getInstance().level != this.level) {
            // Dimension change / disconnect: never leave an orphan instance behind.
            stop();
            return;
        }
        updatePosition();
        age++;
        if (fadeStartAge >= 0) {
            int elapsed = age - fadeStartAge;
            if (elapsed >= FADE_TICKS) {
                stop();
                return;
            }
            this.volume = BASE_VOLUME * Math.max(0.0F, (FADE_TICKS - elapsed) / (float) FADE_TICKS);
        }
    }

    private void updatePosition() {
        Vec3 fallback = this.source.worldFallback();
        SubLevel carriage = subLevel();
        Vec3 world = carriage == null ? null
                : carriage.logicalPose().transformPosition(this.source.plotPos().getCenter());
        if (world == null || !Double.isFinite(world.x) || !Double.isFinite(world.y)
                || !Double.isFinite(world.z)) {
            world = fallback;
        }
        this.x = world.x;
        this.y = world.y;
        this.z = world.z;
    }

    private SubLevel subLevel() {
        var container = SubLevelContainer.getContainer(this.level);
        if (container == null) {
            return null;
        }
        SubLevel carriage = container.getSubLevel(this.source.carriageId());
        return carriage == null || carriage.isRemoved() ? null : carriage;
    }
}
