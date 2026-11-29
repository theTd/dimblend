package dimblend.experience.mixin.compat.cdg;

import dimblend.experience.compat.cdg.BurnerAudioRules;
import dimblend.experience.compat.sable.SableWorldPosition;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 柴油发电机组的燃烧器环境音：跟车走（2026-11-25）+ 音量钳制（2026-11-29）。
 *
 * <p><b>跟车</b>：{@code BurnerBlockEntity#tickAudio} 用 {@code level.playLocalSound(worldPosition...)}
 * 播火焰环境音，坐标是 <b>plot 局部坐标</b>：装在 Sable 载具上时声音会留在原地不动，
 * 载具开走后还能听见。这里把三个坐标参数先投影成真实世界位置再播。</p>
 *
 * <p><b>音量</b>：同一句的音量是 {@code heat * 0.3}，红石拉满时可达 20.1；原版
 * {@code max(volume, 1) * attenuation_distance(16)} 会把它变成半径 322 格的可闻范围
 * （"全图都听得见"）。钳到 {@code [0.25, 1.0]} 后半径恒为 16 格，只在近场保留"越热越响"。
 * 点火音 {@code FLINTANDSTEEL_USE} 在 {@code tick()} 里用
 * {@code Level#playSound(Player, BlockPos, SoundEvent, SoundSource, float, float)} 播、音量 1.5
 * （半径 24 格）；与熄火音 0.3 共用同一个调用点，所以那一处按同样区间钳制（0.3 原样、1.5 → 1.0）。
 * 规则见 {@link BurnerAudioRules}。</p>
 *
 * <p>只改声源位置与音量，不改节拍/音高/粒子（粒子本身由上游 plot 渲染器处理）。</p>
 */
@Mixin(targets = "com.jesz.createdieselgenerators.content.burner.BurnerBlockEntity", remap = false)
public abstract class CdgBurnerAudioMixin {

    @Redirect(
            method = "tickAudio",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;playLocalSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZ)V"
            ),
            require = 1,
            allow = 1
    )
    private void dimblend$sableBurnerAmbience(Level level, double x, double y, double z,
            SoundEvent sound, SoundSource source, float volume, float pitch, boolean distanceDelay) {
        Vec3 world = SableWorldPosition.project(level, new Vec3(x, y, z));
        level.playLocalSound(world.x, world.y, world.z, sound, source,
                BurnerAudioRules.clampVolume(volume), pitch, distanceDelay);
    }

    /**
     * {@code tick()} 里点火音（1.5）与熄火音（0.3）共用这一句 {@code playSound}，故 {@code require/allow = 2}。
     */
    @Redirect(
            method = "tick",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/Level;playSound("
                            + "Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/sounds/SoundEvent;"
                            + "Lnet/minecraft/sounds/SoundSource;FF)V"
            ),
            require = 2,
            allow = 2
    )
    private void dimblend$clampBurnerFireSounds(Level level, Player player, BlockPos pos,
            SoundEvent sound, SoundSource source, float volume, float pitch) {
        level.playSound(player, pos, sound, source, BurnerAudioRules.clampVolume(volume), pitch);
    }
}
