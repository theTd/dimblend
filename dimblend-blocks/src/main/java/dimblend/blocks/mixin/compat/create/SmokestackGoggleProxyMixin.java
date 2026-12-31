package dimblend.blocks.mixin.compat.create;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.simibubi.create.content.equipment.goggles.GoggleOverlayRenderer;

import dimblend.blocks.compat.rail.TrainTubeOutletGoggleHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/**
 * 玩家佩戴工程师护目镜看向接入列车加压管道的烟囱出风口（含裸露烟囱与铜机壳烟囱）时，
 * 将护目镜信息来源代理至对应的活跃温控加压管道方块，直接展示「热气/冷气/中和」与
 * 「启动/总数/供应」读数（Batch 1231）。
 */
@Mixin(value = GoggleOverlayRenderer.class, remap = false)
public abstract class SmokestackGoggleProxyMixin {

    @Inject(method = "proxiedOverlayPosition(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;",
            at = @At("RETURN"), cancellable = true, require = 2, allow = 2)
    private static void dimblend$proxySmokestackToPressuredTube(
            Level level, BlockPos pos, CallbackInfoReturnable<BlockPos> cir) {
        BlockPos resolved = cir.getReturnValue();
        if (resolved == null || level == null || !level.isClientSide) {
            return;
        }
        BlockPos tubePos = TrainTubeOutletGoggleHelper.findActiveClimateTubeForSmokestack(level, resolved);
        if (tubePos != null) {
            cir.setReturnValue(tubePos);
        }
    }
}
