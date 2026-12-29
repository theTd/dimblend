package dimblend.experience.mixin.compat.deeperdarker;

import dimblend.experience.compat.deeperdarker.SculkTransmitterBoundStorageData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1229 N10：阻断原版漏斗与投掷器绕过 NeoForge 能力直接按 {@link Container} 访问被绑定储藏方块，
 * 并阻止已被绑定的漏斗自身执行推拉传输。
 */
@Mixin(HopperBlockEntity.class)
public abstract class SculkTransmitterHopperLockMixin {

    @Inject(method = "getBlockContainer", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$hideBoundContainer(
            Level level, BlockPos pos, BlockState state, CallbackInfoReturnable<Container> cir) {
        if (level instanceof ServerLevel serverLevel && SculkTransmitterBoundStorageData.isLocked(serverLevel, pos)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "ejectItems", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockBoundHopperPush(
            Level level, BlockPos pos, HopperBlockEntity blockEntity, CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel && SculkTransmitterBoundStorageData.isLocked(serverLevel, pos)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "suckInItems", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$blockBoundHopperSuck(
            Level level, Hopper hopper, CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel
                && hopper instanceof HopperBlockEntity hbe
                && SculkTransmitterBoundStorageData.isLocked(serverLevel, hbe.getBlockPos())) {
            cir.setReturnValue(false);
        }
    }
}
