package dimblend.experience.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dimblend.experience.exploration.IcePlacementRules;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;

/**
 * G3 冰放置禁令的历史拦截点（批次 1207 条目 5 已停用）。
 *
 * <p>保留注入点是为了不改 mixin 配置、也不引入跨批次冲突：{@link IcePlacementRules#shouldBlock}
 * 现在恒 false，因此本 mixin 不再取消任何放置。真正决定放行的是规则类，不是这里。</p>
 */
@Mixin(BlockItem.class)
public abstract class IcePlacementBanMixin {

    @Inject(
            method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true)
    private void dimblend$banIcePlacement(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (IcePlacementRules.shouldBlock((BlockItem) (Object) this, context)) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
