package dimblend.experience.mixin.compat.sable;

import dimblend.experience.compat.sable.SableCropPlacementRules;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sable 子层级里不再本地预测作物放置（2026-12-14 用户口径，方案名 {@code forbid_clean_no_ghost}）。
 *
 * <p>幽灵方块 + 种子隐形消耗的根因在客户端预测：{@code MultiPlayerGameMode#useItemOn} 会先跑一遍
 * {@code performUseItemOn}（里面就是 {@link BlockItem#place}），把方块摆进 {@code ClientLevel}、
 * 把种子 {@code shrink(1)} 掉，然后才把 {@code ServerboundUseItemOnPacket} 发出去。子层级的
 * 光照/邻接在两端算不出同一个结论时，服务端拒掉、客户端已经扣过——于是「闪一下没了」外加少一颗种子。</p>
 *
 * <p>这里在 {@code place} 的 HEAD 直接 {@code FAIL}：</p>
 * <ul>
 *   <li>{@code Minecraft#startUseItem} 对 {@code FAIL} 是 {@code return}（{@code Minecraft.java:1768}），
 *       所以不再摆幽灵方块、不再本地扣种子、也不会继续试副手或掉到 {@code gameMode.useItem}；</li>
 *   <li>包还是会发：{@code MultiPlayerGameMode#startPrediction} 里
 *       {@code Packet packet = action.predict(i); this.connection.send(packet);}——预测与发包是两步，
 *       预测返回 {@code FAIL} 不影响发包，真放置照旧由服务端完成（只是晚一个往返）。</li>
 * </ul>
 *
 * <p>两个边界：</p>
 * <ul>
 *   <li>{@code isClientSide} 守卫不能省。整合服务端与客户端同一个 JVM、同一份被改写的
 *       {@code BlockItem}，少了这一句会把单机里的真放置也一起掐掉。</li>
 *   <li>只对「放下去要问环境」的方块生效（{@link SableCropPlacementRules#isLightSensitive}），
 *       普通方块在子层级里照旧即时预测，不会让列车上的每一次搭方块都变成一次网络往返。</li>
 * </ul>
 */
@Mixin(BlockItem.class)
public abstract class SableCropClientPredictMixin {

    @Inject(
            method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            allow = 1
    )
    private void dimblend$skipSubLevelCropPrediction(BlockPlaceContext context,
            CallbackInfoReturnable<InteractionResult> cir) {
        Level level = context.getLevel();
        if (!level.isClientSide) {
            return;
        }
        if (SableCropPlacementRules.shouldDeferClientPlacement(level, context.getClickedPos(),
                context.getItemInHand())) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }
}
