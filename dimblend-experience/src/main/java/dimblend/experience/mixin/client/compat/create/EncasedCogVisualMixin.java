package dimblend.experience.mixin.client.compat.create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.simpleRelays.encased.EncasedCogVisual;
import dev.engine_room.flywheel.api.model.Model;
import dev.engine_room.flywheel.lib.model.baked.PartialModel;
import dimblend.experience.client.compat.create.EncasedCogwheelPartialModels;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 套壳小齿轮 Flywheel 视觉防穿模（2026-12-30）：仅拦截 {@code EncasedCogVisual#small}，
 * 将 {@code SHAFTLESS_COGWHEEL} 替换为径向 0.865× 内缩模型，避免穿透上方 1px 地毯或薄伪装地板。
 */
@Mixin(value = EncasedCogVisual.class, remap = false)
public abstract class EncasedCogVisualMixin {

    @WrapOperation(
            method = "small(Ldev/engine_room/flywheel/api/visualization/VisualizationContext;Lcom/simibubi/create/content/kinetics/base/KineticBlockEntity;F)Lcom/simibubi/create/content/kinetics/simpleRelays/encased/EncasedCogVisual;",
            at = @At(value = "INVOKE",
                    target = "Ldev/engine_room/flywheel/lib/model/Models;partial(Ldev/engine_room/flywheel/lib/model/baked/PartialModel;)Ldev/engine_room/flywheel/api/model/Model;"),
            require = 1,
            allow = 1)
    private static Model dimblend$useTrimmedSmallCogModel(PartialModel partial, Operation<Model> original) {
        return original.call(EncasedCogwheelPartialModels.resolveSmallEncasedModel(partial));
    }
}
