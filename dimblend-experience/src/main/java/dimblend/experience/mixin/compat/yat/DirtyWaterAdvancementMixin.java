package dimblend.experience.mixin.compat.yat;

import dimblend.experience.advancement.DblAdvancements;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "dev.minhnh.yetanotherthirst.core.purity.WaterPurity", remap = false)
abstract class DirtyWaterAdvancementMixin {
    // The container and hand filters both pass the effective purity to this overload.
    @Inject(method = "givePurityEffects(Lnet/minecraft/world/entity/LivingEntity;I)Z",
            at = @At("TAIL"), require = 1, allow = 1)
    private static void dimblend$awardForDirtyWater(LivingEntity entity, int purity,
                                                   CallbackInfoReturnable<Boolean> cir) {
        if (purity <= 0 && entity instanceof ServerPlayer player) {
            DblAdvancements.award(player, DblAdvancements.FILTER_IT, DblAdvancements.CRITERION_DRANK_DIRTY_WATER);
        }
    }
}
