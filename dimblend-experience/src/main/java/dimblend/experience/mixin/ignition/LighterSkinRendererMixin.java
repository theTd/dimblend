package dimblend.experience.mixin.ignition;

import com.jesz.createdieselgenerators.content.tools.lighter.LighterItemRenderer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dimblend.experience.compat.cdg.LighterSkinRecipe;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

@Mixin(value = LighterItemRenderer.class, remap = false)
abstract class LighterSkinRendererMixin {
    // Replace the name-to-ID lookup. CDG still resolves the ID in lighterSkinModels and renders the state.
    @WrapOperation(method = "render(Lnet/minecraft/world/item/ItemStack;"
            + "Lcom/simibubi/create/foundation/item/render/CustomRenderedItemModel;"
            + "Lcom/simibubi/create/foundation/item/render/PartialItemModelRenderer;"
            + "Lnet/minecraft/world/item/ItemDisplayContext;Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;", ordinal = 0),
            require = 1, allow = 1)
    private Object dimblend$readSkinComponent(Map<?, ?> renameIds, Object hoverName, Operation<Object> original,
                                               @Local(argsOnly = true) ItemStack stack) {
        return stack.get(LighterSkinRecipe.LIGHTER_SKIN);
    }
}
