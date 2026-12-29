package dimblend.experience.mixin;

import dimblend.experience.reward.RewardWagonTrapGuide;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 深暗「奖励车厢？」（Guide (8)）：在原版 {@link SculkSensorBlock#activate} 尾部通知
 * {@link RewardWagonTrapGuide}，判断激活的感测体是否属于奖励车厢陷阱。
 */
@Mixin(SculkSensorBlock.class)
public abstract class SculkSensorRewardWagonMixin {

    @Inject(method = "activate", at = @At("TAIL"), require = 1, allow = 1)
    private void dimblend$onRewardWagonSculkActivated(
            @Nullable Entity entity,
            Level level,
            BlockPos pos,
            BlockState state,
            int power,
            int frequency,
            CallbackInfo ci) {
        RewardWagonTrapGuide.onSculkSensorActivated(entity, level, pos);
    }
}
