package dimblend.experience.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dimblend.experience.exploration.VillagerWorkstationReuseHelper;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.VillagerGoalPackages;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.npc.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Batch 0101 村民职业砖块复用 AI 入口门控（原版 {@link VillagerGoalPackages}，无条件应用）：
 * 在核心行为包构造期对工作站 {@code AcquirePoi}、{@code ResetProfession}、
 * {@code PoiCompetitorScan}、{@code AssignProfessionFromJobSite} 加上轻量门控包装，
 * 避免已释放名额的在职村民重新抢占 POI、反复触发掉职业或与同站村民互相踢掉工作记忆。
 */
@Mixin(VillagerGoalPackages.class)
public abstract class VillagerGoalPackagesMixin {

    @WrapOperation(
            method = "getCorePackage(Lnet/minecraft/world/entity/npc/VillagerProfession;F)Lcom/google/common/collect/ImmutableList;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/AcquirePoi;create("
                            + "Ljava/util/function/Predicate;"
                            + "Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;"
                            + "Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;"
                            + "ZLjava/util/Optional;)"
                            + "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;"),
            require = 1,
            allow = 1
    )
    private static BehaviorControl<PathfinderMob> dimblend$gateJobSiteAcquirePoi(
            Predicate<Holder<PoiType>> acquirable,
            MemoryModuleType<GlobalPos> existingMemory,
            MemoryModuleType<GlobalPos> acquiringMemory,
            boolean onlyIfAdult,
            Optional<Byte> entityEventId,
            Operation<BehaviorControl<PathfinderMob>> original) {
        return VillagerWorkstationReuseHelper.wrapAcquireJobSite(
                original.call(acquirable, existingMemory, acquiringMemory, onlyIfAdult, entityEventId));
    }

    @WrapOperation(
            method = "getCorePackage(Lnet/minecraft/world/entity/npc/VillagerProfession;F)Lcom/google/common/collect/ImmutableList;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/ResetProfession;create()"
                            + "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;"),
            require = 1,
            allow = 1
    )
    private static BehaviorControl<Villager> dimblend$gateResetProfession(
            Operation<BehaviorControl<Villager>> original) {
        return VillagerWorkstationReuseHelper.wrapResetProfession(original.call());
    }

    @WrapOperation(
            method = "getCorePackage(Lnet/minecraft/world/entity/npc/VillagerProfession;F)Lcom/google/common/collect/ImmutableList;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/PoiCompetitorScan;create()"
                            + "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;"),
            require = 1,
            allow = 1
    )
    private static BehaviorControl<Villager> dimblend$gatePoiCompetitorScan(
            Operation<BehaviorControl<Villager>> original) {
        return VillagerWorkstationReuseHelper.wrapPoiCompetitorScan(original.call());
    }

    @WrapOperation(
            method = "getCorePackage(Lnet/minecraft/world/entity/npc/VillagerProfession;F)Lcom/google/common/collect/ImmutableList;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/ai/behavior/AssignProfessionFromJobSite;create()"
                            + "Lnet/minecraft/world/entity/ai/behavior/BehaviorControl;"),
            require = 1,
            allow = 1
    )
    private static BehaviorControl<Villager> dimblend$wrapAssignProfessionFromJobSite(
            Operation<BehaviorControl<Villager>> original) {
        return VillagerWorkstationReuseHelper.wrapAssignProfessionFromJobSite(original.call());
    }
}
