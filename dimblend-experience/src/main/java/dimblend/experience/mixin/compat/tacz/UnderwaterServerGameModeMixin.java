package dimblend.experience.mixin.compat.tacz;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import dimblend.experience.compat.tacz.UnderwaterGunHands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 服务端方块/物品入口的空手视图。
 *
 * <p>{@code handleBlockBreakAction}/{@code destroyBlock} 在作用域内让判定与掉落按空手跑；
 * {@code useItem}/{@code useItemOn} 除开作用域外，还把入参 {@code ItemStack} 直接置空
 * （这两个方法自己会把栈转交 {@code BlockStateBase#useItemOn} 再次建 {@code UseOnContext}，
 * 所以作用域必须覆盖到被调方法，仅改读取点不够）。</p>
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class UnderwaterServerGameModeMixin {

    @Shadow
    @Final
    protected ServerPlayer player;
    @WrapMethod(
            method = "handleBlockBreakAction(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/network/protocol/game/ServerboundPlayerActionPacket$Action;"
                    + "Lnet/minecraft/core/Direction;II)V",
            require = 1,
            allow = 1)
    private void dimblend$breakActionWithEmptyHands(BlockPos pos, ServerboundPlayerActionPacket.Action action,
            Direction direction, int maxY, int sequence, Operation<Void> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(this.player);
        try {
            original.call(pos, action, direction, maxY, sequence);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(method = "destroyBlock(Lnet/minecraft/core/BlockPos;)Z", require = 1, allow = 1)
    private boolean dimblend$destroyBlockWithEmptyHands(BlockPos pos, Operation<Boolean> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(this.player);
        try {
            return original.call(pos);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @WrapMethod(
            method = "useItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$useItemWithEmptyHands(ServerPlayer player, Level level, ItemStack stack,
            InteractionHand hand, Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(this.player);
        try {
            return original.call(player, level, stack, hand);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @ModifyVariable(
            method = "useItem(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            argsOnly = true,
            index = 3)
    private ItemStack dimblend$blankUseItemStack(ItemStack stack, @Local(argsOnly = true) ServerPlayer player) {
        return UnderwaterGunHands.projectCaptured(player, stack);
    }

    @WrapMethod(
            method = "useItemOn(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;",
            require = 1,
            allow = 1)
    private InteractionResult dimblend$useItemOnWithEmptyHands(ServerPlayer player, Level level, ItemStack stack,
            InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
        UnderwaterGunHands.Scope scope = UnderwaterGunHands.enter(this.player);
        try {
            return original.call(player, level, stack, hand, hit);
        } finally {
            UnderwaterGunHands.exit(scope);
        }
    }

    @ModifyVariable(
            method = "useItemOn(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/InteractionHand;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            argsOnly = true,
            index = 3)
    private ItemStack dimblend$blankUseItemOnStack(ItemStack stack, @Local(argsOnly = true) ServerPlayer player) {
        return UnderwaterGunHands.projectCaptured(player, stack);
    }
}
