package dimblend.experience.compat.simurail;

import dimblend.experience.Config;
import dimblend.experience.ModSounds;
import dimblend.experience.advancement.GuideAdvancements;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 全服一次性播报的发送端（批次 1207 · 条目 16）：末影刹车走
 * {@link GlobalTrainSoundPayload}，客户端以 {@code Attenuation.NONE} + 听者相对坐标播放，
 * 不再被列车速度甩出线性衰减半径。
 *
 * <p><b>为什么单独一个类、而不是继续挂在 {@link TrainBrakeServiceImpl} 上</b>：
 * {@code DimBlend.java:139} 只在核心 {@code dimblend} 模组在场时才加载
 * {@code TrainBrakeServiceImpl}（它 {@code implements dimblend.api.TrainBrakeService}）。
 * 而无人值守 8 s 锁存发生在 {@code TrainDeadmanBrake#onLevelTick}，那条路径在核心模组缺席时
 * 也要能跑（simurail 单独装着是合法组合）。所以播报入口放在这个<b>不 import
 * {@code dimblend.api} 的干净类</b>里：{@link TrainBrakeServiceImpl} 和
 * {@link TrainDeadmanBrake} 都只调 {@code GlobalTrainSoundSender}，转向架路径永远不会
 * 因为解析 service 接口而 {@code NoClassDefFoundError}。</p>
 *
 * <p>语义与批次 1205 的 {@code broadcast} 一致：{@code TRAIN_SOUNDS} 关闭时整段静默；
 * 声音事件没登记（缺包/拼错）时客户端直接跳过，不逐包刷 warning。收件人是<b>全服每个
 * 在线玩家</b>（含其它维度，沿用 2026-11-18 用户口径「whole map = 所有维度所有在线玩家」）。
 * 差别只在客户端播放方式：不再用收件人当时的坐标当静态声源，而是听者相对的无衰减 one-shot。</p>
 */
public final class GlobalTrainSoundSender {

    /**
     * 末影刹车播报音量（I22）。2.60 = 相对 1.0 的 {@code +8.30 dB}（{@code 20*log₁₀(2.60)}），
     * 也是旧 0.65 口径的约 4×（{@code 20*log₁₀(2.60/0.65) = +12.04 dB}）。
     *
     * <p>唯一来源：客户端 {@code TrainBrakeSoundEngineVolumeMixin} 与
     * {@link TrainBrakeServiceImpl#ENDER_VOLUME} 都取这个常量；vanilla {@code SoundEngine}
     * 会把音量 clamp 到 1.0，靠那个 mixin 才能真的到 2.60。</p>
     */
    public static final float ENDER_VOLUME = 2.60F;

    /**
     * 一次末影刹车播报（1.0 音调、全服、无速度门）。
     *
     * <p>两条锁存路径（龙袭 {@code latchConsist} 与无人值守 8 s 死手锁存）最终都汇到这里：
     * 任一锁存成功的一瞬间，同一维度所有在线玩家解锁指南「行进中坠下列车」
     * （{@code guide/train/fall_off_train}，与声音配置是否开启无关）。</p>
     */
    public static void playEnderBrake(ServerLevel level) {
        if (level == null) {
            return;
        }
        broadcast(level, ModSounds.ENDER_BRAKE.getId(), ENDER_VOLUME, TrainSpeedGateMath.EMERGENCY_BRAKE_PITCH);
        ResourceLocation fallOffTrain = GuideAdvancements.id("guide/train/fall_off_train");
        for (ServerPlayer player : level.players()) {
            GuideAdvancements.grant(player, fallOffTrain);
        }
    }

    /**
     * 一条全服无衰减播报：每个在线玩家各收一份同样的包（同一个音量/音调，无 seed 抖动）。
     *
     * <p>只做门控与分发，不碰世界：{@code TRAIN_SOUNDS} 关闭、维度未就绪、玩家连接已断
     * 都安全跳过；包体自己在构造期拒绝越界音量/音调。</p>
     */
    public static void broadcast(ServerLevel level, ResourceLocation soundId, float volume, float pitch) {
        if (level == null || level.getServer() == null || soundId == null) {
            return;
        }
        if (!Config.isLoaded() || !Config.TRAIN_SOUNDS.get()) {
            return;
        }
        GlobalTrainSoundPayload payload = new GlobalTrainSoundPayload(soundId, volume, pitch);
        for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
            if (player.connection == null) {
                continue;
            }
            PacketDistributor.sendToPlayer(player, payload);
        }
    }

    private GlobalTrainSoundSender() {
    }
}
