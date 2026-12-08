package dimblend.experience.mixin.compat.cdg;

import com.jesz.createdieselgenerators.content.pumpjack.PumpjackCrankBlockEntity;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dimblend.experience.compat.cdg.PumpjackRpmRules;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(value = PumpjackCrankBlockEntity.class, remap = false)
public abstract class PumpjackCrankBlockEntityMixin extends KineticBlockEntity {
    private PumpjackCrankBlockEntityMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @ModifyExpressionValue(method = "tick()V", at = @At(value = "INVOKE", target =
            "Lcom/jesz/createdieselgenerators/content/pumpjack/PumpjackCrankBlockEntity;getSpeed()F", ordinal = 1),
            require = 1, allow = 1)
    private float dimblend$scaleAngleSpeed(float rawSpeed) {
        return PumpjackRpmRules.scaleSpeed(rawSpeed);
    }

    @ModifyConstant(method = "calculateStressApplied()F", constant = @Constant(floatValue = 16.0F),
            require = 1, allow = 1)
    private float dimblend$scaleStressImpact(float original) {
        return PumpjackRpmRules.STRESS_IMPACT;
    }

    @Override
    public boolean addToTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        boolean added = super.addToTooltip(tooltip, isPlayerSneaking);
        if (PumpjackRpmRules.isBelowStartSpeed(getSpeed())) {
            tooltip.add(Component.translatable("tooltip.dimblend_experience.pumpjack.speed_too_low")
                    .withStyle(ChatFormatting.RED));
            return true;
        }
        return added;
    }
}
