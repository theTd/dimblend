package dimblend.experience.mixin;

import dimblend.experience.exploration.VillagerWorkstationReuseHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.behavior.YieldJobSite;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Batch 0101 村民职业砖块复用：无业村民走向工作站时，绝不把 {@code POTENTIAL_JOB_SITE} 让给
 * 已经释放过工作站名额的在职村民（否则会擦除无业村民的走向记忆并泄漏 POI 名额）。
 */
@Mixin(YieldJobSite.class)
public abstract class YieldJobSiteMixin {

    @Inject(
            method = "nearbyWantsJobsite(Lnet/minecraft/core/Holder;"
                    + "Lnet/minecraft/world/entity/npc/Villager;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$doNotYieldJobSiteToReleasedVillager(Holder<PoiType> poiType,
            Villager nearbyVillager, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (VillagerWorkstationReuseHelper.shouldIgnoreWorkstationCompetition(nearbyVillager)) {
            cir.setReturnValue(false);
        }
    }
}
