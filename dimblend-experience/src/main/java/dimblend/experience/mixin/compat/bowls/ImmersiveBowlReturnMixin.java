package dimblend.experience.mixin.compat.bowls;


import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dimblend.experience.compat.bowls.CeramicBowls;
import dimblend.experience.food.SolFoodPolicy;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "io.github.memorytoame.immersiveeating.neoforge.network.packet.FinishUsePacket", remap = false)
abstract class ImmersiveBowlReturnMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/item/ItemStack;shrink(I)V"), require = 1, allow = 1)
    private static void dimblend$finishPlate(ItemStack plate, int count, Operation<Void> original,
                                             @Local ServerPlayer player,
                                             @Share("plateResult")
                                             LocalRef<ItemStack> result) {
        // SOL 满饥饿度 + 受限食物（Batch 1212 / R1 #7）：unique-item 那条支路只做
        // 「shrink(1) + 还碗 + 响一声」，不经过 ImmersiveEatingSolBridge 的闸门，必须在这里
        // 同口径拦下——既不缩量，也不让 returnBowl 在陶碗场景往背包里塞一个空碗（那是白给碗）。
        // 结果栈写回原栈：下层 setItemInHand 只把同一格原样写回，手上的东西一个字节都不动。
        if (SolFoodPolicy.shouldBlockEat(player.level(), player, plate)) {
            result.set(plate);
            return;
        }
        boolean ceramic = CeramicBowls.isMarked(plate);
        if (!player.hasInfiniteMaterials()) {
            original.call(plate, count);
        }
        result.set(CeramicBowls.returnBowl(plate, player, ceramic));
    }

    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerPlayer;setItemInHand"
                    + "(Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/item/ItemStack;)V", ordinal = 0),
            require = 1, allow = 1)
    private static void dimblend$setPlateResult(ServerPlayer player, InteractionHand hand, ItemStack originalStack,
                                                Operation<Void> original,
                                                @Share("plateResult")
                                                LocalRef<ItemStack> result) {
        original.call(player, hand, result.get());
    }

    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1, allow = 1)
    private static boolean dimblend$skipLegacyBowl(Inventory inventory, ItemStack bowl, Operation<Boolean> original) {
        return true;
    }
}
