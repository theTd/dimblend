package dimblend.experience.mixin;

import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dimblend.experience.compat.sable.SableCropPlacementRules;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 服务端 {@code useItemOn} 返回时按单槽回同步手持物（{@code forbid_clean_no_ghost}）。
 *
 * <p>必须在 {@code HEAD} 先捕获「入参栈是不是 {@link BlockItem}」：当玩家种下手中<b>最后一颗</b>
 * 种子时，{@code BlockItem#place} 会将 {@code stack} 消耗到 count=0（{@code getItem()} 退化为
 * {@code Items.AIR}）；若等到 {@code RETURN} 才查 {@code stack.getItem()}，就会漏发最后一颗种子的
 * 回同步包，在客户端关闭预测的 Sable 列车上留下一颗幽灵种子。</p>
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerUseItemOnResyncMixin {

    private static final String USE_ITEM_ON =
            "useItemOn(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;";

    @Inject(method = USE_ITEM_ON, at = @At("HEAD"), require = 1, allow = 1)
    private void dimblend$captureBlockItem(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
            BlockHitResult hitResult, CallbackInfoReturnable<InteractionResult> cir,
            @Share("dimblendWasBlockItem") LocalBooleanRef wasBlockItem) {
        wasBlockItem.set(!stack.isEmpty() && stack.getItem() instanceof BlockItem);
    }

    @Inject(method = USE_ITEM_ON, at = @At("RETURN"), require = 1, allow = 64)
    private void dimblend$resyncHeldSlot(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
            BlockHitResult hitResult, CallbackInfoReturnable<InteractionResult> cir,
            @Share("dimblendWasBlockItem") LocalBooleanRef wasBlockItem) {
        if (!wasBlockItem.get() || player.connection == null || player.isCreative() || player.isSpectator()) {
            return;
        }
        InteractionResult result = cir.getReturnValue();
        boolean refused = result == null || !result.consumesAction();
        if (!refused && !SableCropPlacementRules.isInsideSubLevel(level, hitResult.getBlockPos())) {
            return;
        }
        int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
        player.connection.send(new ClientboundContainerSetSlotPacket(-2, 0, slot, player.getItemInHand(hand).copy()));
    }
}
