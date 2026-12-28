package dimblend.experience.mixin.compat.create;

import com.simibubi.create.content.kinetics.transmission.ClutchBlock;

import dimblend.experience.compat.create.ClutchCouplingLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 普通离合器（create:clutch）红石信号切换时做转速匹配判定：HEAD 注入（早于原版
 * setBlock + detachKinetics），此时旧 POWERED 仍在 state 里，可精确识别「断开 → 尝试耦合」。
 */
@Mixin(ClutchBlock.class)
public abstract class ClutchBlockMixin {

    @Inject(method = "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;"
            + "Lnet/minecraft/core/BlockPos;Z)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$checkCouplingSpeeds(BlockState state, Level level, BlockPos pos, Block neighborBlock,
            BlockPos neighborPos, boolean movedByPiston, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel) {
            ClutchCouplingLogic.onNeighborChanged(serverLevel, pos, state, level.hasNeighborSignal(pos), false);
        }
    }
}