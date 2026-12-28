package dimblend.blocks.power.client.isotope;

import dimblend.blocks.power.PowerSounds;
import dimblend.blocks.power.isotope.IsotopeGeneratorBlock;
import dimblend.blocks.power.isotope.IsotopeGeneratorHumRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 一台运行中的同位素发电机的定点嗡鸣（{@code looping = true}，循环声源）。
 *
 * <p>生命周期由 {@link IsotopeGeneratorHumClient} 驱动：起播后每 tick 自己读声源方块状态
 * （客户端同步的 {@code ACTIVE} 属性）确定目标音量并淡入/淡出；{@code fadingOut} 标记由管理器
 * 在「离开停播半径 / 不再运行」时置位。音量收到 {@link IsotopeGeneratorHumRules#SILENCE_THRESHOLD}
 * 以下再 {@code stop()}，不硬切（4 秒无缝循环硬切会有尾巴爆音）。</p>
 *
 * <p>{@code volume} 初值为 0，靠 {@link #canStartSilent()} 换通行证：{@code SoundEngine#play}
 * 在 {@code calculateVolume() == 0} 且 {@code canStartSilent() == false} 时会把实例整条丢掉。</p>
 */
public class IsotopeGeneratorHumSound extends AbstractTickableSoundInstance {
    private final ClientLevel expectedLevel;
    private final BlockPos sourcePos;
    private boolean fadingOut;

    public IsotopeGeneratorHumSound(ClientLevel level, BlockPos sourcePos, Vec3 anchor) {
        super(PowerSounds.ISOTOPE_HUM.get(), SoundSource.BLOCKS, SoundInstance.createUnseededRandom());
        this.expectedLevel = level;
        this.sourcePos = sourcePos.immutable();
        this.looping = true;
        this.delay = 0;
        this.relative = false;
        this.attenuation = SoundInstance.Attenuation.LINEAR;
        this.volume = 0.0F;
        this.x = anchor.x;
        this.y = anchor.y;
        this.z = anchor.z;
    }

    /** 起播音量是 0（淡入第一 tick 之前），必须允许静音起步，否则会被 SoundEngine 直接丢掉。 */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    public BlockPos sourcePos() {
        return sourcePos;
    }

    public boolean matches(ClientLevel level, BlockPos pos) {
        return this.expectedLevel == level && this.sourcePos.equals(pos);
    }

    /** 目标已不满足条件：从下一 tick 起按淡出曲线收到静音后停表。幂等。 */
    public void requestFadeOut() {
        this.fadingOut = true;
    }

    /** 淡出途中条件恢复：取消淡出，下一 tick 按正常目标回升。 */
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
        if (minecraft.level != this.expectedLevel) {
            this.stop();
            return;
        }
        boolean active = !this.fadingOut && isSourceActive();
        float desired = IsotopeGeneratorHumRules.targetVolume(active);
        if (desired <= 0.0F) {
            float next = IsotopeGeneratorHumRules.stepVolume(this.volume, 0.0F);
            this.volume = next;
            if (next <= IsotopeGeneratorHumRules.SILENCE_THRESHOLD) {
                this.stop();
            }
            return;
        }
        this.volume = IsotopeGeneratorHumRules.stepVolume(this.volume, desired);
    }

    private boolean isSourceActive() {
        BlockState state = this.expectedLevel.getBlockState(this.sourcePos);
        return state.getBlock() instanceof IsotopeGeneratorBlock
                && state.hasProperty(IsotopeGeneratorBlock.ACTIVE)
                && state.getValue(IsotopeGeneratorBlock.ACTIVE);
    }
}