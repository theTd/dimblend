package dimblend.experience.mixin;

import dimblend.experience.exploration.VillagerWorkstationReuseHelper;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.behavior.PoiCompetitorScan;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Batch 0101 村民职业砖块复用：已释放工作站 POI 名额的村民不参与 {@link PoiCompetitorScan} 竞争，
 * 避免尚未释放名额的旧存档/未锁定村民把已复用村民的记忆踢掉或互相争抢。
 */
@Mixin(PoiCompetitorScan.class)
public abstract class PoiCompetitorScanMixin {

    @Inject(
            method = "competesForSameJobsite(Lnet/minecraft/core/GlobalPos;"
                    + "Lnet/minecraft/core/Holder;Lnet/minecraft/world/entity/npc/Villager;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private static void dimblend$excludeReleasedVillagerFromCompetition(GlobalPos jobSite,
            Holder<PoiType> poiType, Villager candidate, CallbackInfoReturnable<Boolean> cir) {
        if (VillagerWorkstationReuseHelper.shouldIgnoreWorkstationCompetition(candidate)) {
            cir.setReturnValue(false);
        }
    }
}
