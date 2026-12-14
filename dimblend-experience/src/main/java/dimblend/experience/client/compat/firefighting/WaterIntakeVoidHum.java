package dimblend.experience.client.compat.firefighting;

import dimblend.experience.ModSounds;
import dimblend.experience.compat.firefighting.WaterIntakeVoidRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * 一台虚空超频抽水机的循环嗡鸣（{@code looping = true}，定点声源，{@code ModSounds.SABER_HUM}）。
 *
 * <p><b>音效为什么是光剑的待机声。</b>需求原话是"并发出嗡鸣声（可以用光剑的待机音）"，
 * 而 {@code saber_hum.ogg} 本来就是一条 4.000 s 的无缝循环、单声道、已做母带电平，
 * 直接拿来当"过载的机器在喘"比再塞一个 {@code .ogg} + {@code sounds.json} + 授权文件
 * 便宜得多。安在 {@code SoundSource.BLOCKS} 上，跟机器同类，跟着方块声滑条走。</p>
 *
 * <p>生命周期由 {@link WaterIntakeVoidClient} 管：实例挂在 BlockEntity 自己的
 * {@code dimblend$voidHum} 槽位上（见 {@code WaterIntakeVoidAccess}），
 * BE 被丢弃时实例跟着走，不存在静态表跨存档泄漏。四条自停判据缺一条都会在
 * {@code SoundEngine} 里留下一条继续响的循环声道：BE 已移除、BE 的关卡引用变了
 * （换维度）、客户端已换关卡（含断线）、所在区块已卸载。</p>
 *
 * <h2>为什么从 0 音量起播</h2>
 * <p>{@code SoundEngine#play} 在 {@code calculateVolume() == 0} 且 {@code canStartSilent() == false}
 * 时会把实例整条丢掉，起播音量为 0 的循环声会被静默忽略、永远不会开始 tick。
 * {@link #canStartSilent()} 返回 {@code true} 换来通行证，第一 tick 起由
 * {@link #tick()} 把音量按 {@link WaterIntakeVoidRules#stepHumVolume} 抬到目标——
 * 于是"刚进 16 格"和"刚出 19 格"都是渐入渐出，而不是硬切出一声爆音。</p>
 *
 * <p>{@link #dimblend$stop()} 与 {@code SoundManager#stop} 必须<b>都</b>调：
 * 前者只是把 {@code TickableSoundInstance} 的 {@code stopped} 标记置位（引擎下一次
 * {@code tickNonPaused} 才会看到），后者立刻停掉底层 {@code Channel}；只做前者会白等一拍，
 * 只做后者会留下一条 {@code isStopped() == false} 的僵尸实例让管理器以为"还在跟踪"。</p>
 */
public class WaterIntakeVoidHum extends AbstractTickableSoundInstance {

    private final BlockEntity target;
    private final ClientLevel expectedLevel;
    private Vec3 anchor;
    private boolean fadingOut;
    private boolean finished;

    public WaterIntakeVoidHum(ClientLevel level, BlockEntity target, Vec3 anchor) {
        super(ModSounds.SABER_HUM.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.expectedLevel = level;
        this.target = target;
        this.anchor = anchor;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.attenuation = SoundInstance.Attenuation.LINEAR;
        this.volume = 0.0F;
        this.pitch = WaterIntakeVoidRules.HUM_PITCH;
        this.x = anchor.x;
        this.y = anchor.y;
        this.z = anchor.z;
    }

    /** 起播音量是 0（淡入第一 tick 之前），必须允许静音起步，否则会被 SoundEngine 直接丢掉。 */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    /** 已自我停表（供客户端管理器回收槽位后判空）。 */
    public boolean dimblend$isFinished() {
        return this.finished;
    }

    /** 本实例绑定的客户端关卡（换关卡即视为过期，管理器据此丢弃）。 */
    public ClientLevel dimblend$expectedLevel() {
        return this.expectedLevel;
    }

    /** 本实例绑定的机器（同 UUID 换了 BE 实体也不能复用旧声道）。 */
    public BlockEntity dimblend$target() {
        return this.target;
    }

    /** 机器在动（列车上的子层级）：声源每 tick 跟着走。 */
    public void dimblend$moveTo(Vec3 position) {
        this.anchor = position;
        this.x = position.x;
        this.y = position.y;
        this.z = position.z;
    }

    /** 条件不再成立：从下一 tick 起淡出，收到静音再停表。幂等。 */
    public void requestFadeOut() {
        this.fadingOut = true;
    }

    /** 淡出途中又进圈了：取消淡出，下一 tick 按正常目标回升。 */
    public void cancelFadeOut() {
        this.fadingOut = false;
    }

    /** {@code AbstractTickableSoundInstance#stop()} 是 {@code protected final}，外部要一个入口。 */
    public void dimblend$stop() {
        this.finished = true;
        this.stop();
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (this.target.isRemoved()
                || this.target.getLevel() != this.expectedLevel
                || minecraft.level != this.expectedLevel
                || !this.expectedLevel.isLoaded(this.target.getBlockPos())) {
            dimblend$stop();
            return;
        }
        double distanceSquared = minecraft.player == null
                ? Double.MAX_VALUE
                : minecraft.player.distanceToSqr(this.anchor);
        float desired = this.fadingOut || !WaterIntakeVoidRules.keepsHum(distanceSquared)
                ? 0.0F
                : WaterIntakeVoidRules.HUM_BASE_VOLUME;
        this.volume = WaterIntakeVoidRules.stepHumVolume(this.volume, desired);
        if (desired <= 0.0F && this.volume <= WaterIntakeVoidRules.HUM_SILENCE_THRESHOLD) {
            dimblend$stop();
        }
    }
}
