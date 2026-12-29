package dimblend.experience.mixin.compat.deeperdarker;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dimblend.experience.compat.deeperdarker.SculkTransmitterBoundStorageData;
import dimblend.experience.compat.deeperdarker.SculkTransmitterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.registries.DeferredHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 批次 1229 N10：幽匿传讯器规则钩子（零编译期 DeeperDarker 依赖，{@code @Pseudo}）。
 *
 * <ol>
 *   <li>首次绑定（{@code useOn}）与潜行改绑（{@code transmit}）：只允许绑定位于 Sable 列车上的方块；</li>
 *   <li>远程打开（{@code transmit} 非潜行）与持续校验（{@code stillValid}）：目标仍须位于列车上，
 *       且玩家与目标方块必须处于同一区域；</li>
 *   <li>绑定/改绑/解绑（{@code tryConnect}）：同步维护维度持久化储藏锁
 *       （{@link SculkTransmitterBoundStorageData}）。</li>
 * </ol>
 */
@Pseudo
@Mixin(targets = "com.kyanite.deeperdarker.content.items.SculkTransmitterItem", remap = false)
public abstract class SculkTransmitterItemMixin {

    @Inject(method = "useOn(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void dimblend$requireTrainOnInitialLink(
            UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        ItemStack stack = context.getItemInHand();
        if (SculkTransmitterRules.readLinkedGlobalPos(stack) != null) {
            return;
        }
        Level level = context.getLevel();
        BlockPos clickedPos = context.getClickedPos();
        if (SculkTransmitterRules.isTransmittable(level, clickedPos)
                && !SculkTransmitterRules.isBlockOnTrain(level, clickedPos)) {
            SculkTransmitterRules.notifyFailure(context.getPlayer(), SculkTransmitterRules.MSG_TRAIN_ONLY);
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(method = "transmit(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$enforceTrainAndRegionOnTransmit(
            Level level, Player player, ItemStack stack, BlockPos clickedPos,
            CallbackInfoReturnable<InteractionResult> cir,
            @Share("openedLinked") LocalRef<GlobalPos> openedLinked) {
        openedLinked.set(null);
        if (player == null) {
            return;
        }
        if (player.isCrouching()) {
            if (clickedPos != null
                    && SculkTransmitterRules.isTransmittable(level, clickedPos)
                    && !SculkTransmitterRules.isBlockOnTrain(level, clickedPos)) {
                SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_TRAIN_ONLY);
                cir.setReturnValue(InteractionResult.FAIL);
            }
            return;
        }
        if (level.isClientSide() || player.getServer() == null) {
            return;
        }
        GlobalPos linked = SculkTransmitterRules.readLinkedGlobalPos(stack);
        if (linked == null) {
            return;
        }
        ServerLevel linkedLevel = player.getServer().getLevel(linked.dimension());
        if (linkedLevel == null) {
            SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_DIFFERENT_REGION);
            cir.setReturnValue(InteractionResult.FAIL);
            return;
        }
        if (!SculkTransmitterRules.isBlockOnTrain(linkedLevel, linked.pos())) {
            SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_TRAIN_ONLY);
            cir.setReturnValue(InteractionResult.FAIL);
            return;
        }
        if (!SculkTransmitterRules.isSameRegion(player, linkedLevel, linked.pos())) {
            SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_DIFFERENT_REGION);
            cir.setReturnValue(InteractionResult.FAIL);
            return;
        }
        // 老存档里已绑定的方块在打开时补记持久化登记与高亮
        SculkTransmitterBoundStorageData.ensureBound(
                linkedLevel, linked.pos(), SculkTransmitterRules.isStorageBlock(linkedLevel, linked.pos()));
        openedLinked.set(linked);
    }

    @ModifyReturnValue(method = "transmit(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/InteractionResult;",
            at = @At("RETURN"), require = 6, allow = 6)
    private static InteractionResult dimblend$recordOpenedTransmitterSession(
            InteractionResult result, Level level, Player player, ItemStack stack, BlockPos clickedPos,
            @Share("openedLinked") LocalRef<GlobalPos> openedLinked) {
        GlobalPos linked = openedLinked.get();
        if (linked != null && result != null && result.consumesAction()
                && !level.isClientSide() && player != null && !player.isCrouching()
                && player.containerMenu != null && player.containerMenu != player.inventoryMenu) {
            SculkTransmitterRules.recordOpenedSession(player, linked, player.containerMenu.containerId);
        }
        return result;
    }

    @Inject(method = "tryConnect(Lcom/kyanite/deeperdarker/content/data/Transmitter;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Ljava/lang/String;Lnet/neoforged/neoforge/registries/DeferredHolder;)V",
            at = @At("HEAD"), require = 1, allow = 1)
    private static void dimblend$capturePrevLinkedPos(
            @Coerce Object transmitter, ItemStack stack, Player player, BlockPos pos,
            String key, DeferredHolder<SoundEvent, SoundEvent> sound, CallbackInfo ci,
            @Share("prevPos") LocalRef<GlobalPos> prevPos) {
        prevPos.set(SculkTransmitterRules.readLinkedGlobalPos(stack));
    }

    @Inject(method = "tryConnect(Lcom/kyanite/deeperdarker/content/data/Transmitter;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/core/BlockPos;Ljava/lang/String;Lnet/neoforged/neoforge/registries/DeferredHolder;)V",
            at = @At("TAIL"), require = 1, allow = 1)
    private static void dimblend$syncBoundStorageLock(
            @Coerce Object transmitter, ItemStack stack, Player player, BlockPos pos,
            String key, DeferredHolder<SoundEvent, SoundEvent> sound, CallbackInfo ci,
            @Share("prevPos") LocalRef<GlobalPos> prevPos) {
        GlobalPos after = SculkTransmitterRules.readLinkedGlobalPos(stack);
        SculkTransmitterRules.syncBoundStorageChange(player, prevPos.get(), after);
    }

    @Inject(method = "stillValid(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void dimblend$validateExactActiveSession(
            Player player, CallbackInfoReturnable<Boolean> cir) {
        if (player == null || player.level().isClientSide() || player.getServer() == null) {
            return;
        }
        SculkTransmitterRules.ActiveSession session = SculkTransmitterRules.activeSession(player);
        if (session == null) {
            return;
        }
        GlobalPos target = session.target();
        ServerLevel linkedLevel = player.getServer().getLevel(target.dimension());
        boolean carries = SculkTransmitterRules.playerCarriesTransmitterFor(player, target);
        boolean transmittable = linkedLevel != null
                && linkedLevel.getChunkSource().getChunkNow(target.pos().getX() >> 4, target.pos().getZ() >> 4) != null
                && SculkTransmitterRules.isTransmittable(linkedLevel, target.pos());
        boolean onTrain = linkedLevel != null && SculkTransmitterRules.isBlockOnTrain(linkedLevel, target.pos());
        boolean sameRegion = linkedLevel != null && SculkTransmitterRules.isSameRegion(player, linkedLevel, target.pos());

        SculkTransmitterRules.SessionVerdict verdict = SculkTransmitterRules.evaluateActiveSession(
                carries, transmittable, onTrain, sameRegion);
        if (verdict == SculkTransmitterRules.SessionVerdict.VALID) {
            cir.setReturnValue(true);
            return;
        }
        SculkTransmitterRules.clearSession(player.getUUID());
        if (verdict == SculkTransmitterRules.SessionVerdict.OFF_TRAIN) {
            SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_TRAIN_ONLY);
        } else if (verdict == SculkTransmitterRules.SessionVerdict.DIFFERENT_REGION) {
            SculkTransmitterRules.notifyFailure(player, SculkTransmitterRules.MSG_DIFFERENT_REGION);
        }
        cir.setReturnValue(false);
    }

    @ModifyReturnValue(method = "stillValid(Lnet/minecraft/world/entity/player/Player;)Z",
            at = @At("RETURN"), require = 6, allow = 6)
    private static boolean dimblend$closeIfOutOfRegionOrOffTrain(boolean original, Player player) {
        if (!original || player == null || player.level().isClientSide() || player.getServer() == null) {
            return original;
        }
        // 已由精确会话通道放行的菜单不再走全局背包兜底扫描
        if (SculkTransmitterRules.activeSession(player) != null) {
            return true;
        }
        GlobalPos linked = SculkTransmitterRules.readLinkedGlobalPos(player.getOffhandItem());
        if (linked == null) {
            for (ItemStack item : player.getInventory().items) {
                linked = SculkTransmitterRules.readLinkedGlobalPos(item);
                if (linked != null) {
                    break;
                }
            }
        }
        if (linked == null) {
            return false;
        }
        ServerLevel linkedLevel = player.getServer().getLevel(linked.dimension());
        if (linkedLevel == null) {
            return false;
        }
        return SculkTransmitterRules.isBlockOnTrain(linkedLevel, linked.pos())
                && SculkTransmitterRules.isSameRegion(player, linkedLevel, linked.pos());
    }
}
