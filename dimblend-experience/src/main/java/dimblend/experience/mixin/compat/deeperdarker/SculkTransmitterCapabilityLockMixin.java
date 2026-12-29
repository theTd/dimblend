package dimblend.experience.mixin.compat.deeperdarker;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dimblend.experience.compat.deeperdarker.SculkTransmitterBoundStorageData;
import dimblend.experience.compat.deeperdarker.SculkTransmitterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.Capabilities;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 批次 1229 N10：被幽匿传讯器绑定的储藏方块屏蔽 {@code ItemHandler} / {@code FluidHandler}
 * 方块能力，使漏斗、Create 漏斗/溜槽/机械臂/打包机/流体管道等一切自动物流无法读写；
 * 玩家直接打开与传讯器远程打开不经由该能力，完全不受影响。
 */
@Mixin(value = BlockCapability.class, remap = false)
public abstract class SculkTransmitterCapabilityLockMixin {

    @ModifyReturnValue(method = "getCapability", at = @At("RETURN"), require = 2, allow = 2)
    private Object dimblend$hideCapabilityForBoundStorage(
            Object result, Level level, BlockPos pos, BlockState state, BlockEntity blockEntity, Object context) {
        if (result == null || !(level instanceof ServerLevel serverLevel) || SculkTransmitterRules.isProbingStorage()) {
            return result;
        }
        if ((Object) this != Capabilities.ItemHandler.BLOCK && (Object) this != Capabilities.FluidHandler.BLOCK) {
            return result;
        }
        if (SculkTransmitterBoundStorageData.isLocked(serverLevel, pos)) {
            return null;
        }
        return result;
    }
}
