package dimblend.experience.spawner;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

/**
 * 「不死图腾」式收尾特效：{@code TOTEM_OF_UNDYING} 粒子爆发 + {@code TOTEM_USE} 音效
 * （2026-11-29 刷怪笼第 8 波自毁 / 试炼刷怪笼发奖后自毁共用）。
 *
 * <p>方块没有实体，所以不能走 {@code EntityEvent.TALISMAN_ACTIVATE}（那是
 * {@code ClientPacketListener} 按实体 ID 生成跟踪粒子）；改成服务端直接
 * {@code ServerLevel#sendParticles} + {@code Level#playSound(null, pos, ...)} 广播给所有玩家。
 * 声音源用 {@link SoundSource#BLOCKS}，与方块破坏/dispenser 一类方块音效同级。</p>
 */
public final class TotemBurst {

    public static final float SOUND_VOLUME = 0.5F;

    /** 粒子数量，对齐原版图腾激活的 30 颗。 */
    private static final int PARTICLE_COUNT = 30;

    /** 粒子散布半径（格）与速度。 */
    private static final double PARTICLE_SPREAD = 0.5D;

    private static final double PARTICLE_SPEED = 0.1D;

    /**
     * 在 {@code pos} 方块中心播一次图腾爆发特效。
     *
     * @param level 服务端世界（{@code sendParticles} 只有 {@link ServerLevel} 有）
     * @param pos   方块坐标，粒子取 {@code pos + 0.5} 的方块中心
     */
    public static void play(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null || !level.isLoaded(pos)) {
            return;
        }
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                PARTICLE_COUNT,
                PARTICLE_SPREAD, PARTICLE_SPREAD, PARTICLE_SPREAD,
                PARTICLE_SPEED);
        level.playSound(null, pos, SoundEvents.TOTEM_USE, SoundSource.BLOCKS, SOUND_VOLUME, 1.0F);
    }

    /**
     * 在任意 {@link Level} 上调用：只有服务端才真的播（客户端由 {@code sendParticles} 的包驱动）。
     */
    public static void play(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            play(serverLevel, pos);
        }
    }

    private TotemBurst() {
    }
}
