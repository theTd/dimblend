package dimblend.experience.client;

import dimblend.experience.compat.create.HornPlaybackMath;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * 列车汽笛一次性客户端声音实例（需求口径 2026-10-21）：
 *
 * <ul>
 * <li><b>距离曲线</b>：{@code Attenuation.NONE} 关闭 OpenAL 距离衰减（
 * {@code Channel.disableAttenuation} 把距离模型设为 AL_NONE），每 tick 由本类手算
 * 音量：256 格内全音量，256→512 线性衰减至零，512 以外静音——原版 LINEAR 从 0 格
 * 就开始衰减，表达不了「256 才开始」。全维度鸣笛跳过距离曲线。</li>
 * <li><b>增益</b>：蒸汽、柴油、电力汽笛的距离音量与淡入淡出包络相乘后放大 1.5 倍。
 * {@code SoundEngine} 对这些实例将分类音量计算的上限放宽至 1.5，OpenAL 通道同步抬高
 * {@code AL_MAX_GAIN}。主音量继续由 OpenAL 听者增益控制。</li>
 * <li><b>方向性（立体声）</b>：非 relative 的世界坐标声源 + 单声道素材，OpenAL 按
 * 听者朝向实时声像（立体声素材不做空间化，素材已转单声道）。无视遮挡（原版无遮挡机制）。</li>
 * <li><b>Sable</b>：存 plot 坐标，每 tick 经 {@link SableWorldPosition} 投影到结构当前
 * 世界位置——声源随移动中的结构走。</li>
 * <li><b>生命周期</b>：非循环素材播完由引擎收通道；另加 duration+10 tick 兜底自停。
 * 显式停止（红石下降沿的停止包、汽笛方块失效等）时每 tick 减少 0.25 淡出系数，与距离音量
 * 相乘，约 4 tick 归零停止。<b>断电就是停止理由</b>（2026-10-31「沿开始、电平结束」，
 * 取代 2026-10-26 规则 B 的「起播后播满全长」）：短 ON 段现在会真的切成一小段气声，
 * 这正是用户要的「信号中断声音也中断」。</li>
 * <li><b>声道</b>：{@link SoundSource#RECORDS}——与 Create 原生
 * {@code WhistleSoundInstance} 同一声道（6.0.10 字节码核实）。此前用
 * {@code BLOCKS}，玩家把「方块」音量调低时我们的笛会静音而 Create 的照响，属真缺陷。</li>
 * </ul>
 */
public class TrainHornSoundInstance extends AbstractTickableSoundInstance {

    private final ClientLevel level;
    private final BlockPos plotPos;
    private final boolean dimensionWide;
    private final int fadeInTicks;
    private final int maxAge;
    private int age;
    private int fadeOutStartAge = -1;

    public TrainHornSoundInstance(SoundEvent event, ClientLevel level, BlockPos plotPos, float pitch,
            int durationTicks, boolean dimensionWide, int fadeInTicks) {
        super(event, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
        this.level = level;
        this.plotPos = plotPos;
        this.dimensionWide = dimensionWide;
        this.fadeInTicks = fadeInTicks;
        this.pitch = pitch;
        this.looping = false;
        this.attenuation = Attenuation.NONE;
        this.relative = false;
        this.maxAge = durationTicks + 10;
        Vec3 world = projectPosition();
        this.x = world.x;
        this.y = world.y;
        this.z = world.z;
        float envelope = HornPlaybackMath.envelope(0, fadeInTicks, fadeOutStartAge);
        this.volume = HornPlaybackMath.scaledVolume(volumeAt(world) * envelope);
    }

    void fadeOut() {
        if (fadeOutStartAge < 0) {
            fadeOutStartAge = age;
        }
    }

    @Override
    public boolean canStartSilent() {
        return fadeInTicks > 0;
    }

    @Override
    public void tick() {
        if (Minecraft.getInstance().level != level) {
            this.stop();
            return;
        }
        Vec3 world = projectPosition();
        this.x = world.x;
        this.y = world.y;
        this.z = world.z;
        float envelope = HornPlaybackMath.envelope(++age, fadeInTicks, fadeOutStartAge);
        this.volume = HornPlaybackMath.scaledVolume(volumeAt(world) * envelope);
        if ((fadeOutStartAge >= 0 && envelope == 0.0F) || age > maxAge) {
            this.stop();
        }
    }

    private Vec3 projectPosition() {
        return SableWorldPosition.project(level, Vec3.atCenterOf(plotPos));
    }

    /** 距离曲线：256 格内 1.0，256→512 线性到 0，512 以外 0。 */
    private float volumeAt(Vec3 world) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (!dimensionWide && camera.getEntity() == null) {
            return 0.0F;
        }
        return HornPlaybackMath.distanceVolume(dimensionWide, camera.getPosition().distanceTo(world));
    }
}
