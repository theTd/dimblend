package dimblend.experience.mixin.ignition;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.foundation.item.ItemDescription;
import dimblend.experience.client.cdg.LighterTooltip;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ItemDescription.class, remap = false)
abstract class LighterRenameTooltipMixin {
    @WrapOperation(method = "fillBuilder(Lcom/simibubi/create/foundation/item/ItemDescription$Builder;Ljava/lang/String;)V",
            at = @At(value = "INVOKE", target = "Lcom/simibubi/create/foundation/item/ItemDescription$Builder;"
                    + "addBehaviour(Ljava/lang/String;Ljava/lang/String;)Lcom/simibubi/create/foundation/item/ItemDescription$Builder;"),
            require = 1, allow = 1)
    private static ItemDescription.Builder dimblend$skipRenameBehaviour(ItemDescription.Builder builder,
            String condition, String behaviour, Operation<ItemDescription.Builder> original,
            @Local(index = 4) String conditionKey) {
        return LighterTooltip.showBehaviour(conditionKey) ? original.call(builder, condition, behaviour) : builder;
    }
}
