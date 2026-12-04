package dimblend.experience.mixin.client.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

/**
 * 客户端方块/实体交互的空手作用域。
 *
 * <p>预测 lambda 也在作用域内执行：{@code useItem}/{@code useItemOn} 的
 * {@code startPrediction} 会同步调用这里的方法，所以实际读手时看到的也是空手。
 * 原版包照旧发送，服务端会用自己的空手视图再判一次。</p>
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class UnderwaterClientGameModeMixin {

    @WrapMethod(
            method = "startDestroyBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            require = 1,
            allow = 1)
    private boolean dimblend$startDestroyBlock(BlockPos pos, Direction direction, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(Minecraft.getInstance().player);
        try {
            return original.call(pos, direction);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "continueDestroyBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z",
            require = 1,
            allow = 1)
    private boolean dimblend$continueDestroyBlock(BlockPos pos, Direction direction, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(Minecraft.getInstance().player);
        try {
            return original.call(pos, direction);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(method = "destroyBlock(Lnet/minecraft/core/BlockPos;)Z", require = 1, allow = 1)
    private boolean dimblend$destroyBlock(BlockPos pos, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(Minecraft.getInstance().player);
        try {
            return original.call(pos);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(method = "sameDestroyTarget(Lnet/minecraft/core/BlockPos;)Z", require = 1, allow = 1)
    private boolean dimblend$sameDestroyTarget(BlockPos pos, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(Minecraft.getInstance().player);
        try {
            return original.call(pos);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "performUseItemOn(Lnet/minecraft/client/player/LocalPlayer;"
                    + "Lnet/minecraft/world/InteractionHand;Lnet/minecraft/world/phys/BlockHitResult;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$performUseItemOn(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
            Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call(player, hand, hit);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "lambda$useItem$5(Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/entity/player/Player;"
                    + "Lorg/apache/commons/lang3/mutable/MutableObject;I)"
                    + "Lnet/minecraft/network/protocol/Packet;",
            require = 1,
            allow = 1)
    private Packet dimblend$useItemPrediction(InteractionHand hand, Player player, MutableObject<?> result,
            int sequence, Operation<Packet> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call(hand, player, result, sequence);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "interact(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$interact(Player player, Entity entity, InteractionHand hand,
            Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call(player, entity, hand);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "interactAt(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/EntityHitResult;"
                    + "Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$interactAt(Player player, Entity entity, EntityHitResult hit,
            InteractionHand hand, Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(player);
        try {
            return original.call(player, entity, hit, hand);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }
}
