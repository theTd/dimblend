package dimblend.experience.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.compat.copycat.CopycatParticleResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 服务端坠落落地粒子伪装材质解析（2026-12-30）：
 * {@code BlockParticleOption.STREAM_CODEC} 网络发包会剥离 {@code pos}，导致客户端在收到伪装方块落地粒子时
 * 拿不到 {@code ModelData} 而退化成紫黑材质丢失粒子。在服务端构造发包前提前把伪装方块替换为真实伪装材质
 * （未伪装时替换为 {@code create:copycat_base}）。
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityCopycatLandingMixin {

    @WrapOperation(
            method = "checkFallDamage(DZLnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/BlockPos;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/core/particles/BlockParticleOption;setPos(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/particles/BlockParticleOption;"),
            require = 1,
            allow = 1)
    private BlockParticleOption dimblend$resolveCopycatLandingParticle(
            BlockParticleOption option, BlockPos pos, Operation<BlockParticleOption> original) {
        BlockState state = option.getState();
        BlockState resolved = CopycatParticleResolver.resolveDisguise(
                ((LivingEntity) (Object) this).level(), pos, state);
        if (resolved != null && resolved != state) {
            return original.call(new BlockParticleOption(option.getType(), resolved), pos);
        }
        return original.call(option, pos);
    }
}
