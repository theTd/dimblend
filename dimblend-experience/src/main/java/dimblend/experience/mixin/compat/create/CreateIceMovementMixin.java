package dimblend.experience.mixin.compat.create;

import com.simibubi.create.impl.contraption.BlockMovementChecksImpl;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 自然冰不能被吸进 Create contraption（列车/矿车/轴承装配时整块搬走）。
 *
 * <p>Create 6.0.10 的 {@code BlockMovementChecksImpl#isMovementAllowed} 是
 * contraption 采集判定的唯一汇聚点（{@code Contraption#movementAllowed} 也转发到这里）；
 * 冰的 fallback 只因 {@code pistonPushReaction != BLOCK} 而“可移动”，并没有专门放行。
 * 这里把 {@code minecraft:ice} 精确判为不可移动；浮冰/蓝冰/脆冰不动，保持原版可搬。</p>
 */
@Mixin(BlockMovementChecksImpl.class)
public abstract class CreateIceMovementMixin {

    @Inject(method = "isMovementAllowed", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$keepNaturalIceOutOfContraptions(BlockState state, Level world, BlockPos pos,
            CallbackInfoReturnable<Boolean> cir) {
        if (state.is(Blocks.ICE)) {
            cir.setReturnValue(false);
        }
    }
}
