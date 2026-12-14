package dimblend.experience.client.compat.createsabers;

import dimblend.experience.ModSounds;
import dimblend.experience.compat.connected.LinkedTransmitterDebugSettings;
import dimblend.experience.compat.createsabers.SaberHumRules;
import dimblend.experience.compat.createsabers.SaberItemLookup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/**
 * 一名玩家的一条光剑常亮嗡鸣（{@code looping = true}，跟着玩家走的定点声源）。
 *
 * <p>生命周期完全由 {@link SaberHumClient} 驱动：起播后每 tick 自己重算音量与坐标；
 * 目标不再满足条件（收刀 / 走出 19 格 / 关配置）时由管理器 {@link #requestFadeOut()}，
 * 音量收到 {@link SaberHumRules#SILENCE_THRESHOLD} 以下再 {@code stop()}——不硬切，
 * 因为 4 秒无缝循环被突然掐断会有一声轻微的尾巴爆音。</p>
 *
 * <p>三条防「幽灵声」的自停判据（缺一条都会在 SoundEngine 里留下继续播的循环通道）：
 * 目标被移除/死亡/旁观、目标换了维度（{@code target.level()} 引用变了）、
 * 客户端已经换关卡（{@code Minecraft#level} 引用变了，含断线）。</p>
 *
 * <h2>为什么从 0 音量起播</h2>
 * <p>{@code volume} 初值是 {@code 0.0F}，靠覆写 {@link #canStartSilent()} 换来的通行证：
 * {@code SoundEngine#play} 在 {@code calculateVolume() == 0} 且 {@code canStartSilent() == false}
 * 时会把实例整条丢掉（{@code SoundEngine.java:454}），起播音量为 0 的循环声会被静默忽略、
 * 永远不会开始 tick。{@code canStartSilent()} 为 true 时实例照常注册进
 * {@code instanceToChannel}/{@code tickingSounds}，下一 tick 起由 {@link #tick()} 把音量
 * 从 0 按 {@link SaberHumRules#stepVolume} 抬到目标——于是「滑条拧到 0.001」这种极低增益
 * 也能落到它自己的真实数值上，而不是被某个最小起播音量顶住。</p>
 */
public class SaberHumSound extends AbstractTickableSoundInstance {

    private final ClientLevel expectedLevel;
    private final Player target;
    private boolean fadingOut;

    public SaberHumSound(ClientLevel level, Player target) {
        super(ModSounds.SABER_HUM.get(), SoundSource.PLAYERS, SoundInstance.createUnseededRandom());
        this.expectedLevel = level;
        this.target = target;
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.attenuation = SoundInstance.Attenuation.LINEAR;
        this.volume = 0.0F;
        updatePosition();
    }

    /** 起播音量是 0（淡入第一 tick 之前），必须允许静音起步，否则会被 SoundEngine 直接丢掉。 */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    /**
     * 这条声源此刻是否仍然属于这个玩家对象。
     *
     * <p>同一个 UUID 在「同维度死亡后立刻重生」时还是同一个人，但 {@code Player} 实体是
     * 新建的：旧实例的 {@code target} 引用换维度判定抓不到（{@code level()} 引用没变），
     * 于是会一直追着一个已经不存在的实体放声。管理器每个 tick 拿这条判据做身份核对。</p>
     */
    public boolean matchesTarget(Player player) {
        return this.target == player;
    }

    /** 目标已不满足条件：从下一 tick 起按淡出曲线收到静音后停表。幂等。 */
    public void requestFadeOut() {
        this.fadingOut = true;
    }

    /** 淡出途中又点亮了（例如连点两下开关剑）：取消淡出，下一 tick 按正常目标回升。 */
    public void cancelFadeOut() {
        this.fadingOut = false;
    }

    /** {@code AbstractTickableSoundInstance#stop()} 是 {@code protected final}，管理器需要外部入口。 */
    public void dimblend$stop() {
        this.stop();
    }

    @Override
    public void tick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (this.target.isRemoved()
                || !this.target.isAlive()
                || this.target.isSpectator()
                || this.target.level() != this.expectedLevel
                || minecraft.level != this.expectedLevel) {
            this.stop();
            return;
        }

        updatePosition();

        int litHands = this.fadingOut ? 0 : SaberItemLookup.countLitSaberHands(this.target);
        float desired = SaberHumRules.targetVolume(
                litHands,
                LinkedTransmitterDebugSettings.saberHumEnabled(),
                LinkedTransmitterDebugSettings.saberHumVolume());

        if (desired <= 0.0F) {
            float next = SaberHumRules.stepVolume(this.volume, 0.0F);
            this.volume = next;
            if (next <= SaberHumRules.SILENCE_THRESHOLD) {
                this.stop();
            }
            return;
        }

        // 不设下限：滑条 0.001 → 目标 0.00055，就该停在 0.00055。
        this.volume = SaberHumRules.stepVolume(this.volume, desired);
    }

    /** 声源挂在目标玩家的胸口高度（{@code 0.6 × 身高}），与第三人称听到的位置一致。 */
    private void updatePosition() {
        this.x = this.target.getX();
        this.y = this.target.getY() + this.target.getBbHeight() * 0.6D;
        this.z = this.target.getZ();
    }
}
