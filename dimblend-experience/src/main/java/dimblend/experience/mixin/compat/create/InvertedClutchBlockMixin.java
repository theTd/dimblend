package dimblend.experience.mixin.compat.create;

import dimblend.experience.compat.create.ClutchCouplingLogic;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * create_connected 反向离合器（充能耦合、未充能断开）的红石信号切换钩子：
 * HEAD 注入，判定时 {@code invertedClutch = true}（即 powered false→true 是尝试耦合）。
 */
@Pseudo
@Mixin(targets = "com.hlysine.create_connected.content.invertedclutch.InvertedClutchBlock", remap = false)
public abstract class InvertedClutchBlockMixin {

    @Inject(method = "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;"
            + "Lnet/minecraft/core/BlockPos;Z)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$checkCouplingSpeeds(BlockState state, Level level, BlockPos pos, Block neighborBlock,
            BlockPos neighborPos, boolean movedByPiston, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel) {
            ClutchCouplingLogic.onNeighborChanged(serverLevel, pos, state, level.hasNeighborSignal(pos), true);
        }
    }
}