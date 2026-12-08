package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.pumpjack.PumpjackBearingBlockEntity;
import com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity;
import dimblend.experience.compat.cdg.PumpjackRpmRules;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = PumpjackBearingBlockEntity.class, remap = false)
public abstract class PumpjackBearingBlockEntityMixin {
    @Inject(method = "addToTooltip(Ljava/util/List;Z)Z", at = @At("RETURN"), cancellable = true,
            require = 1, allow = 1)
    private void dimblend$showLowSpeedWarning(List<Component> tooltip, boolean isPlayerSneaking,
            CallbackInfoReturnable<Boolean> cir) {
        PumpjackBearingBlockEntity bearing = (PumpjackBearingBlockEntity) (Object) this;
        if (!bearing.isRunning()) {
            return;
        }
        Level level = bearing.getLevel();
        BlockPos crankPos = bearing.crankPos;
        float rawSpeed = bearing.crankSpeed * PumpjackRpmRules.RPM_SCALE_DIVISOR;
        // CDG stores the resolved world position, not the actor's local offset.
        if (level != null && crankPos != null && !BlockPos.ZERO.equals(crankPos)
                && level.getBlockEntity(crankPos) instanceof PumpjackCrankBlockEntity crank) {
            rawSpeed = crank.getSpeed();
        }
        if (PumpjackRpmRules.isBelowStartSpeed(rawSpeed)) {
            tooltip.add(Component.translatable("tooltip.dimblend_experience.pumpjack.speed_too_low")
                    .withStyle(ChatFormatting.RED));
            cir.setReturnValue(true);
        }
    }
}
